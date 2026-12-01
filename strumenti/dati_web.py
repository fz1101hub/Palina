#!/usr/bin/env python3
"""
Prepara l'orario per Palina sul web (la PWA).

    python3 strumenti/dati_web.py CARTELLA_DATI

In CARTELLA_DATI ci sono orario.db.deflate, reti.db.deflate (quelli che
scarica l'iPhone, DEFLATE senza intestazione) e orari-iphone.json. Scrive
versione.json, letto dalla pagina a ogni avvio:
  {"versione": "...", "file": {"orario.db": {"compresso": n, "db": n}, ...}}
La pagina scarica i file solo quando la versione cambia.
"""
import json
import os
import sys
import zlib


def main() -> int:
    cartella = sys.argv[1]
    elenco = json.load(open(os.path.join(cartella, "orari-iphone.json"), encoding="utf-8"))
    file = {}
    for nome in ("orario.db", "reti.db"):
        percorso = os.path.join(cartella, nome + ".deflate")
        if not os.path.exists(percorso):
            continue
        compresso = open(percorso, "rb").read()
        db = zlib.decompress(compresso, -15)
        assert db[:16] == b"SQLite format 3\x00", nome
        file[nome] = {"compresso": len(compresso), "db": len(db)}
    assert "orario.db" in file, "manca orario.db.deflate"
    versione = f"{elenco.get('orario', 0)}-{elenco.get('reti', 0)}"
    with open(os.path.join(cartella, "versione.json"), "w", encoding="utf-8") as f:
        json.dump({"versione": versione, "file": file}, f)
    os.remove(os.path.join(cartella, "orari-iphone.json"))
    print("orario per il web:", versione, json.dumps(file))
    return 0


if __name__ == "__main__":
    sys.exit(main())
