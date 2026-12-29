import Foundation
import UIKit
import WidgetKit
import Motore

/**
 * I tragitti salvati ("Lavoro → Casa"), salvati sull'iPhone come sull'app
 * Android (stesso JSON, dal motore), con le prossime partenze per "esci tra".
 */
@MainActor
final class Salvati: ObservableObject {
    @Published private(set) var elenco: [TragittoSalvato] = []
    @Published private(set) var partenze: [String: PartenzeTragitto] = [:]
    private let memoria = UserDefaults.standard

    init() {
        elenco = CodificaTragittiSalvati.shared.leggi(json: json)
        // dati arrivati da un altro dispositivo, da un file o da una copia
        NotificationCenter.default.addObserver(forName: .datiUtenteCambiati, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.elenco = CodificaTragittiSalvati.shared.leggi(json: self.json)
                Scorciatoie.aggiorna(salvati: self.elenco)
                DatiWidgetIphone.condiviso.chiedi(forza: true)
            }
        }
    }

    var json: String { memoria.string(forKey: "tragitti_salvati") ?? "" }

    func salvato(da: Luogo?, a: Luogo?) -> TragittoSalvato? {
        TragittiSalvatiKt.tragittoGiaSalvato(elenco: elenco, partenza: da, arrivo: a)
    }

    func salva(da: Luogo, a: Luogo, nome: String) {
        // l'id viene da partenza e arrivo: lo stesso tragitto salvato su due telefoni e' uno solo
        let id = VistaUtenteKt.idTragittoSalvato(partenza: da, arrivo: a)
        scrivi(TragittiSalvatiKt.aggiungiTragittoSalvato(elenco: elenco, partenza: da, arrivo: a, nome: nome, id: id))
    }

    func rinomina(_ id: String, _ nome: String) {
        scrivi(TragittiSalvatiKt.rinominaTragittoSalvato(elenco: elenco, id: id, nome: nome))
    }

    func rimuovi(_ id: String) {
        scrivi(TragittiSalvatiKt.rimuoviTragittoSalvato(elenco: elenco, id: id))
        partenze[id] = nil
        Promemorie.condivisi.togliDelTragitto(id)
    }

    private func scrivi(_ nuovi: [TragittoSalvato]) {
        elenco = nuovi
        memoria.set(CodificaTragittiSalvati.shared.scrivi(elenco: nuovi), forKey: "tragitti_salvati")
        Scorciatoie.aggiorna(salvati: nuovi)
        DatiWidgetIphone.condiviso.chiedi(forza: true)
        Sincronia.condivisa.cambiati()
    }

    /** Le partenze del tragitto [t]: si richiedono solo se vecchie di 2 minuti o finite. */
    func aggiornaPartenze(_ t: TragittoSalvato, posizione: (Double, Double)?, orario: Orario?, forza: Bool = false) async {
        let adesso = Int64(Date().timeIntervalSince1970 * 1000)
        let prima = partenze[t.id]
        if !forza, TragittiSalvatiKt.partenzeAncoraBuone(prima: prima, adessoMs: adesso, etaMs: 120_000, margineMs: 0) { return }
        let punto = posizione.map { Punto(lat: $0.0, lon: $0.1) }
        guard let nuove = try? await TragittiSalvatiKt.partenzeTragittoSalvato(t: t, posizione: punto, orario: orario) else { return }
        // senza rete restano quelle di prima
        partenze[t.id] = TragittiSalvatiKt.partenzeDaTenere(prima: prima, nuove: nuove, adessoMs: adesso)
    }

    func carta(_ t: TragittoSalvato, adesso: Date) -> CartaSalvato {
        TragittiSalvatiKt.cartaTragittoSalvato(t: t, partenze: partenze[t.id], adessoMs: Int64(adesso.timeIntervalSince1970 * 1000))
    }
}

/** L'ultima posizione, per widget e Apple Watch con Palina chiusa: dopo 6 ore non dice piu' dove sei (come su Android). */
enum PosizioneRicordata {
    static let durata: TimeInterval = 6 * 3600

    static func salva(_ lat: Double, _ lon: Double, _ rilevata: Date) {
        UserDefaults.standard.set("\(lat),\(lon),\(Int(rilevata.timeIntervalSince1970))", forKey: "posizione_widget")
    }

    static func leggi() -> (Double, Double)? {
        let parti = UserDefaults.standard.string(forKey: "posizione_widget")?.split(separator: ",").compactMap { Double($0) } ?? []
        guard parti.count == 3, abs(Date().timeIntervalSince1970 - parti[2]) < durata else { return nil }
        return (parti[0], parti[1])
    }

    /** Con quando e' stata rilevata (in millisecondi): per l'ultimo mezzo per casa, che dice da dove l'ha calcolato. */
    static func conOra(entro secondi: TimeInterval) -> (lat: Double, lon: Double, ms: Int64)? {
        let parti = UserDefaults.standard.string(forKey: "posizione_widget")?.split(separator: ",").compactMap { Double($0) } ?? []
        guard parti.count == 3, abs(Date().timeIntervalSince1970 - parti[2]) < secondi else { return nil }
        return (parti[0], parti[1], Int64(parti[2] * 1000))
    }
}

/** Le scorciatoie tenendo premuta l'icona (testi dal motore, come su Android). */
@MainActor
enum Scorciatoie {
    private static var ultimi: [TragittoSalvato] = []

    /** Con gli stessi tragitti salvati (e' cambiata la casa). */
    static func daCapo() { aggiorna(salvati: ultimi) }

    static func aggiorna(salvati: [TragittoSalvato]) {
        ultimi = salvati
        UIApplication.shared.shortcutItems = WidgetTelefonoKt.scorciatoie(salvati: salvati, conCasa: Servizi.condivisi.ultimoMezzo.casa != nil).map { s in
            let icona: UIApplicationShortcutIcon
            if s.id == "vicina" {
                icona = UIApplicationShortcutIcon(systemImageName: "mappin.and.ellipse")
            } else if s.id == "casa" {
                icona = UIApplicationShortcutIcon(systemImageName: "house")
            } else if s.id == "palina" {
                icona = UIApplicationShortcutIcon(systemImageName: "circle.grid.3x3")
            } else {
                icona = UIApplicationShortcutIcon(systemImageName: "point.topleft.down.to.point.bottomright.curvepath")
            }
            return UIApplicationShortcutItem(type: s.id, localizedTitle: s.titolo, localizedSubtitle: nil, icon: icona)
        }
    }
}

/**
 * I dati dei widget dell'iPhone: li calcola il motore (stesso calcolo di
 * Android), poi le voci minuto per minuto vanno nel gruppo condiviso con
 * l'estensione dei widget.
 */
@MainActor
final class DatiWidgetIphone {
    static let condiviso = DatiWidgetIphone()

    private var motore: MotoreWidgetTelefono?
    private var orario: Orario?
    private var preferiti: Preferiti?
    private var posizione: Posizione?
    private var salvati: Salvati?
    private var inCorso = false
    private var ultimo = Date.distantPast
    private let memoria = UserDefaults.standard

    func prepara(orario: Orario, preferiti: Preferiti, posizione: Posizione, salvati: Salvati) {
        if self.orario !== orario {
            self.orario = orario
            motore = MotoreWidgetTelefono(orario: orario)
        }
        self.preferiti = preferiti
        self.posizione = posizione
        self.salvati = salvati
    }

    /** I tragitti salvati, anche quando e' l'Apple Watch a far partire l'app in sottofondo. */
    func salvatiPerOrologio() -> Salvati {
        if let salvati { return salvati }
        let nuovi = Salvati()
        salvati = nuovi
        return nuovi
    }

    /** Ricalcola (non piu' di una volta al minuto, se non [forza]). */
    func chiedi(forza: Bool) {
        Task { await calcola(forza: forza) }
    }

    /** Una richiesta forzata arrivata durante un calcolo (preferita aggiunta, nome cambiato): si rifa' dopo. */
    private var daRifare = false

    /** Vero se ha ricalcolato, e quindi gia' ridisegnato i widget. */
    @discardableResult
    func calcola(forza: Bool) async -> Bool {
        guard let motore, let preferiti else { return false }
        if inCorso {
            if forza { daRifare = true }
            return false
        }
        if !forza, Date().timeIntervalSince(ultimo) < 60 { return false }
        inCorso = true
        defer {
            inCorso = false
            if daRifare {
                daRifare = false
                Task { await calcola(forza: true) }
            }
        }
        ultimo = Date()
        let qui = posizione?.recente
        if let qui { PosizioneRicordata.salva(qui.lat, qui.lon, qui.rilevata) }
        let punto: (Double, Double)? = qui.map { ($0.lat, $0.lon) } ?? PosizioneRicordata.leggi()
        guard let dati = try? await motore.calcola(
            preferiti: preferiti.fermate, fissate: preferiti.fissate,
            conPosizione: punto != nil, lat: punto?.0 ?? 0, lon: punto?.1 ?? 0,
            salvati: salvati?.json ?? "", prima: memoria.string(forKey: "dati_widget") ?? "", forza: forza,
            nomi: preferiti.nomi,
            abitudini: memoria.string(forKey: "abitudini")
        ) else { return false }
        memoria.set(dati, forKey: "dati_widget")
        scriviVoci()
        return true
    }

    /** In sottofondo (aggiornamento dei widget): se l'app non e' aperta, si apre l'orario solo per questo. */
    func calcolaInSfondo() async {
        if motore == nil {
            guard let orario = await Task.detached(priority: .utility, operation: { Archivio.orarioPerSfondo() }).value else {
                scriviVoci()
                return
            }
            self.orario = orario
            motore = MotoreWidgetTelefono(orario: orario)
            preferiti = preferiti ?? Preferiti()
            salvati = salvati ?? Salvati()
        }
        // iOS concede pochi aggiornamenti al giorno ai widget: uno solo per giro
        if await !calcola(forza: false) { scriviVoci() }
    }

    /** In sottofondo: gli avvisi sulle tue linee e i promemoria (riprogrammati per i prossimi giorni). */
    func avvisiInSfondo() async {
        guard let orario, let preferiti, let salvati else { return }
        let promemorie = Promemorie.condivisi
        promemorie.prepara(orario: orario, preferiti: preferiti, salvati: salvati)
        await promemorie.programma()
        // il biglietto, l'ultimo mezzo per casa e gli appuntamenti gia' noti: si calcolano nel telefono
        Servizi.condivisi.prepara(orario: orario)
        await Servizi.condivisi.programma()
        guard !Task.isCancelled else { return }
        await AvvisiLinee.controlla(orario: orario, preferiti: preferiti, salvati: salvati, promemorie: promemorie)
        guard !Task.isCancelled else { return }
        // lo stato della metro nel widget, poi il calendario, che fa piu' richieste
        await Servizi.condivisi.aggiornaStatoMetro()
        guard !Task.isCancelled else { return }
        await Servizi.condivisi.leggiCalendario()
    }

    /** Le voci per la prossima ora dai dati salvati (anche senza rete), poi WidgetKit le ridisegna. */
    func scriviVoci() {
        guard let dati = memoria.string(forKey: "dati_widget") else { return }
        GruppoWidget.memoria.set(MotoreWidgetKt.vociWidgetTelefono(dati: dati), forKey: GruppoWidget.chiave)
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-tabellone")
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-vicina")
        WidgetCenter.shared.reloadTimelines(ofKind: "palina-tragitto")
        // le fermate che Siri conosce ("Quanto manca a Lavoro")
        ScorciatoiePalina.updateAppShortcutParameters()
    }
}
