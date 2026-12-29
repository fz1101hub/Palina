#!/usr/bin/env python3
"""Dal prototipo al file Kotlin: stesse coordinate, con i codici delle fermate presi dagli orari."""
import re, sqlite3, sys, unicodedata
sys.argv = ["x"]
src = open("/tmp/mappa/disegno.py").read()
g = {}
exec(compile(src[:src.index("f = []\n")], "disegno", "exec"), g)
o = sqlite3.connect("/tmp/mappa/orario.db"); r = sqlite3.connect("/tmp/mappa/reti.db")
def norma(s):
    s = unicodedata.normalize("NFD", s.lower()); s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]+", " ", s.replace("/", " ")).strip()
treni = {}
for i, n, la, lo in r.execute("select id,nome,lat,lon from fermate where id like 'T:%' and id not like '%platform%'"):
    treni.setdefault(norma(re.sub(r"^Roma ", "", n)), (i, n, la, lo))
FLN = {"aurelia": "aurelia", "ladispoli": "ladispoli cerveteri", "nomentana": "nomentana ll", "settebagni": "sette bagni", "piana bella": "piana bella montelibretti", "s filippo neri": "s filippo neri", "cesano": "cesano di roma",
       "guidonia": "guidonia montecelio", "pomezia": "pomezia s palomba", "roma tuscolana": "tuscolana", "la rustica uir": "la rustica uir", "vigna clara": "vigna clara pes", "s pietro": "s pietro"}
def treno(n):
    k = norma(n); k = FLN.get(k, k)
    if k not in treni: raise SystemExit("manca il treno " + n)
    return treni[k][0]
ferma = {}
def percorso(db, l): return [x[0] for x in db.execute("select fermata from percorso_fermate where linea=? and direzione=0 order by posizione", (l,))]
mea = percorso(o, "MEA")[::-1]; meb = percorso(o, "MEB"); meb1 = percorso(o, "MEB1"); mec = percorso(o, "MEC")[::-1]
mm = percorso(r, "F:ROMALIDO"); rn = percorso(r, "F:RVURB")
if mm[0] != "F:RL_PORTASPAOLO": mm = mm[::-1]
if rn[0] != "F:RN_FLAMINIO": rn = rn[::-1]
LIN = {"A": ("MEA", mea), "B": ("MEB,MEB1", meb), "B1": ("MEB1", meb1[-4:]), "C": ("MEC", mec), "MM": ("F:ROMALIDO", mm), "RN": ("F:RVURB", rn)}
nomi = {i: n for i, n in list(o.execute("select id,nome from fermate where id like 'A%' or id like 'B%' or id like 'C%'")) + list(r.execute("select id,nome from fermate"))}
tracce, staz = [], []
def dentro(p, a, b):
    L = ((b[0]-a[0])**2+(b[1]-a[1])**2)**.5
    if L == 0: return None
    t = ((p[0]-a[0])*(b[0]-a[0])+(p[1]-a[1])*(b[1]-a[1]))/L/L
    d = abs((p[0]-a[0])*(b[1]-a[1])-(p[1]-a[1])*(b[0]-a[0]))/L
    return t if -0.001 <= t <= 1.001 and d < 6 else None
SEN = {n: (x, y) for n, x, y in [("Termini", 620, 560), ("San Giovanni", 620, 680), ("Colosseo", 500, 680)]}
nodi = {"Termini", "San Giovanni", "Colosseo", "Piramide", "Flaminio", "Valle Aurelia", "Tiburtina", "Bologna"}
capi = {"Battistini", "Anagnina", "Laurentina", "Rebibbia", "Jonio", "Pantano"}
def etichetta(nome, x, y, dove, s):
    peso, corpo = (700, 13.5) if nome in nodi else (600, 12.5) if s == 9 and nome in capi else (400, 12.5 if s == 9 else 11.5)
    k = 13 if nome in nodi else 10; due = "/" in nome and nome != "Porta Furba/Quadraro"
    t = {"d": (x+k, y+4.5, "d"), "s": (x-k, y+4.5, "s"), "u": (x, y-(24 if due else 11), "c"), "g": (x, y+21, "c"), "gr": (x+8, y+21, "d"), "dg": (x+14, y+22, "d"), "T": (x+24, y-3, "d"), "SG": (x+12, y-11, "d"),
         "TB": (x+12, y+22, "d"), "TU": (x+2, y+24, "c"), "MZ": (x-10, y-1, "s"), "CI": (x-16, y+5, "s"), "g2": (x-2, y+21, "c")}[dove]
    if dove == "T": peso, corpo = 700, 15
    if dove in ("TU", "CI"): peso, corpo = 600, 12.5
    return t + (peso, corpo)
righe = []
usate = {}
for n, colore, s, punti, st in g["LINEE"]:
    linea, ids = LIN.get(n, (re.match(r"FL\d", n).group(0) if n.startswith("FL") else n, None))
    tracce.append("|".join([linea, colore[1:], str(s), ";".join(f"{a},{b}" for a, b in punti)]))
    st2 = list(st)
    if ids is not None and n in ("A", "B", "C"):
        # le stazioni disegnate una volta sola stanno sulla prima linea che le nomina
        salto = {"B": {11: ("Termini", 620, 560)}, "C": {0: ("Colosseo", 500, 680), 2: ("San Giovanni", 620, 680)}}.get(n, {})
        pieni, k = [], 0
        for i in range(len(ids)):
            if i in salto: pieni.append((*salto[i], ""))
            else: pieni.append(st2[k]); k += 1
        assert k == len(st2), (n, k, len(st2))
        st2 = pieni
    if n == "MM": ids2 = ids; assert len(ids) == len(st2), (len(ids), len(st2))
    if n == "RN": ids = ids[1:]; assert len(ids) == len(st2)
    if n == "B1": assert len(ids) == len(st2)
    for i, (nome, x, y, dove) in enumerate(st2):
        idf = ids[i] if ids is not None else treno(nome)
        if ids is not None and nome: righe.append((n, nome, idf, nomi.get(idf)))
        usate.setdefault((round(x), round(y)), []).append((linea, idf))
        if not dove: continue
        e = etichetta(nome, x, y, dove, s)
        testo = nome if nome == "Porta Furba/Quadraro" else nome.replace("/", "\\n")
        staz.append([testo, x, y, colore[1:], s, e, linea, idf])
EXT = {(500, 680): ["C:MEC:" + mec[0]], (620, 680): [], (620, 560): [], }
for a in righe: print(*a, sep=" | ")
altre = {"Termini": [("T", treno("Termini"))], "Valle Aurelia": [("T", treno("Valle Aurelia"))], "Tiburtina": [("T", treno("Tiburtina"))], "Piramide": [("T", treno("Ostiense"))], "Ponte Lungo": [], }
out = []
for t in staz:
    nome, x, y, colore, s, e, linea, idf = t
    ids = [idf] + [i for l, i in usate[(round(x), round(y))] if i != idf and not i.startswith("T:")]
    ids += [i for _, i in altre.get(nome, [])]
    out.append("|".join([nome, f"{x},{y}", colore, str(s), f"{e[0]:g},{e[1]:g},{e[2]},{e[3]},{e[4]:g}", ",".join(dict.fromkeys(ids))]))
for nome, x, y, a in g["EXTRA"]:
    cx, cy = {"Roma Ostiense": (440, 786), "Roma S. Pietro": (277, 510), "Trastevere": (343, 786)}[nome]
    ids = [treno(nome.replace("Roma ", ""))]
    out.append("|".join([nome, f"{cx},{cy}", "-", "4", f"{x},{y},{ {'middle':'c','end':'s','start':'d'}[a]},600,12.5", ",".join(ids)]))
def k(s): return '"' + s.replace("$", "\\$").replace('"', '\\"') + '"'
def lista(nome, commento, righe): return f"/** {commento} */\ninternal val {nome}: String =\n    " + " +\n    ".join(k(x + ("" if i == len(righe) - 1 else "\\n#")) .replace("\\\\n#", "\\n#") for i, x in enumerate(righe)) + "\n"
def righe_kt(nome, commento, righe):
    corpo = ",\n    ".join(k(x) for x in righe)
    return f"/** {commento} */\ninternal val {nome}: List<String> = listOf(\n    {corpo},\n)\n"
tram = [t + "|" + ";".join(f"{a},{b}" for a, b in p) for t, p in g["TRATTI_TRAM"]]
nt = []
for nome, x, y, d in g["NODI_TRAM"]:
    p = {"s": (x-9, y+4, "s"), "d": (x+9, y+4, "d"), "g": (x, y+19, "c"), "u": (x, y-9, "c"), "s4": (x-8, y-6, "s")}[d]
    nt.append("|".join([nome.replace("/", "\\n"), f"{x},{y}", f"{p[0]},{p[1]},{p[2]}"]))
sc = [f"{a[0]},{a[1]};{b[0]},{b[1]}" for a, b in g["SCAMBI"]]
badge = re.search(r"for t, x, y, colore in (\[.*?\]):\n", src, re.S).group(1)
badge = eval(badge, g)
targhe = ["|".join([t, f"{x},{y}", c[1:]]) for t, x, y, c in badge]
frecce = ["|".join([t, f"{x},{y}"]) for t, x, y, _ in g["FRECCE"]]
kt = "package it.palinaroma.dati\n\n/*\n * La mappa della rete su ferro disegnata per Palina: linee, stazioni, scambi e scritte, in un foglio di\n * 1260 per 1180. La disposizione e' nostra; i codici delle fermate vengono dagli orari. Vedi MappaRete.kt.\n */\n\n"
kt += righe_kt("TRACCE_MAPPA", "Linee dell'app, colore, spessore, punti.", tracce) + "\n"
kt += righe_kt("STAZIONI_MAPPA", "Nome, dove sta, colore (\\\"-\\\": solo la scritta), spessore della linea, scritta (x, y, lato, peso, corpo), fermate.".replace('\\"','"'), out) + "\n"
kt += righe_kt("SCAMBI_MAPPA", "Gli scambi: da un punto all'altro.", sc) + "\n"
kt += righe_kt("TARGHE_MAPPA", "Le targhe con il nome delle linee.", targhe) + "\n"
kt += righe_kt("FRECCE_MAPPA", "Dove continuano le linee che escono dal foglio.", frecce) + "\n"
kt += righe_kt("TEVERE_MAPPA", "Il Tevere.", [";".join(f"{a},{b}" for a, b in g["TEVERE"])])
open("/home/claude/palina/motore/src/commonMain/kotlin/it/palinaroma/dati/MappaReteDati.kt", "w").write(kt)
print(len(out), "stazioni,", len(kt), "byte")
