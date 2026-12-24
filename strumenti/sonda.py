#!/usr/bin/env python3
"""Sonda: com'e' fatta la pagina "Oggi a Roma" di Roma Mobilita' (avvisi su metro e ferrovie).

Legge la pagina, robots.txt e i collegamenti che la pagina stessa dichiara
(feed, API di WordPress): poche richieste, solo pagine pubbliche.
"""
import gzip
import json
import re
import time
import urllib.request

AGENTE = "PalinaRoma/0.34 (+https://github.com/fz1101hub/Palina)"
BASE = "https://romamobilita.it"


def leggi(url, massimo=3_000_000):
    time.sleep(1)
    r = urllib.request.Request(url, headers={"User-Agent": AGENTE, "Accept-Encoding": "gzip"})
    try:
        with urllib.request.urlopen(r, timeout=30) as f:
            dati = f.read(massimo)
            if f.headers.get("Content-Encoding") == "gzip":
                dati = gzip.decompress(dati)
            print("===", url, f.status, f.headers.get("Content-Type"), len(dati), "etag", f.headers.get("ETag"), "lm", f.headers.get("Last-Modified"), "cache", f.headers.get("Cache-Control"), "cors", f.headers.get("Access-Control-Allow-Origin"))
            return dati.decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        print("===", url, "HTTP", e.code)
        return ""
    except Exception as e:  # noqa: BLE001
        print("===", url, "ERRORE", e)
        return ""

def senza(h):
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", h)).strip()


API = BASE + "/wp-json/wp/v2/"
for c in json.loads(leggi(API + "categories?per_page=100&_fields=id,slug,name,count")):
    print("CAT", c)
CAMPI = "id,date_gmt,modified_gmt,link,title,content,categories"
import urllib.parse  # noqa: E402


def peso(url):
    r = urllib.request.Request(url, headers={"User-Agent": AGENTE, "Accept-Encoding": "gzip"})
    with urllib.request.urlopen(r, timeout=30) as f:
        d = f.read()
        print("PESO", url[-120:], len(d), f.headers.get("Content-Encoding"), {k: v for k, v in f.headers.items() if k.lower() in ("x-wp-total", "cache-control", "age", "server", "vary")})


arch = [c for c in json.loads(leggi(API + "categories?slug=archive&_fields=id,slug"))]
print("ARCHIVE", arch)
attivi = API + "infomobilita?categories=2258&categories_exclude=" + str(arch[0]["id"]) + "&per_page=100&_fields=" + CAMPI
print("ATTIVI")
for v in json.loads(leggi(attivi)):
    print("ATT", json.dumps([v["id"], v["date_gmt"], v["modified_gmt"], senza(v["title"]["rendered"]), v["categories"], senza(v["content"]["rendered"])[:700]], ensure_ascii=False))
peso(attivi)
peso(API + "infomobilita?per_page=25&orderby=modified&_fields=" + CAMPI)
visti = set()
for parola in ("tram", "metromare", "roma-nord", "roma viterbo", "giardinetti", "centocelle"):
    voci = json.loads(leggi(API + "infomobilita?search=" + urllib.parse.quote(parola) + "&per_page=100&_fields=id,date_gmt,modified_gmt,slug,title,content"))
    for v in voci:
        if v["id"] in visti:
            continue
        visti.add(v["id"])
        print("STO", json.dumps([v["id"], v["date_gmt"], v["modified_gmt"], v["slug"], senza(v["title"]["rendered"]), senza(v["content"]["rendered"])[:300]], ensure_ascii=False))
for v in json.loads(leggi(API + "infomobilita?search=sciopero&per_page=12&_fields=id,title,content")):
    print("SCI", json.dumps([v["id"], v["title"]["rendered"], v["content"]["rendered"][:3500]], ensure_ascii=False))
# le linee su ferro nell'orario
import io  # noqa: E402
import zipfile  # noqa: E402
import csv  # noqa: E402
r = urllib.request.Request(BASE + "/sites/default/files/rome_static_gtfs.zip", headers={"User-Agent": AGENTE})
z = zipfile.ZipFile(io.BytesIO(urllib.request.urlopen(r, timeout=120).read()))
for riga in csv.DictReader(io.TextIOWrapper(z.open("routes.txt"), "utf-8-sig")):
    if riga["route_type"] != "3":
        print("LINEA", riga["route_id"], riga["route_short_name"], riga["route_long_name"], riga["route_type"], riga["agency_id"])
