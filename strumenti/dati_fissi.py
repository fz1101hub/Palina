#!/usr/bin/env python3
"""
I dati che cambiano di rado e stanno dentro l'app (servono anche senza rete):
- i confini delle ZTL e della Fascia Verde: Roma Servizi per la Mobilita', CC BY 3.0 IT
  (https://romamobilita.it/sistemi-e-tecnologie/dataset-geografici/);
- nasoni, fontanelle, case dell'acqua, bagni pubblici, posteggi dei taxi, dove si comprano i biglietti e
  le uscite della metro: OpenStreetMap, ODbL.

Scrive i file Kotlin del motore. Il workflow "Dati fissi" lo lancia (da qui le fonti si
raggiungono, da un computer qualunque anche) e mette i file sul ramo "dati-fissi".

uso: dati_fissi.py CARTELLA
"""
import collections
import datetime as dt
import json
import math
import os
import re
import sys
import time
import urllib.parse
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
ARCGIS = "https://services2.arcgis.com/NZMqCJwY3kMjFOqf/arcgis/rest/services"
OVERPASS = ("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
# Roma, il litorale, i Castelli e Tivoli
RIQUADRO = "41.60,12.15,42.15,12.95"

# zona -> (servizio/strato, tolleranza in metri). Il Centro di notte comprende Monti, come nella mappa ufficiale
ZONE = {
    "CENTRO_GIORNO": (["ZTL_Centro_Storico_Diurna_2025/FeatureServer/1"], 4),
    "CENTRO_NOTTE": (["ZTL_Centro_notturna/FeatureServer/2", "ZTL_Centro_notturna/FeatureServer/3"], 4),
    "TRIDENTE": (["ZTL_Tridente/FeatureServer/1"], 4),
    "TRASTEVERE_GIORNO": (["ZTL_Trastevere/FeatureServer/1"], 4),
    "TRASTEVERE_NOTTE": (["ZTL_Trastevere/FeatureServer/2"], 4),
    "SAN_LORENZO": (["San_Lorenzo/FeatureServer/1"], 4),
    "TESTACCIO": (["Testaccio/FeatureServer/1"], 4),
    "FASCIA_VERDE": (["ZTL_Fascia_Verde/FeatureServer/1"], 12),
}


def leggi(url, dati=None, secondi=120):
    r = urllib.request.Request(url, headers=AGENTE, data=dati)
    with urllib.request.urlopen(r, timeout=secondi) as f:
        return json.loads(f.read())


def metri(a, b):
    k = math.cos(math.radians(41.9))
    return math.hypot((a[0] - b[0]) * 111195, (a[1] - b[1]) * 111195 * k)


def distanza_da_segmento(p, a, b):
    k = math.cos(math.radians(41.9))
    ax, ay, bx, by, px, py = a[1] * k, a[0], b[1] * k, b[0], p[1] * k, p[0]
    dx, dy = bx - ax, by - ay
    q = dx * dx + dy * dy
    t = 0 if q == 0 else max(0, min(1, ((px - ax) * dx + (py - ay) * dy) / q))
    return math.hypot(px - ax - t * dx, py - ay - t * dy) * 111195


def semplifica(punti, tolleranza):
    """Douglas-Peucker, senza ricorsione."""
    tieni = {0, len(punti) - 1}
    pila = [(0, len(punti) - 1)]
    while pila:
        i, j = pila.pop()
        lontano, quale = 0, None
        for k in range(i + 1, j):
            d = distanza_da_segmento(punti[k], punti[i], punti[j])
            if d > lontano:
                lontano, quale = d, k
        if quale is not None and lontano > tolleranza:
            tieni.add(quale)
            pila += [(i, quale), (quale, j)]
    return [punti[k] for k in sorted(tieni)]


def codifica(punti):
    """I punti (lat, lon) nel formato "polyline" (5 decimali): corto e tutto ASCII."""
    fuori, plat, plon = [], 0, 0
    for lat, lon in punti:
        a, o = round(lat * 1e5), round(lon * 1e5)
        for v in (a - plat, o - plon):
            v = ~(v << 1) if v < 0 else v << 1
            while v >= 0x20:
                fuori.append(chr((0x20 | (v & 0x1F)) + 63))
                v >>= 5
            fuori.append(chr(v + 63))
        plat, plon = a, o
    return "".join(fuori)


def stringa(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


def area(anello):
    k = math.cos(math.radians(41.9))
    s = 0
    for (a, b), (c, d) in zip(anello, anello[1:] + anello[:1]):
        s += (b * c - d * a) * k * 111195 ** 2
    return abs(s) / 2


def confini():
    fuori = {}
    for zona, (strati, tolleranza) in ZONE.items():
        anelli = []
        for s in strati:
            r = leggi(f"{ARCGIS}/{s}/query?where=1%3D1&outFields=FID&returnGeometry=true&outSR=4326&f=json")
            for x in r["features"]:
                g = x.get("geometry") or {}
                for a in g.get("rings", g.get("paths", [])):
                    punti = [(p[1], p[0]) for p in a]
                    if len(punti) < 4:
                        continue
                    if metri(punti[0], punti[-1]) > 1:
                        punti.append(punti[0])
                    grande = area(punti)
                    # i ritagli minuscoli sono errori di disegno
                    if grande < 2000:
                        continue
                    # un anello si semplifica a meta' per volta (il primo e l'ultimo punto coincidono)
                    m = max(range(len(punti)), key=lambda k: metri(punti[0], punti[k]))
                    corti = semplifica(punti[:m + 1], tolleranza) + semplifica(punti[m:], tolleranza)[1:]
                    print(f"  {zona}: {len(punti)} -> {len(corti)} punti, {grande / 1e6:.3f} km2")
                    anelli.append(corti)
        if not anelli:
            raise SystemExit("nessun confine per " + zona)
        fuori[zona] = anelli
    return fuori


def overpass(filtro, cosa="tags"):
    q = f"[out:json][timeout:100];({filtro});out center {cosa};"
    for giro in range(3):
        for server in OVERPASS:
            try:
                r = leggi(server, urllib.parse.urlencode({"data": q}).encode(), 130)
                if r.get("elements"):
                    return r
            except Exception as e:  # noqa: BLE001
                print("  ", server, e)
        time.sleep(20)
    raise SystemExit("OpenStreetMap non risponde")


def morton(lat, lon):
    a, o = int((lat - 41) * 65536 / 2), int((lon - 12) * 65536 / 2)
    return sum(((a >> i & 1) << (2 * i + 1)) | ((o >> i & 1) << (2 * i)) for i in range(16))


def posto(x):
    return (x.get("lat") or x["center"]["lat"], x.get("lon") or x["center"]["lon"])


def acqua():
    r = overpass(f'nwr["amenity"="drinking_water"]({RIQUADRO});nwr["man_made"="water_tap"]["drinking_water"="yes"]({RIQUADRO});nwr["amenity"="water_point"]["drinking_water"!="no"]({RIQUADRO});')
    fuori, tipi = [], collections.Counter()
    for x in r["elements"]:
        t = x["tags"]
        if t.get("access") in ("private", "no", "customers", "permit") or t.get("disused") == "yes" or t.get("operational_status") in ("non-operational", "out_of_order", "closed"):
            continue
        if t.get("drinking_water") == "no" or t.get("drinking_water:legal") == "no" or t.get("wetap:status") in ("broken", "not working") or t.get("indoor") == "yes":
            continue
        nome = (t.get("name", "") + " " + t.get("description", "")).lower()
        if t.get("building") == "water_dispenser" or t.get("vending") == "water" or "casa dell'acqua" in nome or "casa dell’acqua" in nome or "casina dell'acqua" in nome:
            tipo = "c"
        elif t.get("fountain") in ("nasone", "roman_wolf"):
            tipo = "n"
        else:
            tipo = "f"
        tipi[tipo] += 1
        fuori.append((posto(x), tipo))
    print("  acqua:", len(fuori), dict(tipi))
    return fuori, r["osm3s"]["timestamp_osm_base"][:10]


SEDIA = {"yes": 1, "designated": 1, "limited": 2, "no": 3}


def bagni():
    r = overpass(f'nwr["amenity"="toilets"]({RIQUADRO});')
    fuori = []
    for x in r["elements"]:
        t = x["tags"]
        if t.get("access") in ("private", "no", "permit") or t.get("disused") == "yes" or t.get("airside") == "yes" or t.get("operational_status") in ("non-operational", "closed"):
            continue
        paga = {"no": 1, "yes": 2}.get(t.get("fee"), 2 if t.get("charge") or t.get("fee") else 0)
        sedia = SEDIA.get(t.get("wheelchair") or t.get("toilets:wheelchair"), 0)
        clienti = 1 if t.get("access") == "customers" else 0
        fuori.append((posto(x), chr(65 + paga + 3 * sedia + 12 * clienti)))
    print("  bagni:", len(fuori), collections.Counter(c for _, c in fuori).most_common(8))
    return fuori


def taxi():
    """
    I posteggi dei taxi. In OpenStreetMap ce ne sono di segnati nel 2010 e mai piu' guardati: quelli
    vecchi valgono solo se c'e' anche una colonnina di Roma Servizi per la Mobilita' li' vicino
    (l'elenco e' del 2020 e non dice dove sono tutti: serve solo da conferma).
    """
    colonnine = []
    for x in leggi(f"{ARCGIS}/Colonnine_TAXI/FeatureServer/0/query?where=1%3D1&outFields=column4&returnGeometry=true&outSR=4326&f=json")["features"]:
        g = x.get("geometry") or {}
        nota = (x["attributes"].get("column4") or "").lower()
        if g.get("y") and "eliminata" not in nota:
            colonnine.append((g["y"], g["x"]))
    r = overpass(f'nwr["amenity"="taxi"]({RIQUADRO});', "meta")
    fuori, scartati = [], 0
    for x in r["elements"]:
        t = x["tags"]
        # le sedi delle cooperative e i mototaxi non sono posteggi
        if t.get("access") in ("private", "no") or t.get("disused") == "yes" or t.get("taxi_vehicle", "motorcar") != "motorcar" or "3570" in t.get("name", "") or t.get("office"):
            continue
        dove = posto(x)
        recente = max(t.get("check_date", ""), x.get("timestamp", ""))[:4] >= "2018"
        if not recente and not any(metri(dove, c) < 250 for c in colonnine):
            scartati += 1
            continue
        nome = t.get("name") or t.get("description") or ""
        nome = re.sub(r"\b0?60609\b", "", nome)
        nome = re.sub(r"^(stazione |parcheggio |posteggio )?taxi\b", "", nome.strip(), flags=re.I).strip(" -·|")
        fuori.append((dove, nome if len(nome) <= 40 else ""))
    # segnato due volte (l'area e il punto): vale quello col nome
    scelti = []
    for p in sorted(fuori, key=lambda p: p[1] == ""):
        if not any(metri(p[0], q[0]) < 60 for q in scelti):
            scelti.append(p)
    print("  taxi:", len(scelti), "su", len(r["elements"]), "- vecchi e non confermati:", scartati, "-", sum(1 for p in scelti if p[1]), "col nome")
    return sorted(scelti, key=lambda p: morton(*p[0]))


AEROPORTO = (41.77, 12.22, 41.83, 12.28)


def stazioni_metro():
    """Le stazioni della metro: hanno tutte le biglietterie automatiche."""
    r = overpass(f'nwr["railway"="station"]["station"="subway"]({RIQUADRO});')
    per = {}
    for x in r["elements"]:
        t = x["tags"]
        nome = re.sub(r"\s+Metro [ABC]$", "", t.get("name", "")).strip()
        if nome and "disused" not in t and t.get("network", "") != "Cotral" and nome not in per:
            per[nome] = posto(x)
    return per


def biglietti(stazioni):
    """
    Dove si comprano i biglietti: m la metro (con le automatiche), a una macchinetta, b una biglietteria
    di ATAC o Cotral, t un tabaccaio, e un'edicola. Tabaccai ed edicole di solito li vendono, ma OpenStreetMap
    non lo dice: valgono solo quelli controllati dal 2019 in poi.
    """
    r = overpass(
        f'nwr["vending"~"public_transport_tickets"]({RIQUADRO});nwr["shop"="ticket"]({RIQUADRO});nwr["shop"="tobacco"]({RIQUADRO});nwr["shop"="newsagent"]({RIQUADRO});', "meta")
    fuori = [(p, "m", n) for n, p in stazioni.items()]
    for x in r["elements"]:
        t, p = x["tags"], posto(x)
        dentro = AEROPORTO[0] < p[0] < AEROPORTO[2] and AEROPORTO[1] < p[1] < AEROPORTO[3]
        gestore = (t.get("operator", "") + " " + t.get("name", "") + " " + t.get("network", "")).lower()
        recente = max(t.get("check_date", ""), x.get("timestamp", ""))[:4] >= "2019"
        if "public_transport_tickets" in t.get("vending", ""):
            # quelle di Trenitalia e Italo non vendono i biglietti di Roma; all'aeroporto sono dei treni
            if dentro or (gestore.strip() and "atac" not in gestore):
                continue
            tipo, nome = "a", ""
        elif t.get("shop") == "ticket":
            if t.get("tickets:public_transport") != "yes" and not re.search(r"\batac\b|a\.t\.a\.c|cotral", gestore):
                continue
            tipo, nome = "b", "Cotral" if "cotral" in gestore and "atac" not in gestore and "a.t.a.c" not in gestore else "ATAC"
        elif t.get("shop") in ("tobacco", "newsagent"):
            if not recente or dentro or t.get("vending") or t.get("amenity") == "vending_machine" or t.get("access") in ("private", "no"):
                continue
            tipo = "t" if t["shop"] == "tobacco" else "e"
            nome = t.get("name", "")
            nome = "" if re.fullmatch(r"(?i)(edicola|giornali|tabacchi|tabaccheria|tabaccaio|newsstand|bar tabacchi)?", nome.strip()) or len(nome) > 32 else nome.strip()
        else:
            continue
        fuori.append((p, tipo, nome))
    # una macchinetta nella stazione e' gia' detta dalla stazione; lo stesso negozio segnato due volte vale una
    scelti = []
    for x in sorted(fuori, key=lambda x: "mbate".index(x[1])):
        if x[1] == "a" and any(y[1] == "m" and metri(x[0], y[0]) < 170 for y in scelti):
            continue
        if any(y[1] == x[1] and metri(x[0], y[0]) < (150 if x[1] == "m" else 15) for y in scelti):
            continue
        scelti.append(x)
    print("  biglietti:", len(scelti), collections.Counter(x[1] for x in scelti), "-", sum(1 for x in scelti if x[2]), "col nome")
    return sorted(scelti, key=lambda x: morton(*x[0]))


def uscite(stazioni):
    """
    Le uscite della metro, con la strada su cui sbucano (la piu' vicina entro 45 metri) e se hanno
    l'ascensore o la rampa (0 non si sa, 1 si', 2 in parte, 3 no).
    """
    r = overpass(f'node["railway"="subway_entrance"]({RIQUADRO});')
    q = f'[out:json][timeout:150];node["railway"="subway_entrance"]({RIQUADRO})->.u;way(around.u:45)["highway"]["name"];out geom tags;'
    strade = None
    for giro in range(3):
        for server in OVERPASS:
            try:
                strade = leggi(server, urllib.parse.urlencode({"data": q}).encode(), 180).get("elements")
                if strade:
                    break
            except Exception as e:  # noqa: BLE001
                print("  ", server, e)
        if strade:
            break
        time.sleep(20)
    if not strade:
        raise SystemExit("niente strade vicino alle uscite")
    fuori = []
    for x in r["elements"]:
        t, p = x["tags"], posto(x)
        if t.get("entrance") == "parking" or t.get("access") in ("no", "private") or "parcheggio" in t.get("name", "").lower():
            continue
        # quelle della metro, non i sottopassi: vicino a una stazione
        if min(metri(p, q2) for q2 in stazioni.values()) > 520:
            continue
        vicine = []
        for w in strade:
            g = w.get("geometry") or []
            d = min((distanza_da_segmento(p, (a["lat"], a["lon"]), (b["lat"], b["lon"])) for a, b in zip(g, g[1:])), default=999)
            if d < 45:
                # una piazza o una via vera valgono piu' di un passaggio interno
                vicine.append((d + (15 if w["tags"]["highway"] in ("service", "footway", "steps", "path") else 0), w["tags"]["name"]))
        ref = t.get("ref", "")
        fuori.append((p, min(vicine)[1] if vicine else "", ref if re.fullmatch(r"[A-Z]?\d{1,2}|[A-Z]", ref) else "", SEDIA.get(t.get("wheelchair"), 0)))
    print("  uscite:", len(fuori), "con la strada", sum(1 for x in fuori if x[1]), "con la lettera", sum(1 for x in fuori if x[2]))
    for x in fuori:
        print("     ", min(stazioni, key=lambda n: metri(stazioni[n], x[0])), "|", x[1], "|", x[2], x[3])
    return sorted(fuori, key=lambda x: morton(*x[0]))


def senza_doppi(punti, vicino):
    """In ordine di vicinanza (codificati sono piu' corti), senza quelli segnati due volte."""
    punti = sorted(punti, key=lambda p: morton(*p[0]))
    fuori = []
    for p in punti:
        if not any(metri(p[0], q[0]) < vicino and p[1] == q[1] for q in fuori[-12:]):
            fuori.append(p)
    return fuori


def a_pezzi(s, quanto=8000):
    return " +\n    ".join(stringa(s[i:i + quanto]) for i in range(0, len(s), quanto))


def main():
    cartella = sys.argv[1]
    os.makedirs(cartella, exist_ok=True)
    oggi = dt.date.today().isoformat()
    zone = confini()
    with open(os.path.join(cartella, "ConfiniZtl.kt"), "w") as f:
        f.write("package it.palinaroma.dati\n\n")
        f.write("// Scritto da strumenti/dati_fissi.py: non si cambia a mano.\n")
        f.write("// Confini di Roma Servizi per la Mobilità (CC BY 3.0 IT), del " + oggi + ".\n\n")
        f.write("/** Per zona, gli anelli dei confini nel formato \"polyline\" (5 decimali). */\n")
        f.write("internal val CONFINI_ZTL: Map<String, List<String>> = mapOf(\n")
        for z, anelli in zone.items():
            f.write(f"    \"{z}\" to listOf(\n")
            for a in anelli:
                f.write("        " + stringa(codifica(a)) + ",\n")
            f.write("    ),\n")
        f.write(")\n")
    fontane, del_giorno = acqua()
    fontane = senza_doppi(fontane, 3)
    wc = senza_doppi(bagni(), 8)
    posteggi = taxi()
    metro = stazioni_metro()
    vendite = biglietti(metro)
    porte = uscite(metro)
    if len(metro) < 65 or len(vendite) < 300 or len(porte) < 200:
        raise SystemExit(f"troppo pochi: {len(metro)} stazioni, {len(vendite)} rivendite, {len(porte)} uscite")
    if len(fontane) < 1500 or len(wc) < 150 or len(posteggi) < 70:
        raise SystemExit(f"troppo pochi: {len(fontane)} fontane, {len(wc)} bagni, {len(posteggi)} posteggi dei taxi")
    with open(os.path.join(cartella, "PuntiUtiliDati.kt"), "w") as f:
        f.write("package it.palinaroma.dati\n\n")
        f.write("// Scritto da strumenti/dati_fissi.py: non si cambia a mano.\n")
        f.write("// © OpenStreetMap contributors (ODbL).\n\n")
        f.write(f'internal const val PUNTI_DEL = "{del_giorno}"\n\n')
        f.write("/** Le posizioni in formato \"polyline\"; per ognuna, nello stesso ordine, n nasone, f fontanella, c casa dell'acqua. */\n")
        f.write("internal const val ACQUA_DOVE: String =\n    " + a_pezzi(codifica([p[0] for p in fontane])) + "\n\n")
        f.write("internal const val ACQUA_TIPI: String =\n    " + a_pezzi("".join(p[1] for p in fontane)) + "\n\n")
        f.write("/** I bagni: 'A' + (0 non si sa, 1 gratis, 2 a pagamento) + 3 × (0 non si sa, 1 accessibile, 2 in parte, 3 no) + 12 se solo per clienti. */\n")
        f.write("internal const val BAGNI_DOVE: String =\n    " + a_pezzi(codifica([p[0] for p in wc])) + "\n\n")
        f.write("internal const val BAGNI_TIPI: String =\n    " + a_pezzi("".join(p[1] for p in wc)) + "\n\n")
        f.write("/** I posteggi dei taxi e i loro nomi, nello stesso ordine (vuoto se non si sa). */\n")
        f.write("internal const val TAXI_DOVE: String =\n    " + a_pezzi(codifica([p[0] for p in posteggi])) + "\n\n")
        f.write("internal const val TAXI_NOMI: String =\n    " + a_pezzi("|".join(p[1].replace("|", " ") for p in posteggi)) + "\n\n")
        f.write("/** Dove si comprano i biglietti: m la metro, a una macchinetta, b una biglietteria, t un tabaccaio, e un'edicola. */\n")
        f.write("internal const val VENDITE_DOVE: String =\n    " + a_pezzi(codifica([p[0] for p in vendite])) + "\n\n")
        f.write("internal const val VENDITE_TIPI: String =\n    " + a_pezzi("".join(p[1] for p in vendite)) + "\n\n")
        f.write("internal const val VENDITE_NOMI: String =\n    " + a_pezzi("|".join(p[2].replace("|", " ") for p in vendite)) + "\n\n")
        f.write("/** Le uscite della metro: la strada, la lettera o il numero, e se sono accessibili (0 non si sa, 1 si', 2 in parte, 3 no). */\n")
        f.write("internal const val USCITE_DOVE: String =\n    " + a_pezzi(codifica([p[0] for p in porte])) + "\n\n")
        f.write("internal const val USCITE_STRADE: String =\n    " + a_pezzi("|".join(p[1].replace("|", " ") for p in porte)) + "\n\n")
        f.write("internal const val USCITE_LETTERE: String =\n    " + a_pezzi("|".join(p[2] for p in porte)) + "\n\n")
        f.write("internal const val USCITE_SEDIA: String =\n    " + a_pezzi("".join(str(p[3]) for p in porte)) + "\n")
    print("scritti", {n: os.path.getsize(os.path.join(cartella, n)) for n in os.listdir(cartella)})


if __name__ == "__main__":
    main()
