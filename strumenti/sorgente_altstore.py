#!/usr/bin/env python3
"""
La sorgente di AltStore per Palina (altstore.json, nella release "ultima"):
AltStore la legge per mostrare e aggiornare l'app; l'app la legge per dire
"E' uscita Palina 0.30" (motore, Versione.kt).

Uso: sorgente_altstore.py <ipa> <versione> <build> <repository> <uscita.json>
"""
import datetime
import json
import os
import re
import sys


def main() -> None:
    ipa, versione, build, repo, uscita = sys.argv[1:6]
    radice = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

    def leggi(percorso: str, riserva: str = "") -> str:
        try:
            with open(os.path.join(radice, percorso), encoding="utf-8") as f:
                return f.read().strip()
        except OSError:
            return riserva

    ultima = f"https://github.com/{repo}/releases/download/ultima/"
    sito = f"https://{repo.split('/')[0]}.github.io/{repo.split('/')[1]}/"
    # AltStore confronta i permessi dichiarati qui con quelli dell'IPA e, se ne manca uno, non installa:
    # si leggono da ios/project.yml, cosi' non restano mai indietro
    permessi = dict(re.findall(r'^\s+(NS\w+UsageDescription): "(.*)"\s*$', leggi("ios/project.yml"), re.M))
    assert "NSLocationWhenInUseUsageDescription" in permessi, "permessi non trovati in ios/project.yml"
    sorgente = {
        "name": "Palina Roma",
        "identifier": "it.palinaroma.sorgente",
        "sourceURL": ultima + "altstore.json",
        "subtitle": leggi("store/ios/it/subtitle.txt", "I mezzi di Roma in tempo reale"),
        "website": f"https://github.com/{repo}",
        "iconURL": sito + "icone/icona-512.png",
        "tintColor": "#862633",
        "apps": [
            {
                "name": "Palina",
                "bundleIdentifier": "it.palinaroma",
                "developerName": "Palina Roma",
                "subtitle": leggi("store/ios/it/subtitle.txt", "I mezzi di Roma in tempo reale"),
                "localizedDescription": leggi("store/ios/it/description.txt", "Tempi d'attesa di bus, tram e metro di Roma."),
                "iconURL": sito + "icone/icona-512.png",
                "tintColor": "#862633",
                "category": "utilities",
                "screenshots": [],
                "versions": [
                    {
                        "version": versione,
                        "buildVersion": build,
                        "date": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
                        "localizedDescription": leggi("store/ios/it/release_notes.txt", f"Palina {versione}"),
                        "downloadURL": ultima + "PalinaRoma-iOS.ipa",
                        "size": os.path.getsize(ipa),
                        "minOSVersion": "17.0",
                    }
                ],
                "appPermissions": {
                    "entitlements": ["com.apple.security.application-groups"],
                    "privacy": permessi,
                },
            }
        ],
        "news": [],
    }
    with open(uscita, "w", encoding="utf-8") as f:
        json.dump(sorgente, f, ensure_ascii=False, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main()
