#!/usr/bin/env python3
"""
Sonda dei dati (lanciata dal workflow "Sonda dei dati"): cosa offrono le fonti.
- la mappa ufficiale di metro e ferrovie sulla pagina "Mappe" di ATAC: dov'e', quando e' stata
  aggiornata, se si puo' aprire dalle app, e cosa dicono le note legali.
"""
import re
import subprocess
import urllib.request

AGENTE = {"User-Agent": "PalinaRoma-CI (+https://github.com/fz1101hub/Palina)"}
BASE = "https://www.atac.roma.it"


def apri(u, testa=False):
    return urllib.request.urlopen(urllib.request.Request(u, headers=AGENTE, method="HEAD" if testa else "GET"), timeout=50)


h = apri(BASE + "/utility/mappe").read().decode("utf-8", "replace")
print("PAGINA", len(h))
for u, t in re.findall(r'<a[^>]+href="([^"]+)"[^>]*>(.*?)</a>', h, re.S):
    t = re.sub(r"<[^>]+>|\s+", " ", t).strip()
    if ".pdf" in u.lower() or re.search(r"legal|copyright|privacy|condizion", u + t, re.I):
        print("  LINK", u, "|", t[:80])
print("COPYRIGHT", re.findall(r"[^<>]{0,80}(?:©|copyright|riservat)[^<>]{0,120}", h, re.I)[:6])
pdf = [u for u, t in re.findall(r'<a[^>]+href="([^"]+\.pdf[^"]*)"[^>]*>(.*?)</a>', h, re.S) if re.search(r"metro", u + t, re.I)]
for u in dict.fromkeys(pdf):
    u = u if u.startswith("http") else BASE + u
    try:
        r = apri(u)
        d = r.read()
        print("PDF", u, r.url, len(d), dict(r.headers.items()))
        open("/tmp/m.pdf", "wb").write(d)
        print(subprocess.run(["pdfinfo", "/tmp/m.pdf"], capture_output=True, text=True).stdout)
        t = subprocess.run(["pdftotext", "/tmp/m.pdf", "-"], capture_output=True, text=True).stdout
        print("  TESTO", len(t), "Metronia" in t, "Fori Imperiali" in t, re.findall(r".{0,60}(?:©|opyright|riservat|ggiornam|edizione).{0,80}", t)[:8])
    except Exception as e:  # noqa: BLE001
        print("PDF", u, e)
for u in ("/note-legali", "/utility/note-legali", "/footer/note-legali", "/copyright"):
    try:
        t = re.sub(r"<[^>]+>|\s+", " ", apri(BASE + u).read().decode("utf-8", "replace"))
        i = t.lower().find("riprodu")
        print("NOTE", u, len(t), t[max(0, i - 400): i + 700] if i >= 0 else "")
    except Exception as e:  # noqa: BLE001
        print("NOTE", u, e)
