#!/usr/bin/env python3
"""Le stazioni delle FL controllate con le corse vere dei regionali di Trenitalia.

Uso: stazioni_fl.py CARTELLA_ESITO

Palina riconosce le FL (FL1...FL8) dalle stazioni che sono solo loro (LineeFL.kt,
STAZIONI_FL): i regionali su Transitous si chiamano tutti "R" o "RV". Questo
strumento prende da Transitous le corse regionali che passano dalle stazioni di
Roma e dai capolinea delle FL per il prossimo mercoledi' feriale, legge le fermate di ogni
corsa e controlla che:
  - ogni stazione degli elenchi esista con quel nome in almeno una corsa
    (un nome sbagliato o cambiato non riconoscerebbe piu' niente);
  - nessuna corsa abbia due o piu' stazioni di un'altra FL (un elenco sbagliato);
e scrive le stazioni servite da una sola FL che non sono negli elenchi
(da aggiungere, se servono).

Scrive in CARTELLA_ESITO:
  fl-rapporto.txt  il rapporto da leggere
  fl-corse.json    le corse lette (capolinea, FL riconosciuta, stazioni)
Esce con 1 se c'e' qualcosa da correggere (cosi' il controllo settimanale avvisa).
"""
import datetime
import json
import os
import re
import sys
import time
import unicodedata
import zoneinfo
import urllib.parse
import urllib.request

RADICE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SORGENTE = os.path.join(RADICE, "motore", "src", "commonMain", "kotlin", "it", "palinaroma", "dati", "LineeFL.kt")
API = "https://api.transitous.org/api"
AGENTE = "PalinaRoma (+https://github.com/fz1101hub/Palina)"
TRENITALIA = "it-trenitalia_"
MODI_REGIONALI = {"REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "SUBURBAN", "RAIL"}
CATEGORIE = {"R", "RV", "REG", "RE", "REGIONALE", "REGIONALE VELOCE", ""}

# Le stazioni da cui si leggono le partenze: Roma e i capolinea delle FL
STAZIONI_DI_PARTENZA = [
    "Roma Termini", "Roma Tiburtina", "Roma Ostiense", "Roma Trastevere", "Roma S.Pietro", "Roma Tuscolana",
    "Fiumicino Aeroporto", "Orte", "Fara Sabina", "Tivoli", "Guidonia", "Cesano", "Bracciano", "Viterbo",
    "Frascati", "Albano Laziale", "Velletri", "Civitavecchia", "Ladispoli", "Frosinone", "Cassino",
    "Colleferro", "Latina", "Formia", "Nettuno", "Ciampino",
]


def normalizza(testo):
    """Come normalizza() del motore: minuscolo, senza accenti e punteggiatura."""
    t = unicodedata.normalize("NFD", testo)
    t = "".join(c for c in t if unicodedata.category(c) != "Mn").lower()
    return re.sub(r"[^a-z0-9]+", " ", t).strip()


def leggi_elenchi():
    """STAZIONI_FL da LineeFL.kt: {"FL1": ["fiumicino aeroporto", ...], ...}."""
    testo = open(SORGENTE, encoding="utf-8").read()
    blocco = testo[testo.index("STAZIONI_FL"):testo.index("FIRME_FL")]
    elenchi = {}
    for m in re.finditer(r'"(FL\d)"\s+to\s+listOf\((.*?)\)', blocco, re.S):
        elenchi[m.group(1)] = re.findall(r'"([^"]+)"', m.group(2))
    if len(elenchi) != 8:
        raise SystemExit(f"elenchi delle FL non letti da LineeFL.kt ({len(elenchi)} su 8)")
    return elenchi


def leggi_fuori():
    """FUORI_DALLE_FL e NON_A_TERMINI da LineeFL.kt: le citta' dei regionali che non sono FL, le FL che non vanno a Termini."""
    testo = open(SORGENTE, encoding="utf-8").read()
    fuori = re.findall(r'"([^"]+)"', re.search(r"FUORI_DALLE_FL = listOf\((.*?)\)", testo, re.S).group(1))
    non_a_termini = set(re.findall(r'"(FL\d)"', re.search(r"NON_A_TERMINI = setOf\((.*?)\)", testo, re.S).group(1)))
    return fuori, non_a_termini


FUORI, NON_A_TERMINI = leggi_fuori()


def linea_fl(stazioni, firme):
    """Come lineaFL() del motore: per ogni stazione la firma piu' lunga che c'e', poi i voti."""
    voti = {}
    nomi = [" " + normalizza(n) + " " for n in stazioni]
    if any(f" {f} " in n for n in nomi for f in FUORI):
        return None, voti
    for nome in stazioni:
        n = " " + normalizza(nome) + " "
        trovate = [(f, fl) for f, fl in firme if f in n]
        if not trovate:
            continue
        lunga = max(len(f) for f, _ in trovate)
        for fl in {fl for f, fl in trovate if len(f) == lunga}:
            voti[fl] = voti.get(fl, 0) + 1
    if not voti:
        return None, voti
    migliore = max(voti.values())
    vincenti = [fl for fl, v in voti.items() if v == migliore]
    if vincenti[0] in NON_A_TERMINI and any(" roma termini " in n for n in nomi):
        return None, {}
    return (vincenti[0] if len(vincenti) == 1 else None), voti


def scarica(percorso, parametri, tentativi=3):
    url = API + percorso + "?" + urllib.parse.urlencode(parametri)
    for i in range(tentativi):
        try:
            richiesta = urllib.request.Request(url, headers={"User-Agent": AGENTE, "Accept": "application/json"})
            with urllib.request.urlopen(richiesta, timeout=40) as r:
                return json.loads(r.read().decode("utf-8"))
        except Exception as e:  # rete, 429, 5xx: si riprova piu' piano
            if i == tentativi - 1:
                print(f"non riuscito: {url} ({e})", file=sys.stderr)
                return None
            time.sleep(3 * (i + 1))
        finally:
            time.sleep(0.4)


def stazione_trenitalia(nome):
    """L'id di Transitous della stazione Trenitalia [nome] (la prima trovata)."""
    risultati = scarica("/v1/geocode", {"text": nome, "type": "STOP", "language": "it"}) or []
    for r in risultati:
        if str(r.get("id", "")).startswith(TRENITALIA):
            return r["id"], r.get("name", nome)
    return None, None


def partenze_regionali(stop_id, inizio):
    """Le partenze regionali da [stop_id] tra le 5 e le 23 del giorno di [inizio], a finestre di 3 ore."""
    viste = []
    for ore in range(0, 18, 3):
        istante = (inizio + datetime.timedelta(hours=ore)).astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        dati = scarica("/v5/stoptimes", {"stopId": stop_id, "time": istante, "window": 3 * 3600, "n": 200, "language": "it"})
        for v in (dati or {}).get("stopTimes", []):
            if v.get("mode") not in MODI_REGIONALI:
                continue
            if not str(v.get("tripId", "")).count(TRENITALIA.rstrip("_")):
                continue
            nome = (v.get("routeShortName") or v.get("displayName") or "").strip().upper()
            if nome not in CATEGORIE:
                continue
            viste.append(v)
    return viste


def fermate_della_corsa(trip_id):
    dati = scarica("/v5/trip", {"tripId": trip_id, "language": "it"})
    if not dati:
        return None
    for tratto in dati.get("legs", []):
        if tratto.get("mode") in ("WALK", "BIKE", "CAR"):
            continue
        nomi = [tratto.get("from", {}).get("name", "")]
        nomi += [s.get("name", "") for s in tratto.get("intermediateStops", [])]
        nomi.append(tratto.get("to", {}).get("name", ""))
        return [n for n in nomi if n]
    return None


# le feste in cui i treni fanno l'orario festivo
FESTE = {(1, 1), (1, 6), (4, 25), (5, 1), (6, 2), (8, 15), (10, 4), (11, 1), (12, 8), (12, 24), (12, 25), (12, 26), (12, 31)}


def giorno_feriale(adesso):
    """Il prossimo mercoledi' che non e' una festa (da domani in poi)."""
    giorno = adesso + datetime.timedelta(days=1)
    while giorno.weekday() != 2 or (giorno.month, giorno.day) in FESTE:
        giorno += datetime.timedelta(days=1)
    return giorno


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    uscita = sys.argv[1]
    os.makedirs(uscita, exist_ok=True)
    elenchi = leggi_elenchi()
    firme = [(" " + s + " ", fl) for fl, nomi in elenchi.items() for s in nomi]

    # il prossimo mercoledi' (feriale: tutte le corse), dalle 5 ora di Roma
    roma = zoneinfo.ZoneInfo("Europe/Rome")
    domani = giorno_feriale(datetime.datetime.now(roma)).replace(hour=5, minute=0, second=0, microsecond=0)

    # 1. le partenze regionali dalle stazioni di Roma e dai capolinea
    corse = {}
    stazioni_lette = []
    for nome in STAZIONI_DI_PARTENZA:
        stop_id, trovata = stazione_trenitalia(nome)
        if not stop_id:
            stazioni_lette.append(f"{nome}: non trovata su Transitous")
            continue
        partenze = partenze_regionali(stop_id, domani)
        stazioni_lette.append(f"{nome}: {trovata} ({stop_id}), {len(partenze)} partenze regionali")
        for v in partenze:
            # per ogni direzione al massimo 5 corse (non tutti i treni fermano dappertutto)
            chiave = (v.get("headsign", ""), v.get("routeShortName", ""))
            gruppo = [c for c in corse.values() if c["chiave"] == chiave]
            if len(gruppo) < 5 and v["tripId"] not in corse:
                corse[v["tripId"]] = {"chiave": chiave, "headsign": v.get("headsign", ""), "categoria": v.get("routeShortName", "")}

    # 2. le fermate di ogni corsa e la FL riconosciuta
    for trip_id, c in list(corse.items()):
        fermate = fermate_della_corsa(trip_id)
        # le corse ad anello o che ripassano dalle stesse stazioni sono errori dei dati, non linee
        if not fermate or len(fermate) < 3 or fermate[0] == fermate[-1] or len(set(fermate)) < len(fermate):
            del corse[trip_id]
            continue
        fl, voti = linea_fl(fermate, firme)
        c.update({"fermate": fermate, "fl": fl, "voti": voti})

    # 3. i controlli
    tutte_le_fermate = {" " + normalizza(n) + " " for c in corse.values() for n in c["fermate"]}
    mai_viste = {fl: [s for s in nomi if not any(f" {s} " in n for n in tutte_le_fermate)] for fl, nomi in elenchi.items()}
    mai_viste = {fl: v for fl, v in mai_viste.items() if v}
    # una corsa e' sbagliata se ha almeno due stazioni di un'altra FL: un capolinea in comune (Orte, Viterbo)
    # e' di un regionale che non e' una FL (Roma-Orte-Viterbo), non un errore degli elenchi
    miste = [c for c in corse.values() if len(c["voti"]) > 1 and sorted(c["voti"].values())[-2] >= 2]
    non_riconosciute = [c for c in corse.values() if c["fl"] is None]

    # le stazioni servite solo da corse di una FL, che non sono negli elenchi
    per_stazione = {}
    for c in corse.values():
        if not c["fl"]:
            continue
        for n in c["fermate"]:
            per_stazione.setdefault(n, set()).add(c["fl"])
    candidate = {}
    for n, fls in sorted(per_stazione.items()):
        if len(fls) == 1 and not any(f in " " + normalizza(n) + " " for f, _ in firme) and not normalizza(n).startswith("roma "):
            candidate.setdefault(next(iter(fls)), []).append(n)

    righe = [
        f"Stazioni delle FL controllate con Transitous il {datetime.date.today().isoformat()} (corse di {domani.date().isoformat()})",
        f"corse regionali lette: {len(corse)}",
        "",
        "== Stazioni da cui si sono lette le partenze",
        *stazioni_lette,
        "",
        "== Nomi degli elenchi mai trovati nelle corse (da correggere: il nome non riconosce niente)",
    ]
    righe += [f"{fl}: " + ", ".join(v) for fl, v in sorted(mai_viste.items())] or ["nessuno"]
    righe += ["", "== Corse con stazioni di FL diverse (un elenco ha una stazione sbagliata)"]
    righe += [
        f"{c['fermate'][0]} → {c['fermate'][-1]}: {c['voti']} — " + ", ".join(
            n for n in c["fermate"] if any(f in " " + normalizza(n) + " " for f, _ in firme)
        )
        for c in miste
    ] or ["nessuna"]
    righe += ["", "== Corse senza FL riconosciuta (solo stazioni di Roma o di piu' FL)"]
    righe += [f"{c['fermate'][0]} → {c['fermate'][-1]} ({len(c['fermate'])} fermate)" for c in non_riconosciute] or ["nessuna"]
    righe += ["", "== Stazioni di una sola FL non negli elenchi (da aggiungere se servono)"]
    righe += [f"{fl}: " + ", ".join(v) for fl, v in sorted(candidate.items())] or ["nessuna"]
    righe += ["", "== Le corse per FL (capolinea)"]
    for fl in sorted(elenchi):
        capolinea = sorted({f"{c['fermate'][0]} → {c['fermate'][-1]}" for c in corse.values() if c["fl"] == fl})
        righe.append(f"{fl}: " + ("; ".join(capolinea) if capolinea else "nessuna corsa"))
    rapporto = "\n".join(righe) + "\n"
    open(os.path.join(uscita, "fl-rapporto.txt"), "w", encoding="utf-8").write(rapporto)
    json.dump(
        [{"corsa": k, **{x: v for x, v in c.items() if x != "chiave"}} for k, c in corse.items()],
        open(os.path.join(uscita, "fl-corse.json"), "w", encoding="utf-8"),
        ensure_ascii=False,
        indent=1,
    )
    print(rapporto)
    if len(corse) < 30:
        print("troppo poche corse lette: Transitous non risponde come al solito", file=sys.stderr)
        return 1
    return 1 if (mai_viste or miste) else 0


if __name__ == "__main__":
    sys.exit(main())
