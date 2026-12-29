#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- OpenStreetMap: le uscite della metro (nome, lettera, ascensori) e dove si comprano i biglietti;
- ATAC: l'elenco delle biglietterie e delle rivendite, se c'e' una pagina leggibile.
"""
import collections
import json
import math
import re
import time
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
RIQUADRO = "41.65,12.20,42.12,12.85"
SERVER = ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter")


def overpass(q):
    for giro in range(3):
        for s in SERVER:
            try:
                dati = urllib.parse.urlencode({"data": f"[out:json][timeout:110];({q});out center meta;"}).encode()
                with urllib.request.urlopen(urllib.request.Request(s, headers=AGENTE, data=dati), timeout=130) as f:
                    return json.loads(f.read())["elements"]
            except Exception as e:  # noqa: BLE001
                print("riprovo", s, e)
        time.sleep(20)
    raise SystemExit("Overpass non risponde")


def posto(x):
    return (x.get("lat") or x["center"]["lat"], x.get("lon") or x["center"]["lon"])


def metri(a, b):
    return math.hypot((a[0] - b[0]) * 111195, (a[1] - b[1]) * 111195 * math.cos(math.radians(41.9)))


stazioni = overpass(f'nwr["railway"="station"]["station"="subway"]({RIQUADRO});nwr["station"="light_rail"]({RIQUADRO});')
nomi = {}
for s in stazioni:
    n = s["tags"].get("name")
    if n and n not in nomi:
        nomi[n] = posto(s)
print("STAZIONI", len(nomi), sorted(nomi))
uscite = overpass(f'node["railway"="subway_entrance"]({RIQUADRO});')
print("USCITE", len(uscite), "con nome", sum("name" in u["tags"] for u in uscite), "con ref", sum("ref" in u["tags"] for u in uscite), "con sedia", collections.Counter(u["tags"].get("wheelchair") for u in uscite))
print("CHIAVI", collections.Counter(k for u in uscite for k in u["tags"]).most_common(40))
per = collections.defaultdict(list)
for u in uscite:
    if nomi:
        n, p = min(nomi.items(), key=lambda kv: metri(kv[1], posto(u)))
        per[n].append((round(metri(p, posto(u))), u["tags"].get("ref"), u["tags"].get("name"), u["tags"].get("entrance"), u["tags"].get("wheelchair"), u["timestamp"][:4]))
for n in sorted(per):
    print("  ", n, len(per[n]), sorted(per[n], key=str))
print("SENZA USCITE", sorted(set(nomi) - set(per)))

negozi = overpass(
    f'nwr["vending"~"public_transport_tickets"]({RIQUADRO});nwr["shop"="ticket"]({RIQUADRO});nwr["tickets:public_transport"]({RIQUADRO});'
    f'nwr["shop"="tobacco"]({RIQUADRO});nwr["shop"="newsagent"]({RIQUADRO});nwr["shop"="kiosk"]({RIQUADRO});nwr["amenity"="ticket_validator"]({RIQUADRO});'
)
conta = collections.Counter()
for x in negozi:
    t = x["tags"]
    conta[(t.get("shop") or t.get("amenity"), t.get("vending"), t.get("tickets:public_transport"))] += 1
print("NEGOZI", len(negozi), conta.most_common(40))
anni = collections.Counter((x["tags"].get("shop"), x["timestamp"][:4]) for x in negozi if x["tags"].get("shop") in ("tobacco", "newsagent"))
print("ANNI", sorted(anni.items(), key=str))
print("CHIAVI TABACCHI", collections.Counter(k for x in negozi if x["tags"].get("shop") == "tobacco" for k in x["tags"]).most_common(30))
for x in negozi:
    if x["tags"].get("vending") or x["tags"].get("tickets:public_transport") or x["tags"].get("shop") == "ticket":
        print("  ", [round(v, 5) for v in posto(x)], {k: v for k, v in x["tags"].items() if k not in ("addr:city", "addr:postcode")})

for u in (
    "https://www.atac.roma.it/biglietti-e-abbonamenti/dove-acquistare",
    "https://www.atac.roma.it/biglietti-e-abbonamenti",
    "https://www.atac.roma.it/biglietterie",
    "https://www.atac.roma.it/sitemap.xml",
):
    try:
        with urllib.request.urlopen(urllib.request.Request(u, headers=AGENTE), timeout=40) as f:
            h = f.read().decode("utf-8", "replace")
        print("ATAC", u, len(h))
        trovati = sorted(set(re.findall(r'(?:href="|<loc>)([^"<]*(?:rivend|bigliett|acquist|punti)[^"<]*)', h, re.I)))
        for t in trovati[:60]:
            print("   ", t)
    except Exception as e:  # noqa: BLE001
        print("ATAC", u, e)
