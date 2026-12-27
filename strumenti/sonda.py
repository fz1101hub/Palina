#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- l'elenco dei servizi geografici di Roma Mobilita' (ArcGIS), per i confini delle ZTL.
"""
import json
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
BASE = "https://services2.arcgis.com/NZMqCJwY3kMjFOqf/arcgis/rest/services"


def leggi(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=AGENTE), timeout=90) as f:
        return json.loads(f.read())


tutti = leggi(BASE + "?f=json").get("services", [])
print("servizi", len(tutti))
for s in tutti:
    print("  ", s["name"], s["type"])
for s in tutti:
    n = s["name"].lower()
    if not any(p in n for p in ("ztl", "fascia", "verde", "appia", "tridente", "anello")):
        continue
    try:
        d = leggi(f"{BASE}/{urllib.parse.quote(s['name'])}/FeatureServer?f=json")
        for l in d.get("layers", []):
            u = f"{BASE}/{urllib.parse.quote(s['name'])}/FeatureServer/{l['id']}"
            m = leggi(u + "?f=json")
            r = leggi(u + "/query?where=1%3D1&outFields=*&returnGeometry=true&outSR=4326&f=json&resultRecordCount=6")
            print("==", s["name"], l["id"], l["name"], m.get("geometryType"), "modificato", m.get("editingInfo"))
            for x in r.get("features", []):
                g = x.get("geometry") or {}
                n = [len(a) for a in g.get("rings", g.get("paths", []))]
                print("     ", n, {k: v for k, v in x["attributes"].items() if v not in (None, "", " ", 0)})
    except Exception as e:  # noqa: BLE001
        print("  errore", s["name"], e)
