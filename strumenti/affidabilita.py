#!/usr/bin/env python3
"""
L'affidabilita' delle linee di Roma: ogni ora si legge il tempo reale di Roma
Mobilita' (trip updates) e, per ogni corsa, il ritardo alla prossima fermata
rispetto all'orario. I ritardi si sommano per linea, tipo di giorno (feriale,
sabato, festivo) e fascia oraria, giorno per giorno, per le ultime 4 settimane.
Ne esce affidabilita.json: per ogni linea e fascia quante corse sono in orario
(da 1 minuto in anticipo a 5 di ritardo), il ritardo medio e quante sono oltre
i 5 minuti. L'app lo scarica e lo mostra sulla linea.

Con le stesse letture si fa la pagella: ora per ora, quanto e' puntuale e quanto e'
piena la linea (dalle posizioni dei mezzi, dove Roma Mobilita' dice se ci sono posti).
Sta in 8 file (pagelle-0.json ... pagelle-7.json): l'app scarica solo quello della sua linea.

Uso: affidabilita.py STATO.json.gz GTFS.zip USCITA.json [FEED.pb [MEZZI.pb]]
"""
import csv
import datetime as dt
import gzip
import io
import json
import os
import sys
import time
import urllib.request
import zipfile
from zoneinfo import ZoneInfo

from google.transit import gtfs_realtime_pb2

FEED = "https://romamobilita.it/sites/default/files/rome_rtgtfs_trip_updates_feed.pb"
FEED_MEZZI = "https://romamobilita.it/sites/default/files/rome_rtgtfs_vehicle_positions_feed.pb"
AGENTE = "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"
ROMA = ZoneInfo("Europe/Rome")
GIORNI_TENUTI = 28
# corse diverse (non campioni) perche' una linea in una fascia abbia un giudizio
MINIMO_CORSE = 15

# feste nazionali (piu' i santi Pietro e Paolo, patroni di Roma): si contano come domeniche
FESTE = {(1, 1), (1, 6), (4, 25), (5, 1), (6, 2), (6, 29), (8, 15), (10, 4), (11, 1), (12, 8), (12, 25), (12, 26)}


def pasqua(anno):
    a = anno % 19
    b, c = divmod(anno, 100)
    d, e = divmod(b, 4)
    f = (b + 8) // 25
    g = (b - f + 1) // 3
    h = (19 * a + b - d - g + 15) % 30
    i, k = divmod(c, 4)
    l = (32 + 2 * e + 2 * i - h - k) % 7
    m = (a + 11 * h + 22 * l) // 451
    mese = (h + l - 7 * m + 114) // 31
    giorno = ((h + l - 7 * m + 114) % 31) + 1
    return dt.date(anno, mese, giorno)


def tipo_giorno(d):
    """F feriale, S sabato, D domenica e festivi (anche Pasquetta)."""
    if (d.month, d.day) in FESTE or d == pasqua(d.year) + dt.timedelta(days=1) or d.weekday() == 6:
        return "D"
    return "S" if d.weekday() == 5 else "F"


def fascia(quando):
    """La fascia oraria: 05 (5-9), 09 (9-13), 13, 17, 21 (21-1), 01 (notte)."""
    ora = quando.hour
    for inizio in (21, 17, 13, 9, 5):
        if ora >= inizio:
            return "%02d" % inizio
    return "21" if ora < 1 else "01"


def leggi_feed(origine):
    if origine.startswith("http"):
        richiesta = urllib.request.Request(origine, headers={"User-Agent": AGENTE})
        dati = urllib.request.urlopen(richiesta, timeout=60).read()
    else:
        dati = open(origine, "rb").read()
    feed = gtfs_realtime_pb2.FeedMessage()
    feed.ParseFromString(dati)
    return feed


def prossima_fermata(tu, adesso):
    """La prima fermata non ancora passata: (stop_sequence, stop_id, istante previsto, ritardo se il feed lo dice)."""
    for stu in tu.stop_time_update:
        evento = stu.departure if stu.HasField("departure") else stu.arrival
        if not evento.HasField("time") and not evento.HasField("delay"):
            continue
        istante = evento.time if evento.HasField("time") else None
        if istante is not None and istante < adesso - 60:
            continue
        ritardo = evento.delay if evento.HasField("delay") else None
        return stu.stop_sequence if stu.HasField("stop_sequence") else None, stu.stop_id, istante, ritardo
    return None


def orari_previsti(gtfs, corse):
    """Per le corse richieste: (trip_id, stop_sequence) e (trip_id, stop_id) -> secondi dalla mezzanotte."""
    previsti = {}
    with zipfile.ZipFile(gtfs) as z, z.open("stop_times.txt") as f:
        lettore = csv.DictReader(io.TextIOWrapper(f, encoding="utf-8-sig"))
        for r in lettore:
            corsa = r["trip_id"]
            if corsa not in corse:
                continue
            orario = r.get("departure_time") or r.get("arrival_time")
            if not orario:
                continue
            h, m, s = (int(x) for x in orario.split(":"))
            secondi = h * 3600 + m * 60 + s
            previsti[(corsa, r["stop_sequence"])] = secondi
            # per fermata solo se la corsa ci passa una volta (le circolari ci ripassano)
            chiave = (corsa, "id:" + r["stop_id"])
            previsti[chiave] = None if chiave in previsti else secondi
    return previsti


def istante_previsto(secondi, previsto_reale):
    """L'istante dell'orario (secondi dalla mezzanotte del giorno di servizio), sul giorno piu' vicino al previsto in tempo reale."""
    giorno = dt.datetime.fromtimestamp(previsto_reale, ROMA).date()
    candidati = []
    # anche il giorno dopo: la corsa delle 00:05 passata in anticipo alle 23:58
    for scarto in (-1, 0, 1):
        d = giorno + dt.timedelta(days=scarto)
        # mezzogiorno meno 12 ore, come dice GTFS (giusto anche nei giorni del cambio d'ora)
        mezzogiorno = dt.datetime(d.year, d.month, d.day, 12, tzinfo=ROMA).timestamp()
        candidati.append(mezzogiorno - 12 * 3600 + secondi)
    return min(candidati, key=lambda c: abs(c - previsto_reale))


def campiona(feed, gtfs, adesso):
    """I ritardi (secondi) di questo momento: [(linea, ritardo, corsa)]."""
    da_cercare = {}
    pronti = []
    for e in feed.entity:
        if not e.HasField("trip_update"):
            continue
        tu = e.trip_update
        linea = tu.trip.route_id
        if not linea or tu.trip.schedule_relationship == gtfs_realtime_pb2.TripDescriptor.CANCELED:
            continue
        prossima = prossima_fermata(tu, adesso)
        if prossima is None:
            continue
        sequenza, fermata, istante, ritardo = prossima
        # ancora al capolinea: "ritardo 0" prima di partire non dice niente
        if sequenza is not None and sequenza <= 1 and istante is not None and istante > adesso:
            continue
        # solo le corse vicine (entro mezz'ora), anche quando il ritardo lo dice il feed: una
        # corsa che parte tra tre ore con "ritardo 0" non e' una corsa in orario
        vicina = istante is None or istante <= adesso + 30 * 60
        if ritardo is not None and vicina:
            pronti.append((linea, ritardo, tu.trip.trip_id))
        elif ritardo is None and istante is not None and vicina:
            da_cercare[tu.trip.trip_id] = (linea, sequenza, fermata, istante)
    dal_feed = len(pronti)
    per_sequenza = per_fermata = 0
    if da_cercare and gtfs:
        previsti = orari_previsti(gtfs, set(da_cercare))
        for corsa, (linea, sequenza, fermata, istante) in da_cercare.items():
            secondi = previsti.get((corsa, str(sequenza))) if sequenza is not None else None
            if secondi is not None:
                per_sequenza += 1
            else:
                secondi = previsti.get((corsa, "id:" + fermata))
                if secondi is None:
                    continue
                per_fermata += 1
            pronti.append((linea, round(istante - istante_previsto(secondi, istante)), corsa))
    # un ritardo di piu' di un'ora (o un anticipo di oltre 15 minuti) e' quasi sempre un errore del feed
    buoni = [p for p in pronti if -900 <= p[1] <= 3600]
    ritardi = sorted(p[1] for p in buoni)
    if ritardi:
        q = lambda x: ritardi[min(len(ritardi) - 1, int(x * len(ritardi)))]
        print("ritardi: %d dal feed, %d per sequenza, %d per fermata, %d scartati; 10%%=%ds mediana=%ds 90%%=%ds"
              % (dal_feed, per_sequenza, per_fermata, len(pronti) - len(buoni), q(0.1), q(0.5), q(0.9)))
    return buoni


def somma(conti, ritardo, segno):
    """Aggiunge (o toglie) una corsa: quante, secondi di ritardo, in orario, oltre 5 minuti."""
    conti[0] += segno
    conti[1] += segno * ritardo
    conti[2] += segno if -60 <= ritardo <= 300 else 0
    conti[3] += segno if ritardo > 300 else 0


def a_corse(stato):
    """Gli stati fino al 24 dicembre 2026 contavano i campioni (circa 5 per corsa): si riportano a corse."""
    if stato.get("v", 1) >= 2:
        return
    for linee in stato.get("giorni", {}).values():
        for fasce in linee.values():
            for conti in fasce.values():
                n = conti[0]
                if n > 0:
                    corse = -(-n // 5)
                    conti[:] = [corse] + [round(x * corse / n) for x in conti[1:]]
    stato["v"] = 2


def aggiungi(stato, adesso, campioni):
    a_corse(stato)
    quando = dt.datetime.fromtimestamp(adesso, ROMA)
    # dopo l'una di notte la corsa e' ancora del giorno prima
    giorno = (quando - dt.timedelta(hours=1)).date() if quando.hour < 1 else quando.date()
    chiave_fascia = tipo_giorno(giorno) + fascia(quando)
    oggi = stato.setdefault("giorni", {}).setdefault(giorno.isoformat(), {})
    # ogni corsa si conta una volta per fascia, con l'ultimo ritardo visto: i campioni sono ogni 8
    # minuti, e una corsa lunga (o in ritardo, che resta in strada di piu') peserebbe piu' delle altre
    viste = {g: v for g, v in stato.get("viste", {}).items() if g == giorno.isoformat()}
    gia = viste.setdefault(giorno.isoformat(), {}).setdefault(chiave_fascia, {})
    contate = 0
    for linea, ritardo, corsa in campioni:
        conti = oggi.setdefault(linea, {}).setdefault(chiave_fascia, [0, 0, 0, 0])
        prima = gia.get(corsa) if corsa else None
        if prima is not None:
            somma(conti, prima, -1)
        else:
            contate += 1
        somma(conti, ritardo, 1)
        if corsa:
            gia[corsa] = ritardo
    stato["viste"] = viste
    # GIORNI_TENUTI giorni compreso oggi (quattro settimane: ogni giorno della settimana pesa uguale)
    limite = (quando.date() - dt.timedelta(days=GIORNI_TENUTI - 1)).isoformat()
    for vecchio in [g for g in stato["giorni"] if g < limite]:
        del stato["giorni"][vecchio]
    return contate


# --- la pagella, ora per ora

# le settimane tenute (con quella in corso) e quante corse servono per dire qualcosa di un'ora
SETTIMANE_TENUTE = 5
MINIMO_ORA = 10
QUANTI_FILE = 8


def file_della_linea(linea):
    """In quale file sta la linea: la somma dei codici dei caratteri (come nell'app)."""
    return sum(ord(c) for c in linea) % QUANTI_FILE


def quanto_pieni(feed):
    """corsa -> 0 c'e' posto, 1 in piedi, 2 pieno, per i mezzi che lo dicono."""
    pieni = {}
    for e in feed.entity:
        if not e.HasField("vehicle") or not e.vehicle.HasField("occupancy_status"):
            continue
        s = e.vehicle.occupancy_status
        if e.vehicle.trip.trip_id and s in (0, 1, 2, 3, 4, 5, 6):
            pieni[e.vehicle.trip.trip_id] = (e.vehicle.trip.route_id, 0 if s <= 2 else 1 if s == 3 else 2)
    return pieni


def aggiungi_ore(stato, adesso, campioni, pieni):
    """
    I conti per ora: [corse, secondi di ritardo, in orario, oltre 5 minuti, corse di cui si sa
    quanto sono piene, in piedi, piene]. Una corsa conta una volta per ora: l'ultimo ritardo e
    il momento piu' pieno. Si tengono per settimana (28 giorni di conti per ora sarebbero troppi).
    """
    quando = dt.datetime.fromtimestamp(adesso, ROMA)
    giorno = (quando - dt.timedelta(hours=4)).date() if quando.hour < 4 else quando.date()
    chiave = tipo_giorno(giorno) + "%02d" % quando.hour
    lunedi = (giorno - dt.timedelta(days=giorno.weekday())).isoformat()
    conti_ore = stato.setdefault("settimane", {}).setdefault(lunedi, {})
    nome = giorno.isoformat() + "T%02d" % quando.hour
    viste = stato.get("visteOra", {})
    if viste.get("ora") != nome:
        viste = {"ora": nome, "ritardi": {}, "pieni": {}}
    stato["visteOra"] = viste

    def conti(linea):
        return conti_ore.setdefault(linea, {}).setdefault(chiave, [0] * 7)

    for linea, ritardo, corsa in campioni:
        c = conti(linea)
        prima = viste["ritardi"].get(corsa) if corsa else None
        if prima is not None:
            somma(c, prima, -1)
        somma(c, ritardo, 1)
        if corsa:
            viste["ritardi"][corsa] = ritardo
    linee = {corsa: linea for linea, _, corsa in campioni}
    for corsa, (linea, quanto) in pieni.items():
        linea = linea or linee.get(corsa)
        if not linea:
            continue
        c = conti(linea)
        prima = viste["pieni"].get(corsa)
        if prima is not None and prima >= quanto:
            continue
        if prima is None:
            c[4] += 1
        elif prima > 0:
            c[4 + prima] -= 1
        if quanto > 0:
            c[4 + quanto] += 1
        viste["pieni"][corsa] = quanto
    limite = (giorno - dt.timedelta(days=giorno.weekday() + 7 * (SETTIMANE_TENUTE - 1))).isoformat()
    for vecchia in [g for g in stato["settimane"] if g < limite]:
        del stato["settimane"][vecchia]


def pagelle(stato, adesso):
    """Gli 8 file: linea -> "F07" -> [corse, ritardo medio, % in orario, % oltre 5 minuti, corse con i posti, % in piedi, % piene]."""
    totali = {}
    for linee in stato.get("settimane", {}).values():
        for linea, ore in linee.items():
            for o, conti in ore.items():
                t = totali.setdefault(linea, {}).setdefault(o, [0] * 7)
                for i in range(7):
                    t[i] += conti[i]
    file = [{} for _ in range(QUANTI_FILE)]
    for linea, ore in totali.items():
        voci = {}
        for o, (n, secondi, puntuali, oltre5, visti, piedi, piene) in sorted(ore.items()):
            tempi = [n, round(secondi / n), round(100 * puntuali / n), round(100 * oltre5 / n)] if n >= MINIMO_ORA else [0, 0, 0, 0]
            posti = [visti, round(100 * piedi / visti), round(100 * piene / visti)] if visti >= MINIMO_ORA else []
            if tempi[0] or posti:
                voci[o] = tempi + posti
        if voci:
            file[file_della_linea(linea)][linea] = voci
    quante = len(stato.get("settimane", {}))
    return [{"v": 1, "aggiornato": int(adesso * 1000), "settimane": quante, "linee": f} for f in file]


def riassunto(stato, adesso):
    totali = {}
    for linee in stato.get("giorni", {}).values():
        for linea, fasce in linee.items():
            for f, conti in fasce.items():
                t = totali.setdefault(linea, {}).setdefault(f, [0, 0, 0, 0])
                for i in range(4):
                    t[i] += conti[i]
    linee = {}
    for linea, fasce in totali.items():
        voci = {}
        for f, (n, somma, puntuali, oltre5) in fasce.items():
            if n >= MINIMO_CORSE:
                voci[f] = [n, round(somma / n), round(100 * puntuali / n), round(100 * oltre5 / n)]
        if voci:
            linee[linea] = voci
    return {"v": 1, "aggiornato": int(adesso * 1000), "giorni": len(stato.get("giorni", {})), "linee": linee}


def main():
    percorso_stato, gtfs, uscita = sys.argv[1:4]
    origine = sys.argv[4] if len(sys.argv) > 4 else FEED
    # uno stato che c'e' ma non si legge non si sostituisce con uno vuoto (si perderebbero le settimane)
    if os.path.exists(percorso_stato) and os.path.getsize(percorso_stato) > 0:
        with gzip.open(percorso_stato, "rt") as f:
            stato = json.load(f)
    else:
        stato = {}
    adesso = time.time()
    feed = leggi_feed(origine)
    campioni = campiona(feed, gtfs if gtfs and gtfs != "-" else None, adesso)
    contate = aggiungi(stato, adesso, campioni)
    # le posizioni servono solo a sapere quanto sono pieni: se mancano, i ritardi si contano lo stesso
    try:
        pieni = quanto_pieni(leggi_feed(sys.argv[5] if len(sys.argv) > 5 else FEED_MEZZI))
    except Exception as e:  # noqa: BLE001
        print("posizioni non lette:", type(e).__name__, e)
        pieni = {}
    aggiungi_ore(stato, adesso, campioni, pieni)
    # scritti a parte e poi sostituiti: un errore a meta' non lascia un file rovinato
    with gzip.open(percorso_stato + ".nuovo", "wt") as f:
        json.dump(stato, f, separators=(",", ":"))
    os.replace(percorso_stato + ".nuovo", percorso_stato)
    r = riassunto(stato, adesso)
    with open(uscita + ".nuovo", "w") as f:
        json.dump(r, f, separators=(",", ":"))
    os.replace(uscita + ".nuovo", uscita)
    cartella = os.path.dirname(os.path.abspath(uscita))
    for i, p in enumerate(pagelle(stato, adesso)):
        percorso = os.path.join(cartella, "pagelle-%d.json" % i)
        with open(percorso + ".nuovo", "w") as f:
            json.dump(p, f, separators=(",", ":"))
        os.replace(percorso + ".nuovo", percorso)
    print("pagella: %d corse di cui si sa quanto sono piene" % len(pieni))
    print("affidabilita': %d campioni ora, %d corse nuove, %d linee con abbastanza corse, %d giorni" % (len(campioni), contate, len(r["linee"]), r["giorni"]))


if __name__ == "__main__":
    main()
