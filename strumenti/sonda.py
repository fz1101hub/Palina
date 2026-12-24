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


API = BASE + "/wp-json/wp/v2/infomobilita"
prima = json.loads(leggi(API + "?per_page=1"))
print("COMPLETO", json.dumps(prima, ensure_ascii=False)[:5000])
campi = "id,date_gmt,modified_gmt,slug,title,content,excerpt,acf,meta,class_list,categories,link"
due = leggi(API + "?per_page=2&_fields=" + campi)
print("CAMPI", due[:3500])
print("STORICO")
visti = set()
for parola in ("metro", "metropolitana", "ferrovia", "sciopero"):
    for pagina_n in (1, 2):
        t = leggi(API + "?search=" + parola + "&per_page=100&page=" + str(pagina_n) + "&_fields=id,date_gmt,modified_gmt,slug,title,content,acf")
        try:
            voci = json.loads(t)
        except Exception:  # noqa: BLE001
            break
        if not isinstance(voci, list):
            break
        for v in voci:
            if v["id"] in visti:
                continue
            visti.add(v["id"])
            titolo = senza(v["title"]["rendered"])
            print("STO", json.dumps([v["id"], v["date_gmt"], v["modified_gmt"], v["slug"], titolo, senza(v["content"]["rendered"])[:420]], ensure_ascii=False))
print("ADESSO")
for v in json.loads(leggi(API + "?per_page=50&orderby=modified&_fields=id,date_gmt,modified_gmt,slug,title,class_list")):
    print("ORA", v["id"], v["date_gmt"], v["modified_gmt"], senza(v["title"]["rendered"]), [c for c in v.get("class_list", []) if "category" in c or "tag" in c])
