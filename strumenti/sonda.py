#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- le colonnine dei taxi di Roma Servizi per la Mobilita' (ArcGIS), confrontate con OpenStreetMap.
"""
import collections
import json
import math
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
BASE = "https://services2.arcgis.com/NZMqCJwY3kMjFOqf/arcgis/rest/services/Colonnine_TAXI"
RIQUADRO = "41.60,12.15,42.15,12.95"


def leggi(url, dati=None):
    with urllib.request.urlopen(urllib.request.Request(url, headers=AGENTE, data=dati), timeout=110) as f:
        return json.loads(f.read())


d = leggi(BASE + "/FeatureServer?f=json")
print("SERVIZIO", {k: d.get(k) for k in ("serviceDescription", "description", "copyrightText", "serviceItemId")}, [(l["id"], l["name"]) for l in d.get("layers", [])])
try:
    i = leggi(f"https://www.arcgis.com/sharing/rest/content/items/{d['serviceItemId']}?f=json")
    print("SCHEDA", {k: i.get(k) for k in ("title", "snippet", "description", "licenseInfo", "accessInformation", "created", "modified", "tags")})
except Exception as e:  # noqa: BLE001
    print("scheda", e)
ufficiali = []
for l in d["layers"]:
    u = f"{BASE}/FeatureServer/{l['id']}"
    m = leggi(u + "?f=json")
    print("STRATO", l["id"], l["name"], m.get("geometryType"), m.get("editingInfo"), [(c["name"], c.get("alias")) for c in m["fields"]])
    r = leggi(u + "/query?where=1%3D1&outFields=*&returnGeometry=true&outSR=4326&f=json")
    print("QUANTI", len(r["features"]))
    for x in r["features"]:
        g = x.get("geometry") or {}
        ufficiali.append((g.get("y"), g.get("x")))
        print("  ", round(g.get("y") or 0, 5), round(g.get("x") or 0, 5), {k: v for k, v in x["attributes"].items() if v not in (None, "", " ", 0)})
q = f'[out:json][timeout:90];nwr["amenity"="taxi"]({RIQUADRO});out center tags;'
osm = []
for server in ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter"):
    try:
        osm = [(x.get("lat") or x["center"]["lat"], x.get("lon") or x["center"]["lon"], x["tags"].get("name", "")) for x in leggi(server, urllib.parse.urlencode({"data": q}).encode())["elements"]]
        if osm:
            break
    except Exception as e:  # noqa: BLE001
        print(server, e)


def metri(a, b):
    return math.hypot((a[0] - b[0]) * 111195, (a[1] - b[1]) * 111195 * math.cos(math.radians(41.9)))


vicini = sorted(min(metri(u, o) for o in osm) for u in ufficiali if u[0])
print("DAGLI UFFICIALI A OSM: mediana", round(vicini[len(vicini) // 2]), "entro 80 m", sum(v < 80 for v in vicini), "entro 200 m", sum(v < 200 for v in vicini), "su", len(vicini))
soli = [o for o in osm if min(metri(u, o) for u in ufficiali if u[0]) > 200]
print("SOLO IN OSM", len(soli), soli)
