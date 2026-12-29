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
LUOGHI = """Colosseo
Foro Romano
Palatino
Pantheon
Fontana di Trevi
Piazza di Spagna
Piazza Navona
Campo de' Fiori
Basilica di San Pietro
Musei Vaticani
Castel Sant'Angelo
Piazza Venezia
Vittoriano
Musei Capitolini
Bocca della Verità
Circo Massimo
Terme di Caracalla
Galleria Borghese
Villa Borghese
Piazza del Popolo
Basilica di Santa Maria Maggiore
Basilica di San Giovanni in Laterano
Basilica di San Paolo fuori le Mura
Basilica di Santa Maria in Trastevere
Belvedere del Gianicolo
Piramide Cestia
Giardino degli Aranci
Parco degli Acquedotti
Basilica di San Clemente
Catacombe di San Callisto
Catacombe di San Sebastiano
Ara Pacis
MAXXI
Terme di Diocleziano
Palazzo Massimo alle Terme
Centrale Montemartini
Palazzo della Civiltà Italiana
Parco Archeologico di Ostia Antica
Cinecittà
Stadio Olimpico
Auditorium Parco della Musica
Quartiere Coppedè
Mercato di Porta Portese
Tempio Maggiore
Largo di Torre Argentina""".split("\n")
for n in LUOGHI:
    q = urllib.parse.urlencode({"q": n + ", Roma", "format": "jsonv2", "limit": 3, "viewbox": "12.2,42.05,12.75,41.7", "bounded": 1, "accept-language": "it"})
    try:
        with urllib.request.urlopen(urllib.request.Request("https://nominatim.openstreetmap.org/search?" + q, headers=AGENTE), timeout=40) as f:
            r = json.loads(f.read())
        print("LUOGO", n, "|", " || ".join(f"{float(x['lat']):.5f},{float(x['lon']):.5f} {x['category']}/{x['type']} {x['display_name'][:60]}" for x in r))
    except Exception as e:  # noqa: BLE001
        print("LUOGO", n, e)
    time.sleep(1.2)
