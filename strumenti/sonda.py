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
INFERNETTO = "41.7395,12.3790"
CASAL_PALOCCO = "41.7560,12.3650"
SETTEBAGNI = "42.0030,12.5160"
TERMINI = "41.9009,12.5020"
COLOSSEO = "41.8902,12.4922"
FCO = "41.7937,12.2519"
CIA = "41.7998,12.5934"

prova("parcheggi in OpenStreetMap", osm)
prova("ATAC", atac)
prova("auto + mezzi, Infernetto -> Colosseo", lambda: scrivi(piano(fromPlace=INFERNETTO, toPlace=COLOSSEO, time=alle(9), preTransitModes="CAR_PARKING", maxPreTransitTime=1800)))
prova("auto + mezzi con CAR_PARKING e WALK, Settebagni -> Termini, arriva entro", lambda: scrivi(piano(fromPlace=SETTEBAGNI, toPlace=TERMINI, time=alle(9), arriveBy="true", preTransitModes="CAR_PARKING,WALK", maxPreTransitTime=1800)))
prova("solo auto, Infernetto -> parcheggio EUR Magliana", lambda: scrivi(piano(fromPlace=INFERNETTO, toPlace="41.8396,12.4625", time=alle(9), directModes="CAR", transitModes="", maxDirectTime=5400)))
prova("solo auto, senza transitModes", lambda: scrivi(piano(fromPlace=INFERNETTO, toPlace="41.8396,12.4625", time=alle(9), directModes="CAR", maxDirectTime=5400), 2))
prova("rientro: dai mezzi all'auto", lambda: scrivi(piano(fromPlace=COLOSSEO, toPlace=INFERNETTO, time=alle(19), postTransitModes="CAR_PARKING", maxPostTransitTime=1800), 2))
prova("Termini -> Fiumicino entro le 9:40", lambda: scrivi(piano(fromPlace=TERMINI, toPlace=FCO, time=alle(9, 40), arriveBy="true", numItineraries=8), 9))
prova("Termini -> Ciampino entro le 9:40", lambda: scrivi(piano(fromPlace=TERMINI, toPlace=CIA, time=alle(9, 40), arriveBy="true", numItineraries=8), 9))
prova("Trastevere -> Fiumicino alle 4:30", lambda: scrivi(piano(fromPlace="41.8896,12.4697", toPlace=FCO, time=alle(5, 30), arriveBy="true", numItineraries=6), 7))
for t in ("Fiumicino Aeroporto", "Aeroporto di Ciampino", "Aeroporto Leonardo da Vinci"):
    prova("geocode " + t, lambda t=t: [print("  ", v.get("type"), v.get("name"), v.get("lat"), v.get("lon"), v.get("id")) for v in json.loads(leggi(API + "/v1/geocode?" + urllib.parse.urlencode({"text": t, "language": "it", "place": "41.9,12.5"})))[:6]])
