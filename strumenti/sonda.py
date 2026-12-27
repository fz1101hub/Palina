#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- ZTL: orari sul sito di Roma Mobilita', stato dei varchi, confini (GeoServices), notizie;
- quanto sono pieni i mezzi (occupancy nelle posizioni di Roma Mobilita');
- nasoni e bagni pubblici: OpenStreetMap.
"""
import collections
import html
import json
import re
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}


def leggi(url, dati=None, secondi=90):
    r = urllib.request.Request(url, headers=AGENTE, data=dati)
    with urllib.request.urlopen(r, timeout=secondi) as f:
        return f.read()


def prova(nome, f):
    print("\n== " + nome, flush=True)
    try:
        f()
    except Exception as e:  # noqa: BLE001
        corpo = e.read()[:300] if hasattr(e, "read") else b""
        print("  errore:", type(e).__name__, e, corpo)


def testo(pagina):
    p = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", " ", pagina)
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", p)))


def collegamenti(pagina, chiave):
    visti = []
    for u, t in re.findall(r'(?is)<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>', pagina):
        if re.search(chiave, u + " " + t, re.I) and u not in visti:
            visti.append(u)
            print("   ", re.sub(r"<[^>]+>|\s+", " ", t).strip()[:70], "->", u)


def pagina(url, chiave, intorno=None, quanto=1800):
    def f():
        p = leggi(url).decode("utf-8", "replace")
        print("  ", len(p), "byte")
        collegamenti(p, chiave)
        t = testo(p)
        if intorno:
            for m in list(re.finditer(intorno, t, re.I))[:3]:
                print("   ...", t[max(0, m.start() - 100):m.start() + quanto])
        for u in sorted(set(re.findall(r'https?://[^"\'\s<>]+(?:MapServer|FeatureServer)[^"\'\s<>]*', p)))[:80]:
            print("    gis:", u)
        for u in sorted(set(re.findall(r'https?://[^"\'\s<>]*(?:api|json|varchi|ztl)[^"\'\s<>]*', p, re.I)))[:60]:
            print("    api:", u)
    return f


def wp(url):
    def f():
        for p in json.loads(leggi(url))[:15]:
            t = p.get("title", {}).get("rendered") if isinstance(p.get("title"), dict) else p.get("title")
            c = testo(p.get("content", {}).get("rendered", "") if isinstance(p.get("content"), dict) else "")
            print("   ", p.get("date"), "|", html.unescape(str(t)), "|", p.get("link"))
            print("        ", c[:700])
    return f


def affollamento():
    from google.transit import gtfs_realtime_pb2
    f = gtfs_realtime_pb2.FeedMessage()
    f.ParseFromString(leggi("https://romamobilita.it/sites/default/files/rome_rtgtfs_vehicle_positions_feed.pb"))
    v = [e.vehicle for e in f.entity if e.HasField("vehicle")]
    print("   mezzi", len(v), "con occupancy_status", sum(x.HasField("occupancy_status") for x in v), "con percentuale", sum(x.HasField("occupancy_percentage") for x in v))
    print("  ", collections.Counter(gtfs_realtime_pb2.VehiclePosition.OccupancyStatus.Name(x.occupancy_status) for x in v if x.HasField("occupancy_status")))
    print("   linee:", collections.Counter(x.trip.route_id for x in v).most_common(20))


def osm(filtro, nome):
    def f():
        q = f"[out:json][timeout:80];({filtro});out center tags;"
        r = None
        for server in ("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter", "https://overpass.private.coffee/api/interpreter"):
            try:
                r = json.loads(leggi(server, urllib.parse.urlencode({"data": q}).encode(), 100))
                break
            except Exception as e:  # noqa: BLE001
                print("   ", server, e)
        if not r:
            return
        e = r["elements"]
        print("  ", nome, len(e), "dati del", r.get("osm3s", {}).get("timestamp_osm_base"))
        chiavi = collections.Counter(k for x in e for k in x.get("tags", {}))
        print("  ", chiavi.most_common(40))
        for k in ("amenity", "man_made", "fountain", "drinking_water:type", "access", "fee", "wheelchair", "charge", "seasonal", "operator", "building", "indoor", "disused", "toilets:access", "level", "operational_status"):
            c = collections.Counter(x["tags"].get(k) for x in e if x.get("tags", {}).get(k))
            if c:
                print("     ", k, c.most_common(12))
        for x in e[:12]:
            print("     ", x["type"], x.get("lat", x.get("center", {}).get("lat")), x.get("lon", x.get("center", {}).get("lon")), x.get("tags"))
        orari = collections.Counter(x["tags"].get("opening_hours") for x in e if x.get("tags", {}).get("opening_hours"))
        print("      orari", orari.most_common(25))
    return f


R = "41.65,12.23,42.14,12.86"
prova("ZTL: la pagina degli orari", pagina("https://romamobilita.it/it/muoversiaroma/auto-moto/ZTL-centro", "ztl|varc|fascia|ecolog", "orari", 2500))
prova("ZTL: pagina di partenza del sito", pagina("https://romamobilita.it/", "ztl|varc|fascia|ecolog|blocco", "ztl|varchi", 500))
prova("Dati geografici", pagina("https://romamobilita.it/node/20984", "ztl|ltz|gate|varc|confin|bound|gis|map", "licen", 500))
for percorso in ("posts", "news", "primo-piano", "types"):
    prova("WordPress " + percorso, wp(f"https://romamobilita.it/wp-json/wp/v2/{percorso}?search=ztl&per_page=8") if percorso != "types" else (lambda: print("  ", list(json.loads(leggi("https://romamobilita.it/wp-json/wp/v2/types")).items())[:40])))
prova("WordPress domenica ecologica", wp("https://romamobilita.it/wp-json/wp/v2/posts?search=ecologic&per_page=6"))
prova("Affollamento", affollamento)
prova("Nasoni e fontanelle", osm(f'nwr["amenity"="drinking_water"]({R});nwr["man_made"="drinking_fountain"]({R});nwr["fountain"~"nasone|drinking"]({R});', "fontanelle"))
prova("Bagni", osm(f'nwr["amenity"="toilets"]({R});', "bagni"))
