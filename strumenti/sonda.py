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


# gli indirizzi esatti dell'app (Infomobilita.kt)
API = BASE + "/wp-json/wp/v2/"
CAMPI = "&_fields=id,date_gmt,modified_gmt,link,title,content,categories"
import base64  # noqa: E402
import zlib  # noqa: E402
for nome, url in (
    ("ULTIME", API + "infomobilita?per_page=25&orderby=modified" + CAMPI),
    ("INCORSO", API + "infomobilita?categories=2258,2257&categories_exclude=2656&per_page=100&orderby=modified" + CAMPI),
    ("SCIOPERI", API + "primo-piano?search=sciopero&per_page=5&orderby=modified" + CAMPI),
):
    t = leggi(url)
    b = base64.b64encode(zlib.compress(t.encode())).decode()
    for k in range(0, len(b), 4000):
        print("B64", nome, b[k:k + 4000])
