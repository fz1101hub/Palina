#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- I colori delle ferrovie laziali (FL1-FL8) scritti sulle linee di OpenStreetMap.
"""
import collections
import json
import time
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
SERVER = ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
DOMANDE = [
    '[out:json][timeout:60];relation["route"="train"]["ref"~"^FL"](41.8,12.4,41.95,12.6);out tags;',
    '[out:json][timeout:60];relation["route"~"^(subway|light_rail|tram)$"](41.8,12.4,41.95,12.6);out tags;',
]


def chiedi(domanda):
    for giro in range(4):
        for s in SERVER:
            try:
                r = urllib.request.Request(s, urllib.parse.urlencode({"data": domanda}).encode(), AGENTE)
                with urllib.request.urlopen(r, timeout=90) as f:
                    return json.loads(f.read())["elements"]
            except Exception as e:  # noqa: BLE001
                print("SERVER", s, e, flush=True)
        time.sleep(15)
    return []


elementi = [e for d in DOMANDE for e in chiedi(d)]
conto = collections.defaultdict(collections.Counter)
for e in elementi:
    t = e["tags"]
    conto[t.get("ref", "?")][(t.get("colour"), t.get("colour:text"), t.get("ref:colour"), t.get("ref:colour_bg"), t.get("operator"))] += 1
for ref in sorted(conto):
    print("COLORE", ref, "|", "; ".join(f"{n}x {c}" for c, n in conto[ref].most_common()))
