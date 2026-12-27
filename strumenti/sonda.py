#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- i confini delle ZTL, dalle mappe di Roma Mobilita' (ArcGIS);
- il testo intero delle notizie sulle domeniche ecologiche e sulle ZTL.
"""
import collections
import html
import json
import re
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
WP = "https://romamobilita.it/wp-json/wp/v2/"
ARC = "https://www.arcgis.com/sharing/rest/content/items/"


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


def licenza():
    for s in ("dataset-geografici", "open-data"):
        for p in json.loads(leggi(WP + "sistemietecnologie?slug=" + s)):
            t = testo(p["content"]["rendered"])
            print("  ", s, p["link"], len(t))
            print("     ", t[:2500])
            for u in sorted(set(re.findall(r'https?://[^"\'\s<>]+', p["content"]["rendered"])))[:60]:
                if "romamobilita.it/wp-content" not in u:
                    print("       ", u[:180])


def strati(mappa, visti):
    d = json.loads(leggi(ARC + mappa + "/data?f=json"))
    for l in d.get("operationalLayers", []):
        for s in [l] + l.get("layers", []):
            u = s.get("url")
            if u and u not in visti:
                visti.add(u)
                print("      strato", s.get("title"), u, s.get("layerDefinition", {}).get("definitionExpression"))


def app(ident, visti):
    def f():
        i = json.loads(leggi(ARC + ident + "?f=json"))
        print("  ", i.get("title"), i.get("type"), "|", testo(i.get("licenseInfo") or "")[:300])
        d = json.dumps(json.loads(leggi(ARC + ident + "/data?f=json")))
        for m in sorted(set(re.findall(r'"([0-9a-f]{32})"', d))):
            if m == ident:
                continue
            try:
                j = json.loads(leggi(ARC + m + "?f=json"))
                print("     ", m, j.get("title"), j.get("type"), j.get("url"))
                if j.get("type") == "Web Map":
                    strati(m, visti)
            except Exception as e:  # noqa: BLE001
                print("     ", m, e)
    return f


def notizia(slug, tipo="primo-piano"):
    def f():
        for p in json.loads(leggi(WP + tipo + "?slug=" + slug)):
            print("  ", p["date"], p["modified"], html.unescape(p["title"]["rendered"]))
            print("  ", testo(p["content"]["rendered"])[:6000])
    return f


visti = set()
prova("Licenza", licenza)
for a in ("72c114415d1f49128e62930e2be55b63", "0cbf623c1ed247fcaf7ffa2b818b0747", "1394918957014555b48c6a721d590c7c", "ef29aaa027d5432cae2388e5b863ae36", "a23d86e53291453fb5e45ad4681e1304"):
    prova("App " + a, app(a, visti))


def cerca_mappe():
    for q in ('owner:rsm* AND (ztl OR "fascia verde")', 'orgid:rsm ztl', '"ZTL" AND Roma AND type:"Feature Service"'):
        r = json.loads(leggi("https://www.arcgis.com/sharing/rest/search?f=json&num=40&q=" + urllib.parse.quote(q)))
        print("  ", q, r.get("total"))
        for i in r.get("results", []):
            print("     ", i["id"], i["owner"], i["title"], i["type"], i.get("url"))


prova("Mappe pubbliche", cerca_mappe)


def forme():
    for u in sorted(visti):
        try:
            m = json.loads(leggi(u + "?f=json"))
            print("  ", u, m.get("name"), m.get("geometryType"), [c["name"] for c in m.get("fields", [])][:25])
            r = json.loads(leggi(u + "/query?where=1%3D1&outFields=*&returnGeometry=true&outSR=4326&f=geojson"))
            for x in r.get("features", [])[:40]:
                g = x["geometry"]
                n = sum(len(a) for a in (g["coordinates"] if g["type"] == "Polygon" else [c for b in g["coordinates"] for c in b] if g["type"] == "MultiPolygon" else [[1]]))
                print("      ", g["type"], n, {k: v for k, v in x["properties"].items() if v not in (None, "", " ")})
        except Exception as e:  # noqa: BLE001
            print("   ", u, e)


prova("Forme", forme)
prova("Domeniche 2026-27", notizia("domeniche-ecologiche-la-prima-il-15-novembre"))
for parola in ("ecologica", "smog", "polveri", "limitazioni"):
    def f(parola=parola):
        for tipo in ("primo-piano", "infomobilita"):
            for p in json.loads(leggi(WP + tipo + "?search=" + parola + "&per_page=12&orderby=modified&_fields=date,modified,title,link,slug")):
                print("   ", tipo, p["date"][:16], p["modified"][:16], html.unescape(p["title"]["rendered"]), "|", p["slug"])
    prova("Cerca " + parola, f)
