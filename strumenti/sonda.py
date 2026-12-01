#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- affollamento: i campi occupancy_status / occupancy_percentage nel feed dei
  mezzi di Roma Mobilita' (e nel feed delle corse, per fermata);
- percorsi senza gradini: Transitous /v5/plan con pedestrianProfile=WHEELCHAIR.
"""
import collections
import json
import urllib.request

from google.transit import gtfs_realtime_pb2 as g

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
MEZZI = "https://romamobilita.it/sites/default/files/rome_rtgtfs_vehicle_positions_feed.pb"
CORSE = "https://romamobilita.it/sites/default/files/rome_rtgtfs_trip_updates_feed.pb"
TRANSITOUS = "https://api.transitous.org/api/v5/plan"


def leggi(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=AGENTE), timeout=60) as r:
        return r.read()


def affollamento():
    f = g.FeedMessage()
    f.ParseFromString(leggi(MEZZI))
    stati = collections.Counter()
    percentuali = 0
    linee = collections.Counter()
    for e in f.entity:
        if not e.HasField("vehicle"):
            continue
        v = e.vehicle
        if v.HasField("occupancy_status"):
            stati[g.VehiclePosition.OccupancyStatus.Name(v.occupancy_status)] += 1
            linee[v.trip.route_id] += 1
        if v.HasField("occupancy_percentage"):
            percentuali += 1
        # anche per vagone
        for c in v.multi_carriage_details:
            if c.HasField("occupancy_status"):
                stati["vagone:" + g.VehiclePosition.OccupancyStatus.Name(c.occupancy_status)] += 1
    print("MEZZI: %d entita', con affollamento: %s, con percentuale: %d" % (len(f.entity), dict(stati), percentuali))
    print("  linee con affollamento (prime 20):", linee.most_common(20))
    f2 = g.FeedMessage()
    f2.ParseFromString(leggi(CORSE))
    per_fermata = 0
    for e in f2.entity:
        if e.HasField("trip_update"):
            for s in e.trip_update.stop_time_update:
                if s.HasField("departure_occupancy_status"):
                    per_fermata += 1
    print("CORSE: %d entita', fermate con departure_occupancy_status: %d" % (len(f2.entity), per_fermata))


def accessibile():
    for profilo in ("FOOT", "WHEELCHAIR"):
        url = (TRANSITOUS + "?fromPlace=41.9009,12.5016&toPlace=41.8986,12.4769&numItineraries=3"
               "&pedestrianProfile=" + profilo)
        try:
            j = json.loads(leggi(url))
            its = j.get("itineraries", [])
            print("TRANSITOUS %s: %d itinerari; durate %s; chiavi %s" % (
                profilo, len(its), [i.get("duration") for i in its], sorted(j.keys())[:8]))
            if its:
                gambe = its[0].get("legs", [])
                print("  prima gamba:", {k: gambe[0].get(k) for k in ("mode", "routeShortName", "from", "wheelchairAccessible")} if gambe else None)
                print("  chiavi di una gamba:", sorted(gambe[1].keys()) if len(gambe) > 1 else None)
        except Exception as e:  # noqa: BLE001
            print("TRANSITOUS %s: errore %s" % (profilo, e))


if __name__ == "__main__":
    for prova in (affollamento, accessibile):
        try:
            prova()
        except Exception as e:  # noqa: BLE001
            print(prova.__name__, "errore:", e)
