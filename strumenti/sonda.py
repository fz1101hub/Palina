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
CAMPI = "id,date_gmt,modified_gmt,link,title,content,categories"
print("PRIMO PIANO")
for tipo, quanti in (("primo-piano", 14), ("infomobilita", 14)):
    t = leggi(API + tipo + "?search=sciopero&per_page=" + str(quanti) + "&_fields=" + CAMPI)
    for v in json.loads(t):
        print("SCI", tipo, json.dumps([v["id"], v["date_gmt"], v["modified_gmt"], v["link"], v["title"]["rendered"], v.get("categories"), v["content"]["rendered"][:2600]], ensure_ascii=False))
print("GREZZO", leggi(API + "infomobilita?per_page=30&orderby=modified&_fields=" + CAMPI))
