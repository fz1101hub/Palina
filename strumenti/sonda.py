#!/usr/bin/env python3
"""
Sonda degli avvisi di Roma Mobilita' (lanciata dal workflow "Sonda dei dati"):
come sono fatti davvero gli avvisi del feed (effetto, causa, linee, fermate,
titolo), per decidere quali vogliono dire "linea sospesa" o "fermata chiusa".
"""
import collections
import datetime
import urllib.request

from google.transit import gtfs_realtime_pb2 as g

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
AVVISI = "https://romamobilita.it/sites/default/files/rome_rtgtfs_service_alerts_feed.pb"

f = g.FeedMessage()
with urllib.request.urlopen(urllib.request.Request(AVVISI, headers=AGENTE), timeout=60) as r:
    f.ParseFromString(r.read())
print("avvisi:", len(f.entity))
A = g.Alert
print("effetti:", collections.Counter(A.Effect.Name(e.alert.effect) for e in f.entity))
print("cause:", collections.Counter(A.Cause.Name(e.alert.cause) for e in f.entity))
for e in f.entity:
    a = e.alert
    linee = sorted({x.route_id for x in a.informed_entity if x.route_id})
    fermate = sorted({x.stop_id for x in a.informed_entity if x.stop_id})
    per = [(datetime.datetime.fromtimestamp(p.start).strftime("%d/%m %H:%M") if p.start else "-", datetime.datetime.fromtimestamp(p.end).strftime("%d/%m %H:%M") if p.end else "-") for p in a.active_period][:2]
    t = a.header_text.translation[0].text if a.header_text.translation else ""
    d = a.description_text.translation[0].text if a.description_text.translation else ""
    print("AVV", A.Effect.Name(a.effect), A.Cause.Name(a.cause), "L", linee[:6], len(linee), "F", fermate[:4], len(fermate), per, "|", t.replace("\n", " ")[:200], "||", d.replace("\n", " ")[:260])
