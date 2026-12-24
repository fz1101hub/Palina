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


print(leggi(BASE + "/robots.txt")[:1500])
pagina = leggi(BASE + "/infomobilita/oggi-a-roma/")
print("LINK DICHIARATI")
for m in re.findall(r"<link[^>]+(?:alternate|api\.w\.org)[^>]*>", pagina):
    print(" ", m[:300])
i = pagina.find("valida fino al")
if i < 0:
    i = pagina.lower().find("fino al")
print("SCHEDA GREZZA")
print(pagina[max(0, i - 2500): i + 1800])
print("TITOLI")
for m in re.findall(r"<h[1-6][^>]*>\s*<a[^>]+href=\"([^\"]*/infomobilita/[^\"]+)\"[^>]*>(.*?)</a>", pagina, re.S)[:40]:
    print(" ", m[0], "|", re.sub(r"\s+", " ", re.sub("<[^>]+>", "", m[1])).strip())
print("AJAX", sorted(set(re.findall(r"(?:admin-ajax\.php|wp-json[^\"'\\ ]*)", pagina)))[:20])

# l'API di WordPress, se la pagina la dichiara
api = re.search(r"<link[^>]+api\.w\.org[^>]+href=[\"']([^\"']+)", pagina) or re.search(r"href=[\"']([^\"']+)[\"'][^>]+api\.w\.org", pagina)
if api:
    radice = api.group(1)
    tipi = leggi(radice.rstrip("/") + "/wp/v2/types")
    try:
        for nome, t in json.loads(tipi).items():
            print("  tipo", nome, t.get("rest_base"), t.get("name"))
            if "infomob" in (nome + str(t.get("name"))).lower() or "avvis" in nome.lower():
                testo = leggi(radice.rstrip("/") + "/wp/v2/" + t["rest_base"] + "?per_page=5")
                print(testo[:6000])
    except Exception as e:  # noqa: BLE001
        print("  non e' JSON:", e, tipi[:300])

print("AVVISO SINGOLO")
una = leggi(BASE + "/infomobilita/metro-a-chiusa-stazione-re-di-roma/")
k = una.find("Validit")
print(una[max(0, k - 2500): k + 2500])
print([m[:300] for m in re.findall(r"<link[^>]+(?:alternate|api\.w\.org)[^>]*>", una)])
