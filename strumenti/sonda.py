#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- I colori delle ferrovie laziali (FL1-FL8) scritti sulle linee di OpenStreetMap.
"""
import collections
import json
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
SERVER = ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
DOMANDA = """[out:json][timeout:90];
(relation["ref"~"^FL ?[1-8]$"](41.0,11.5,42.9,13.6);
 relation["type"="route_master"]["ref"~"^FL ?[1-8]$"];
 relation["route"~"subway|light_rail|tram|train"]["ref"~"^(A|B|B1|C|MEB|FC|RL|RV)$"](41.7,12.2,42.1,12.8););
out tags;"""
for s in SERVER:
    try:
        r = urllib.request.Request(s, urllib.parse.urlencode({"data": DOMANDA}).encode(), AGENTE)
        with urllib.request.urlopen(r, timeout=120) as f:
            elementi = json.loads(f.read())["elements"]
        break
    except Exception as e:  # noqa: BLE001
        print("SERVER", s, e)
else:
    raise SystemExit("Overpass non risponde")
conto = collections.defaultdict(collections.Counter)
for e in elementi:
    t = e["tags"]
    conto[t.get("ref", "?")][(t.get("colour"), t.get("colour:text"), t.get("ref:colour"), t.get("ref:colour_bg"), t.get("operator"))] += 1
for ref in sorted(conto):
    print("COLORE", ref, "|", "; ".join(f"{n}x {c}" for c, n in conto[ref].most_common()))
