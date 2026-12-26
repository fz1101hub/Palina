#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- parcheggi di scambio di Roma: OpenStreetMap (park_ride) e la pagina di ATAC;
- Transitous: in auto fino a un parcheggio (CAR_PARKING), solo auto (CAR);
- aeroporti: come risponde a "Fiumicino" e "Ciampino", e i tragitti per arrivarci entro un'ora.
"""
import datetime
import json
import re
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
API = "https://api.transitous.org/api"


def leggi(url, dati=None, secondi=90):
    r = urllib.request.Request(url, headers=AGENTE, data=dati)
    with urllib.request.urlopen(r, timeout=secondi) as f:
        return f.read()


def prova(nome, f):
    print("\n== " + nome)
    try:
        f()
    except Exception as e:  # noqa: BLE001
        corpo = e.read()[:400] if hasattr(e, "read") else b""
        print("  errore:", type(e).__name__, e, corpo)


def piano(**p):
    base = {"numItineraries": "4", "language": "it"}
    base.update({k: str(v) for k, v in p.items()})
    return json.loads(leggi(API + "/v5/plan?" + urllib.parse.urlencode(base)))


def scrivi(r, quanti=5):
    for nome in ("direct", "itineraries"):
        for i in r.get(nome, [])[:quanti]:
            tratti = []
            for l in i["legs"]:
                n = l.get("displayName") or l.get("routeShortName") or ""
                tratti.append(f"{l['mode']}{'/' + n if n else ''} {l['duration'] // 60}' ({l['from'].get('name')} -> {l['to'].get('name')}{', ' + str(l['from'].get('vertexType')) + '/' + str(l['to'].get('vertexType'))})")
            print(f"  {nome[:4]} {i['startTime']} -> {i['endTime']} {i['duration'] // 60}' {i.get('transfers')} cambi")
            for t in tratti:
                print("      ", t)


def osm():
    q = """[out:json][timeout:60];
(nwr["amenity"="parking"]["park_ride"](41.6,12.2,42.1,12.9);
 nwr["amenity"="parking"]["name"~"scambio",i](41.6,12.2,42.1,12.9);
 nwr["amenity"="parking"]["operator"~"atac",i](41.6,12.2,42.1,12.9););
out center tags;"""
    r = None
    for server in ("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter"):
        try:
            r = json.loads(leggi(server, urllib.parse.urlencode({"data": q}).encode()))
            break
        except Exception as e:  # noqa: BLE001
            print("  ", server, e)
    for e in sorted((r or {}).get("elements", []), key=lambda e: e["tags"].get("name", "")):
        t = e["tags"]
        c = e.get("center", e)
        print("  ", e["type"][0] + str(e["id"]), round(c["lat"], 5), round(c["lon"], 5), "|", t.get("name"), "|", "pr=" + str(t.get("park_ride")), "op=" + str(t.get("operator")), "cap=" + str(t.get("capacity")), "fee=" + str(t.get("fee")), "access=" + str(t.get("access")))


def atac():
    for u in ("https://www.atac.roma.it/utenti/sosta/parcheggi-di-scambio", "https://www.atac.roma.it/sosta-e-parcheggi/parcheggi-di-scambio", "https://www.atac.roma.it/tempi-e-percorsi/parcheggi-di-scambio", "https://romamobilita.it/it/servizi/parcheggi/parcheggi-scambio"):
        try:
            t = leggi(u, secondi=30).decode("utf8", "replace")
            s = re.sub(r"<(script|style).*?</\1>", " ", t, flags=re.S)
            s = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", s))
            i = s.lower().find("scambio")
            print("  ", u, len(t), "|", s[max(0, i - 100):i + 2500])
        except Exception as e:  # noqa: BLE001
            print("  ", u, e)


oggi = datetime.date.today() + datetime.timedelta(days=(7 - datetime.date.today().weekday()) % 7 or 7)
alle = lambda h, m=0: f"{oggi}T{h - 1:02d}:{m:02d}:00Z"
TERMINI = "41.9009,12.5020"


def molti():
    parcheggi = ["41.82607;12.48119", "41.838;12.46272", "41.79576;12.40467", "41.84427;12.58665", "41.98808;12.49494"]
    for sep in (",", None):
        for extra in ({}, {"maxMatchingDistance": "250"}):
            p = {"one": "41.7395;12.3790", "mode": "CAR", "max": "5400", "arriveBy": "false", **extra}
            q = urllib.parse.urlencode(p) + ("&many=" + urllib.parse.quote(",".join(parcheggi)) if sep else "".join("&many=" + urllib.parse.quote(x) for x in parcheggi))
            for v in ("v1", "v5"):
                try:
                    print("  ", v, sep, extra, leggi(API + f"/{v}/one-to-many?" + q)[:500])
                except Exception as e:  # noqa: BLE001
                    print("  ", v, sep, extra, e, e.read()[:200] if hasattr(e, "read") else "")


prova("auto: da uno a molti", molti)
for nome, dove in {"stazione (codice)": "it-trenitalia_08412", "T3 marciapiede": "41.79530,12.25250", "T1": "41.79390,12.24980", "T3 dentro": "41.79480,12.25120", "fermata Cotral T3": "it-Lazio-Cotral_f10921"}.items():
    prova("Fiumicino, " + nome, lambda dove=dove: scrivi(piano(fromPlace=TERMINI, toPlace=dove, time=alle(9, 40), arriveBy="true", numItineraries=3), 3))
prova("Fiumicino di notte (stazione)", lambda: scrivi(piano(fromPlace=TERMINI, toPlace="it-trenitalia_08412", time=alle(5, 30), arriveBy="true", numItineraries=3), 3))
prova("fermate vicino ai terminal", lambda: [print("  ", v.get("type"), v.get("name"), v.get("lat"), v.get("lon"), v.get("id")) for v in json.loads(leggi(API + "/v1/geocode?" + urllib.parse.urlencode({"text": "Fiumicino Aeroporto Terminal", "language": "it", "place": "41.79,12.25", "numResults": "20"})))])
