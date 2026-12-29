#!/usr/bin/env python3
"""Prototipo della mappa della rete su ferro: disposizione nostra, a 45 gradi. Scrive mappa.svg e mappa.png."""
import math
import subprocess
import sys

L, H = 1260, 1180
SCURA = len(sys.argv) > 1 and sys.argv[1] == "scura"
FONDO = "#15131A" if SCURA else "#FFFFFF"
TESTO = "#F1EEF5" if SCURA else "#1D1B20"
TENUE = "#A8A3B0" if SCURA else "#6B6670"
ACQUA = "#22384A" if SCURA else "#D6E8F5"
A, B, C = "#E27439", "#0570B5", "#008456"
MM, RN = "#00A6D6", "#7A5CA8"
# i colori ufficiali delle ferrovie laziali, come sono scritti sulle linee di OpenStreetMap (29/12/2026)
FL = {"FL1": "#007663", "FL2": "#004174", "FL3": "#88ACA0", "FL4": "#965B0E", "FL5": "#DCCC00", "FL6": "#D880B4", "FL7": "#9ACC66", "FL8": "#6CBF68"}

# (nome, x, y, dove sta il nome: d destra, s sinistra, u sopra, g sotto; r/l in diagonale)
TRAM = "#7C8794" if not SCURA else "#8E99A6"
LINEE = [
    ("A", A, 9, [(130, 420), (480, 420), (620, 560), (620, 802), (836, 1018)], [
        ("Battistini", 130, 420, "g"), ("Cornelia", 180, 420, "u"), ("Baldo degli/Ubaldi", 230, 420, "g"), ("Valle Aurelia", 280, 420, "gr"), ("Cipro", 330, 420, "u"),
        ("Ottaviano", 382, 420, "u"), ("Lepanto", 432, 420, "g"), ("Flaminio", 480, 420, "d"), ("Spagna", 515, 455, "s"), ("Barberini", 550, 490, "s"), ("Repubblica", 585, 525, "s"),
        ("Termini", 620, 560, "T"), ("Vittorio Emanuele", 620, 604, "d"), ("Manzoni", 620, 640, "MZ"), ("San Giovanni", 620, 680, "SG"), ("Re di Roma", 620, 720, "d"), ("Ponte Lungo", 620, 757, "d"),
    ] + [(n, 638 + i * 22, 820 + i * 22, "d") for i, n in enumerate(["Furio Camillo", "Colli Albani", "Arco di Travertino", "Porta Furba/Quadraro", "Numidio Quadrato", "Lucio Sestio", "Giulio Agricola", "Subaugusta", "Cinecittà", "Anagnina"])]),
    ("B", B, 9, [(500, 1045), (500, 680), (620, 560), (730, 450), (840, 450), (1005, 285)], [
        ("Laurentina", 500, 1045, "d"), ("EUR Fermi", 500, 1010, "d"), ("EUR Palasport", 500, 975, "d"), ("EUR Magliana", 500, 940, "d"), ("Marconi", 500, 905, "d"), ("Basilica San Paolo", 500, 870, "d"),
        ("Garbatella", 500, 825, "d"), ("Piramide", 500, 780, "dg"), ("Circo Massimo", 500, 725, "s"), ("Colosseo", 500, 680, "s"), ("Cavour", 560, 620, "s"), ("Castro Pretorio", 650, 530, "d"), ("Policlinico", 690, 490, "s"),
        ("Bologna", 730, 450, "s"), ("Tiburtina", 800, 450, "TB"), ("Quintiliani", 845, 445, "d"), ("Monti Tiburtini", 877, 413, "d"), ("Pietralata", 909, 381, "d"), ("S.M. del Soccorso", 941, 349, "d"), ("Ponte Mammolo", 973, 317, "d"), ("Rebibbia", 1005, 285, "d"),
    ]),
    ("B1", B, 9, [(730, 450), (730, 285)], [("S. Agnese/Annibaliano", 730, 405, "s"), ("Libia", 730, 365, "s"), ("Conca d'Oro", 730, 325, "s"), ("Jonio", 730, 285, "s")]),
    ("C", C, 9, [(500, 680), (1070, 680), (1110, 720), (1110, 1110)], [
        ("Porta/Metronia", 560, 680, "g"), ("Lodi", 690, 680, "g"), ("Pigneto", 765, 680, "g2"), ("Malatesta", 803, 680, "u"), ("Teano", 895, 680, "g"), ("Gardenie", 940, 680, "u"), ("Mirti", 985, 680, "g"), ("Parco di/Centocelle", 1040, 680, "u"),
    ] + [(n, 1110, 730 + i * 29.2, "d") for i, n in enumerate(["Alessandrino", "Torre Spaccata", "Torre Maura", "Giardinetti", "Torrenova", "Torre Angela", "Torre Gaia", "Grotte Celoni", "Fontana Candida", "Borghesiana", "Bolognetta", "Finocchio", "Graniti", "Pantano"])]),
    ("MM", MM, 6, [(470, 780), (470, 940), (370, 1040), (70, 1040)], [
        ("", 470, 780, ""), ("", 470, 870, ""), ("", 470, 940, ""), ("Tor di Valle", 436, 974, "s"), ("Vitinia", 403, 1007, "s"), ("Casal/Bernocchi", 356, 1040, "g"), ("Acilia", 320, 1040, "u"), ("Acilia/Sud", 284, 1040, "g"), ("Ostia/Antica", 248, 1040, "u"),
        ("Lido/Nord", 212, 1040, "g"), ("Lido/Centro", 176, 1040, "u"), ("Stella/Polare", 140, 1040, "g"), ("Castel/Fusano", 104, 1040, "u"), ("Cristoforo/Colombo", 68, 1040, "g"),
    ]),
    ("RN", RN, 6, [(480, 420), (480, 70)], [(n, 480, 390 - i * 23.8, "d") for i, n in enumerate(["Euclide", "Acqua Acetosa", "Campi Sportivi", "Monte Antenne", "Tor di Quinto", "Due Ponti", "Grottarossa", "Saxa Rubra", "Centro RAI", "Labaro", "La Celsa", "Prima Porta", "La Giustiniana", "Montebello"])]),
    ("FL1", FL["FL1"], 4, [(55, 906), (214, 906), (340, 780), (700, 780), (762, 718), (762, 488), (800, 450), (800, 110)], [
        ("Fiumicino/Aeroporto", 55, 906, "g"), ("Parco/Leonardo", 108, 906, "u"), ("Fiera di/Roma", 158, 906, "g"), ("Ponte/Galeria", 206, 906, "u"), ("Muratella", 244, 876, "d"), ("Magliana", 272, 848, "d"), ("Villa Bonelli", 300, 820, "d"),
        ("Roma Tuscolana", 705, 780, "TU"), ("Nomentana", 800, 395, "d"), ("Nuovo Salario", 800, 355, "d"), ("Fidene", 800, 315, "d"), ("Settebagni", 800, 275, "d"), ("Monterotondo", 800, 235, "d"), ("Piana Bella", 800, 195, "d"), ("Fara Sabina", 800, 155, "d"),
    ]),
    ("FL3", FL["FL3"], 4, [(280, 70), (280, 720), (346, 786), (702, 786), (768, 720), (768, 490), (802, 456)], [
        ("Quattro Venti", 280, 600, "s"),
    ] + [(n, 280, 384 - i * 27.5, "s") for i, n in enumerate(["Appiano", "Balduina", "Gemelli", "Monte Mario", "S. Filippo Neri", "Ottavia", "Ipogeo degli Ottavi", "La Giustiniana", "La Storta", "Olgiata", "Cesano"])]),
    ("FL3v", FL["FL3"], 4, [(280, 420), (340, 360), (340, 300)], [("Vigna Clara", 340, 300, "u")]),
    ("FL5", FL["FL5"], 4, [(60, 510), (264, 510), (274, 520), (274, 722), (343, 792), (698, 792), (740, 750), (740, 600), (717, 577), (620, 577)], [("Aurelia", 215, 510, "g"), ("Maccarese", 150, 510, "u"), ("Ladispoli", 90, 510, "g")]),
    ("FL2", FL["FL2"], 4, [(800, 450), (888, 538), (1222, 538)], [
        ("Prenestina", 850, 500, "d"), ("Serenissima", 905, 538, "g"), ("Palmiro/Togliatti", 940, 538, "u"), ("Tor/Sapienza", 975, 538, "g"), ("La Rustica/Città", 1010, 538, "u"), ("La Rustica/UIR", 1045, 538, "g"), ("Salone", 1081, 538, "u"), ("Ponte/di Nona", 1117, 538, "g"),
        ("Lunghezza", 1156, 538, "u"), ("Guidonia", 1198, 538, "g")]),
    ("FL4", FL["FL4"], 4, [(620, 565), (800, 565), (850, 615), (850, 690), (1016, 856), (1016, 1090)], [("Capannelle", 960, 800, "s"), ("Ciampino", 1016, 890, "CI")]),
    ("FL4a", FL["FL4"], 4, [(1016, 890), (1050, 924), (1050, 1090)], []),
    ("FL4b", FL["FL4"], 4, [(1016, 924), (1033, 941), (1033, 1090)], []),
    ("FL6", FL["FL6"], 4, [(620, 571), (798, 571), (844, 617), (844, 692), (1010, 858), (1010, 1020), (990, 1040), (990, 1090)], []),
    ("FL7", FL["FL7"], 4, [(620, 583), (792, 583), (832, 623), (832, 780), (922, 870), (922, 1090)], [("Torricola", 922, 912, "d"), ("Pomezia", 922, 956, "d"), ("Campoleone", 922, 1000, "d")]),
    ("FL8", FL["FL8"], 4, [(620, 589), (789, 589), (826, 626), (826, 782), (916, 872), (916, 1012), (892, 1036), (892, 1090)], []),
]
# i tram: tratti tra due nodi, si disegnano solo quelli dove adesso ne passa uno
TRATTI_TRAM = [
    ("2", [(480, 420), (440, 380), (440, 354), (440, 262)]), ("2 3", [(440, 354), (588, 354), (622, 388), (622, 422), (690, 490)]), ("2 3", [(690, 490), (700, 500), (700, 640)]),
    ("3 8", [(700, 640), (620, 640)]), ("3 8", [(620, 640), (596, 664), (526, 664), (500, 680)]), ("3 8", [(491, 680), (491, 790), (481, 800), (360, 800), (343, 786)]), ("8", [(343, 786), (329, 800), (170, 800)]),
]
NODI_TRAM = [("Mancini", 440, 262, "s"), ("Belle Arti", 440, 354, "s4"), ("Valle Giulia", 588, 354, "d"), ("Buenos Aires", 634, 434, "s"), ("P.ta Maggiore", 700, 640, "u"), ("Porta/Portese", 412, 800, "g"), ("Casaletto", 170, 800, "g")]
SCAMBI = [((620, 560), (620, 589)), ((620, 680), (620, 680)), ((500, 680), (500, 680)), ((440, 786), (500, 786)), ((470, 870), (500, 870)), ((470, 940), (500, 940)), ((480, 420), (480, 420)), ((280, 420), (280, 420)), ((800, 450), (800, 450)),
          ((730, 450), (730, 450)), ((277, 510), (277, 510)), ((343, 786), (343, 786)), ((705, 786), (705, 786)), ((1013, 890), (1013, 890))]
EXTRA = [("Roma Ostiense", 440, 768, "middle"), ("Roma S. Pietro", 292, 515, "start"), ("Trastevere", 348, 768, "end")]
FRECCE = [("Viterbo", 280, 58, "FL3"), ("Orte", 800, 98, "FL1"), ("Civitavecchia", 62, 545, "FL5"), ("Cassino", 985, 1106, "FL6"), ("Latina", 930, 1106, "FL7"), ("Nettuno", 880, 1106, "FL8"), ("Castelli", 1046, 1106, "FL4"), ("Tivoli", 1236, 524, "FL2")]
TEVERE = [(400, 60), (400, 290), (358, 332), (358, 470), (450, 562), (450, 620), (395, 675), (395, 860), (330, 925), (330, 960), (300, 980), (150, 980), (90, 980), (20, 980)]

f = []


def testo(x, y, t, ancora="start", peso=400, corpo=12.5, colore=None):
    righe = t.split("/") if "/" in t and t != "Porta Furba/Quadraro" else [t]
    for i, r in enumerate(righe):
        f.append(f'<text x="{x:.1f}" y="{y + i * (corpo + 0.5):.1f}" text-anchor="{ancora}" font-size="{corpo}" font-weight="{peso}" fill="{colore or TESTO}" stroke="{FONDO}" stroke-width="3" paint-order="stroke" stroke-linejoin="round">{r}</text>')


def curva(p, r=16):
    d = f"M{p[0][0]} {p[0][1]}"
    for i in range(1, len(p) - 1):
        a, b, c = p[i - 1], p[i], p[i + 1]
        la, lc = math.dist(a, b), math.dist(b, c)
        k = min(r, la / 2, lc / 2)
        d += f" L{b[0] + (a[0] - b[0]) * k / la:.1f} {b[1] + (a[1] - b[1]) * k / la:.1f} Q{b[0]} {b[1]} {b[0] + (c[0] - b[0]) * k / lc:.1f} {b[1] + (c[1] - b[1]) * k / lc:.1f}"
    return d + f" L{p[-1][0]} {p[-1][1]}"


f.append(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {L} {H}" width="{L}" height="{H}" font-family="DejaVu Sans, Arial"><rect width="{L}" height="{H}" fill="{FONDO}"/>')
f.append(f'<path d="{curva(TEVERE, 40)}" fill="none" stroke="{ACQUA}" stroke-width="16" stroke-linecap="round"/>')
f.append(f'<text x="412" y="200" font-size="12" font-style="italic" fill="{TENUE}" text-anchor="end">Tevere</text>')
for nomi, punti in TRATTI_TRAM:
    f.append(f'<path d="{curva(punti, 12)}" fill="none" stroke="{TRAM}" stroke-width="3" stroke-dasharray="1 0" stroke-linecap="round"/>')
for n, colore, s, punti, _ in sorted(LINEE, key=lambda x: x[2]):
    f.append(f'<path d="{curva(punti)}" fill="none" stroke="{colore}" stroke-width="{s}" stroke-linecap="round"/>')
for n, colore, s, _, st in LINEE:
    for nome, x, y, dove in st:
        r = 4.6 if s == 9 else 3.6 if s == 6 else 3.1
        f.append(f'<circle cx="{x}" cy="{y}" r="{r}" fill="{FONDO}" stroke="{colore}" stroke-width="{1.8 if s == 9 else 1.6}"/>')
for a, b in SCAMBI:
    f.append(f'<line x1="{a[0]}" y1="{a[1]}" x2="{b[0]}" y2="{b[1] + 0.01}" stroke="{TESTO}" stroke-width="17" stroke-linecap="round"/><line x1="{a[0]}" y1="{a[1]}" x2="{b[0]}" y2="{b[1] + 0.01}" stroke="{FONDO}" stroke-width="12" stroke-linecap="round"/>')
for nome, x, y, dove in NODI_TRAM:
    f.append(f'<rect x="{x - 3.4}" y="{y - 3.4}" width="6.8" height="6.8" rx="1.5" fill="{FONDO}" stroke="{TRAM}" stroke-width="1.6"/>')
    p = {"s": (x - 9, y + 4, "end"), "d": (x + 9, y + 4, "start"), "g": (x, y + 19, "middle"), "u": (x, y - 9, "middle"), "u2": (x + 6, y - 9, "start"), "s4": (x - 8, y - 6, "end")}[dove]
    testo(p[0], p[1], nome, p[2], 400, 10.5, TENUE)
nodi = {"Termini", "San Giovanni", "Colosseo", "Piramide", "Flaminio", "Valle Aurelia", "Tiburtina", "Bologna"}
for n, colore, s, _, st in LINEE:
    for nome, x, y, dove in st:
        if not nome:
            continue
        w, c = (700, 13.5) if nome in nodi else (600, 12.5) if s == 9 and (nome in ("Battistini", "Anagnina", "Laurentina", "Rebibbia", "Jonio", "Pantano")) else (400, 12.5 if s == 9 else 11.5)
        k = 13 if nome in nodi else 10
        due = "/" in nome and nome != "Porta Furba/Quadraro"
        if dove == "d": testo(x + k, y + 4.5, nome, "start", w, c)
        elif dove == "s": testo(x - k, y + 4.5, nome, "end", w, c)
        elif dove == "s2": testo(x - 6, y + 24, nome, "end", w, c)
        elif dove == "u": testo(x, y - (24 if due else 11), nome, "middle", w, c)
        elif dove == "g": testo(x, y + 21, nome, "middle", w, c)
        elif dove == "ur": testo(x + 8, y - 12, nome, "start", w, c)
        elif dove == "gr": testo(x + 8, y + 21, nome, "start", w, c)
        elif dove == "ug": testo(x, y - 11, nome, "middle", w, c)
        elif dove == "dg": testo(x + 14, y + 22, nome, "start", w, c)
        elif dove == "T": testo(x + 24, y - 3, nome, "start", 700, 15)
        elif dove == "SG": testo(x + 12, y - 11, nome, "start", w, c)
        elif dove == "TU": testo(x + 2, y + 24, nome, "middle", 600, 12.5)
        elif dove == "MZ": testo(x - 10, y - 1, nome, "end", w, c)
        elif dove == "CI": testo(x - 16, y + 5, nome, "end", 600, 12.5)
        elif dove == "s3": testo(x - 14, y + 4.5, nome, "end", w, c)
        elif dove == "g2": testo(x - 2, y + 21, nome, "middle", w, c)
        elif dove == "TB": testo(x + 12, y + 22, nome, "start", w, c)
    
for t, x, y, a in EXTRA:
    testo(x, y, t, a, 600, 12.5)
for t, x, y, l in FRECCE:
    testo(x, y, "→ " + t, "middle", 400, 11, TENUE)
for t, x, y, colore in [("A", 104, 420, A), ("A", 856, 1040, A), ("B", 500, 1074, B), ("B", 1030, 260, B), ("B1", 730, 256, B), ("C", 1110, 1140, C), ("C", 474, 656, C), ("FL1", 25, 872, FL["FL1"]), ("FL2", 1235, 502, FL["FL2"]), ("FL3", 280, 34, FL["FL3"]), ("FL5", 34, 482, FL["FL5"]), ("FL4", 1050, 1126, FL["FL4"]), ("FL6", 990, 1126, FL["FL6"]), ("FL7", 934, 1126, FL["FL7"]), ("FL8", 878, 1126, FL["FL8"]), ("Metromare", 56, 1092, MM), ("Roma Nord", 480, 46, RN), ("Tram", 440, 236, TRAM)]:
    w = 12 + 8.2 * len(t)
    f.append(f'<rect x="{x - w / 2:.1f}" y="{y - 10}" width="{w:.1f}" height="20" rx="5" fill="{colore}"/><text x="{x}" y="{y + 4.5}" text-anchor="middle" font-size="12.5" font-weight="700" fill="#fff">{t}</text>')
f.append("</svg>")
nome = "scura" if SCURA else "mappa"
open(f"/tmp/mappa/{nome}.svg", "w").write("\n".join(f))
subprocess.run(["rsvg-convert", "-w", "1800", "-o", f"/tmp/mappa/{nome}.png", f"/tmp/mappa/{nome}.svg"], check=True)
