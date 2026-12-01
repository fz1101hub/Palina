#!/usr/bin/env python3
"""Riporta nel progetto le correzioni dei madrelingua.

Il foglio "Palina-traduzioni-da-rivedere.xlsx" ha un foglio per lingua (EN, FR,
ES, DE, PT): dove la colonna «Correzione» e' compilata, la correzione prende il
posto della traduzione in motore/traduzioni.tsv (colonna «Chiave») o nel file
dei testi degli store (store/...). Le correzioni che perdono un segnaposto
{0}, {1}... si scartano e si elencano.

    python3 strumenti/revisione_traduzioni.py FOGLIO.xlsx
    python3 strumenti/traduzioni.py genera
"""
import re
import sys

from openpyxl import load_workbook

TSV = "motore/traduzioni.tsv"
SEGNAPOSTO = re.compile(r"\{\d+\}")


def main(percorso):
    righe = [r.rstrip("\n").split("\t") for r in open(TSV, encoding="utf-8")]
    testa = righe[0]
    indice = {r[0]: r for r in righe[1:] if r and r[0]}
    cambiate, scartate = 0, []
    wb = load_workbook(percorso, read_only=True)
    for codice in ("en", "fr", "es", "de", "pt"):
        if codice.upper() not in wb.sheetnames:
            continue
        colonna = testa.index(codice)
        for riga in wb[codice.upper()].iter_rows(min_row=2, values_only=True):
            if len(riga) < 7 or not riga[4] or not str(riga[4]).strip():
                continue
            originale, correzione, chiave = str(riga[1] or ""), str(riga[4]).strip(), str(riga[6] or "")
            if sorted(SEGNAPOSTO.findall(originale)) != sorted(SEGNAPOSTO.findall(correzione)):
                scartate.append(f"{codice}: «{originale}» -> «{correzione}» (segnaposto diversi)")
                continue
            if chiave.startswith("store/"):
                with open(chiave, "w", encoding="utf-8") as f:
                    f.write(correzione + "\n")
                cambiate += 1
            elif chiave in indice:
                r = indice[chiave]
                while len(r) <= colonna:
                    r.append("")
                if r[colonna] != correzione:
                    r[colonna] = correzione
                    cambiate += 1
            else:
                scartate.append(f"{codice}: chiave non trovata «{chiave}»")
    with open(TSV, "w", encoding="utf-8") as f:
        f.write("\n".join("\t".join(r) for r in righe if r != [""]) + "\n")
    print(f"correzioni riportate: {cambiate}")
    for s in scartate:
        print("scartata:", s)


if __name__ == "__main__":
    main(sys.argv[1])
