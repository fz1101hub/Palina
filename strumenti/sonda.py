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


WP = "https://romamobilita.it/wp-json/wp/v2/"


def pagina_ztl():
    r = json.loads(leggi(WP + "muoversi-a-roma/237971"))
    print("   modificata", r.get("modified"), r.get("modified_gmt"), "campi", list(r))
    h = r["content"]["rendered"]
    print("   lungo", len(h))
    print("   iframe:", re.findall(r'(?:src|data-[a-z-]*src[a-z-]*)="([^"]*(?:arcgis|gis|map)[^"]*)"', h, re.I))
    print("<<<HTML")
    # senza stili ne' attributi, a pezzi
    h = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", "", h)
    h = re.sub(r"<(\w+)[^>]*>", r"<\1>", h)
    h = re.sub(r"\s+", " ", h)
    for k in range(0, len(h), 4000):
        print(h[k:k + 4000])
    print("HTML>>>")
    e = json.loads(leggi(WP + "muoversi-a-roma/237971?_fields=modified,content"))
    print("   con _fields:", len(json.dumps(e)))


def tipi():
    r = json.loads(leggi(WP + "types"))
    print("  ", {k: v["rest_base"] for k, v in r.items()})


def cerca(tipo, parola, da="2025-09-01"):
    def f():
        u = WP + tipo + "?" + urllib.parse.urlencode({"search": parola, "per_page": 30, "after": da + "T00:00:00", "_fields": "id,date,modified,title,content,link"})
        for p in json.loads(leggi(u)):
            print("   #", p["date"], p["modified"], "|", html.unescape(p["title"]["rendered"]), "|", p["link"])
            print("     ", testo(p["content"]["rendered"])[:1600])
    return f


def confini():
    q = """[out:json][timeout:80];(
relation["boundary"~"limited_traffic|low_emission|restricted"](41.65,12.23,42.14,12.86);
nwr["name"~"ZTL|traffico limitato|fascia verde|anello ferroviario",i](41.65,12.23,42.14,12.86);
relation["zone:traffic"](41.65,12.23,42.14,12.86););out tags bb;"""
    r = json.loads(leggi("https://overpass-api.de/api/interpreter", urllib.parse.urlencode({"data": q}).encode(), 100))
    for x in r["elements"][:80]:
        print("     ", x["type"], x["id"], x.get("bounds"), x.get("tags"))


def trova(url):
    def f():
        p = leggi(url).decode("utf-8", "replace")
        print("  ", url, len(p))
        for u in sorted(set(re.findall(r'https?:[^"\'\s<>]+', p))):
            if re.search(r"arcgis|gis|MapServer|FeatureServer|waab|opendata|dataset", u, re.I):
                print("    ", u[:200])
    return f


prova("Tipi", tipi)
prova("Pagina ZTL", pagina_ztl)
prova("Ricerca open data", lambda: [print("   ", x["title"], x["url"], x.get("subtype")) for x in json.loads(leggi(WP + "search?search=open%20data&per_page=20"))])
prova("Ricerca dataset", lambda: [print("   ", x["title"], x["url"], x.get("subtype")) for x in json.loads(leggi(WP + "search?search=dataset&per_page=20"))])
for u in ("https://romamobilita.it/sistemi-e-tecnologie/open-data/", "https://romamobilita.it/it/tecnologie/open-data/dataset", "https://romamobilita.it/en/node/574", "https://romamobilita.it/muoversi-a-roma/ztl-in-centro/", "https://romamobilita.it/"):
    prova("Cerca servizi in " + u, trova(u))
for tipo in ("primo-piano", "infomobilita"):
    for parola in ("domenica ecologica", "smog", "blocco", "fascia verde", "ztl"):
        prova(f"{tipo}: {parola}", cerca(tipo, parola))
prova("Confini in OSM", confini)
