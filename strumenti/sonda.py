#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- i posteggi dei taxi: OpenStreetMap, e se Roma Capitale li pubblica.
"""
import collections
import json
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
RIQUADRO = "41.60,12.15,42.15,12.95"


def leggi(url, dati=None):
    with urllib.request.urlopen(urllib.request.Request(url, headers=AGENTE, data=dati), timeout=110) as f:
        return f.read()


q = f'[out:json][timeout:90];nwr["amenity"="taxi"]({RIQUADRO});out center tags meta;'
for server in ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://overpass.kumi.systems/api/interpreter"):
    try:
        r = json.loads(leggi(server, urllib.parse.urlencode({"data": q}).encode()))
        if r.get("elements"):
            break
    except Exception as e:  # noqa: BLE001
        print(server, e)
e = r["elements"]
print("OSM posteggi:", len(e))
chiavi = collections.Counter(k for x in e for k in x["tags"])
print(chiavi.most_common(30))
print("anni:", sorted(collections.Counter(x["timestamp"][:4] for x in e).items()))
for x in e[:400]:
    p = (x.get("lat") or x["center"]["lat"], x.get("lon") or x["center"]["lon"])
    t = {k: v for k, v in x["tags"].items() if k != "amenity"}
    print("  ", round(p[0], 5), round(p[1], 5), x["timestamp"][:10], t)
for u in (
    "https://dati.comune.roma.it/catalog/api/3/action/package_search?q=taxi&rows=20",
    "https://www.dati.gov.it/opendata/api/3/action/package_search?q=taxi+roma&rows=20",
    "https://romamobilita.it/wp-json/wp/v2/search?search=taxi+posteggi&per_page=20",
    "https://romamobilita.it/wp-json/wp/v2/search?search=060609&per_page=20",
    "https://services2.arcgis.com/NZMqCJwY3kMjFOqf/arcgis/rest/services?f=json",
):
    try:
        testo = leggi(u).decode("utf-8", "replace")
        d = json.loads(testo)
        if "services" in d:
            print(u, [s["name"] for s in d["services"] if "taxi" in s["name"].lower() or "poste" in s["name"].lower()])
        elif isinstance(d, list):
            print(u, [(x.get("title"), x.get("url")) for x in d])
        else:
            print(u, d["result"]["count"], [(x["title"], [s["url"] for s in x.get("resources", [])][:4]) for x in d["result"]["results"]])
    except Exception as ex:  # noqa: BLE001
        print("errore", u, ex)
