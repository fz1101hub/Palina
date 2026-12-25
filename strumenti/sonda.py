"""Sonda in sola lettura: com'e' fatto il calendario dell'orario GTFS di Roma (e dei treni Cotral)."""
import collections, csv, io, sys, urllib.request, zipfile

AGENTE = "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"
FONTI = {
    "roma": ["https://romamobilita.it/sites/default/files/rome_static_gtfs.zip", "https://files.mobilitydatabase.org/mdb-1294/latest.zip"],
    "ferro": ["http://travel.mob.cotralspa.it:7777/GTFS/GTFS_FERRO.zip"],
}


def scarica(nome):
    for url in FONTI[nome]:
        try:
            r = urllib.request.Request(url, headers={"User-Agent": AGENTE})
            dati = urllib.request.urlopen(r, timeout=300).read()
            print(nome, url, len(dati) // 1_000_000, "MB")
            return zipfile.ZipFile(io.BytesIO(dati))
        except Exception as e:
            print(nome, url, "NO", e)


def righe(z, file):
    voce = next((n for n in z.namelist() if n.split("/")[-1] == file), None)
    if not voce:
        return
    with z.open(voce) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, "utf-8-sig"))


def secondi(t):
    try:
        h, m, s = t.split(":")
        return int(h) * 3600 + int(m) * 60 + int(s)
    except Exception:
        return None


def guarda(nome):
    z = scarica(nome)
    if not z:
        return
    print("file:", {n: z.getinfo(n).file_size for n in z.namelist()})
    cal = list(righe(z, "calendar.txt"))
    print("calendar:", len(cal), cal[:3])
    date = collections.defaultdict(set)
    tipi = collections.Counter()
    for r in righe(z, "calendar_dates.txt"):
        tipi[r["exception_type"]] += 1
        if r["exception_type"] == "1":
            date[r["service_id"]].add(r["date"])
    print("calendar_dates:", dict(tipi), "servizi", len(date))
    tutte = sorted({d for s in date.values() for d in s})
    print("date:", tutte[:1], tutte[-1:], len(tutte))
    corse, per_servizio = {}, collections.Counter()
    for r in righe(z, "trips.txt"):
        corse[r["trip_id"]] = (r["route_id"], r.get("direction_id", ""), r["service_id"])
        per_servizio[r["service_id"]] += 1
    print("corse:", len(corse), "servizi usati:", len(per_servizio))
    for s, n in per_servizio.most_common(25):
        print("  ", s, n, len(date.get(s, ())), sorted(date.get(s, ()))[:4])
    per_giorno = collections.Counter()
    for s, n in per_servizio.items():
        for d in date.get(s, ()):
            per_giorno[d] += n
    print("corse al giorno:", sorted(per_giorno.items())[:16])
    # estremi e durate
    primo, ultimo, conta = {}, {}, collections.Counter()
    vuoti = tot = 0
    esempi = collections.defaultdict(list)
    for r in righe(z, "stop_times.txt"):
        tot += 1
        t = r["trip_id"]
        p = int(r["stop_sequence"])
        s = secondi(r["departure_time"])
        if s is None:
            vuoti += 1
        conta[t] += 1
        if t not in primo or p < primo[t][0]:
            primo[t] = (p, r["stop_id"], s)
        if t not in ultimo or p > ultimo[t][0]:
            ultimo[t] = (p, r["stop_id"], secondi(r["arrival_time"]))
        if corse.get(t, ("",))[0] in ("MEA", "64") and len(esempi[t]) < 6 and len(esempi) < 4:
            esempi[t].append((p, r["stop_id"], r["arrival_time"], r["departure_time"]))
    print("stop_times:", tot, "senza ora:", vuoti)
    for t, e in list(esempi.items())[:4]:
        print("  ", t, corse[t], e)
    schemi = collections.defaultdict(collections.Counter)
    for t, (linea, d, _) in corse.items():
        if t in primo:
            schemi[(linea, d)][(primo[t][1], ultimo[t][1], conta[t])] += 1
    piene = sum(max(c.values()) for c in schemi.values())
    print("schemi:", len(schemi), "corse con gli estremi e il numero di fermate piu' comuni:", piene, "su", len(corse))
    for k in (("MEA", "0"), ("MEB", "0"), ("MEB1", "0"), ("64", "0"), ("70", "0"), ("590", "0"), ("8", "0"), ("nMA", "0"), ("H", "0")):
        print("  ", k, schemi.get(k, collections.Counter()).most_common(5))
    print("oltre mezzanotte:", sum(1 for t in primo if (primo[t][2] or 0) >= 86400), "massimo", max((u[2] or 0) for u in ultimo.values()) / 3600)
    print("frequencies:", sum(1 for _ in righe(z, "frequencies.txt")))
    print("notturne:", sorted({l for l, _, _ in corse.values() if l.lower().startswith("n")})[:60])


for n in FONTI:
    print("=====", n)
    guarda(n)
    sys.stdout.flush()
