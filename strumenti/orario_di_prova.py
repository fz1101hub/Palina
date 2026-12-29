#!/usr/bin/env python3
"""Le partenze programmate per le prove, finche' l'app pubblicata non le ha.

    python3 strumenti/orario_di_prova.py CARTELLA_DATI

Le prove su emulatore e simulatore usano l'orario dell'ultima app pubblicata. Se quello
e' stato fatto prima delle tabelle delle partenze (schemi, partenze, servizi: la 0.35)
si prendono dai file della sonda (release "ios-prova"), gli stessi che fara' la release.
Dopo la pubblicazione della 0.35 questo passo non cambia piu' niente.
"""
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import zlib

INDIRIZZO = "https://github.com/fz1101hub/Palina/releases/download/ios-prova/prova-"
TABELLE = ("schemi", "partenze", "servizi")


def ha_partenze(db):
    c = sqlite3.connect(db)
    try:
        return c.execute("SELECT COUNT(*) FROM sqlite_master WHERE name = 'partenze'").fetchone()[0] == 1
    finally:
        c.close()


def scarica(nome, dove):
    file = os.path.join(dove, nome + ".deflate")
    subprocess.run(["curl", "-sSfL", "--retry", "6", "--retry-all-errors", "-o", file, INDIRIZZO + nome + ".deflate"], check=True)
    compresso = open(file, "rb").read()
    db = os.path.join(dove, nome)
    open(db, "wb").write(zlib.decompress(compresso, -15))
    return db


def unisci(prova, db):
    """Le tabelle nuove nel database di prima: il resto (Cotral, treni) nella sonda non c'e'."""
    c = sqlite3.connect(db)
    c.execute("ATTACH ? AS prova", (prova,))
    sql = "SELECT sql FROM prova.sqlite_master WHERE tbl_name IN (?, ?, ?) AND sql IS NOT NULL ORDER BY type DESC"
    for (testo,) in c.execute(sql, TABELLE).fetchall():
        c.execute(testo)
    for t in TABELLE:
        c.execute(f"INSERT INTO main.{t} SELECT * FROM prova.{t}")
        print("reti:", t, c.execute(f"SELECT COUNT(*) FROM main.{t}").fetchone()[0])
    c.commit()
    c.close()


def main():
    cartella = sys.argv[1]
    roma, reti = os.path.join(cartella, "orario.db"), os.path.join(cartella, "reti.db")
    with tempfile.TemporaryDirectory() as dove:
        if not ha_partenze(roma):
            shutil.copy(scarica("orario.db", dove), roma)
            print("orario di Roma: partenze dalla sonda")
        if not ha_partenze(reti):
            unisci(scarica("reti.db", dove), reti)


if __name__ == "__main__":
    main()
