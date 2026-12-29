#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- "Roma da vedere": dove sono i luoghi piu' visitati, da OpenStreetMap (Nominatim).
"""
import json
import time
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
LUOGHI = """Basilica Papale di San Pietro
Piazza San Pietro
Musei Vaticani, Viale Vaticano
Piazza Garibaldi, Gianicolo
Piramide di Caio Cestio
Parco della Musica
Via Portuense, Porta Portese
Basilica di San Clemente al Laterano
Mausoleo di Cecilia Metella
Castello di Giulio II, Ostia Antica
Via di San Callisto
Palazzo della Civiltà Italiana, Quadrato della Concordia""".split("\n")
for n in LUOGHI:
    q = urllib.parse.urlencode({"q": n + ", Roma", "format": "jsonv2", "limit": 3, "viewbox": "12.2,42.05,12.75,41.7", "bounded": 1, "accept-language": "it"})
    try:
        with urllib.request.urlopen(urllib.request.Request("https://nominatim.openstreetmap.org/search?" + q, headers=AGENTE), timeout=40) as f:
            r = json.loads(f.read())
        print("LUOGO", n, "|", " || ".join(f"{float(x['lat']):.5f},{float(x['lon']):.5f} {x['category']}/{x['type']} {x['display_name'][:60]}" for x in r))
    except Exception as e:  # noqa: BLE001
        print("LUOGO", n, e)
    time.sleep(1.2)
