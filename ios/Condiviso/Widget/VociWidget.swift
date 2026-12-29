import Foundation

/**
 * Le voci dei widget dell'iPhone, minuto per minuto per la prossima ora: le
 * calcola il motore nell'app (vociWidget, lo stesso contenuto dei widget
 * Android) e le lascia nel gruppo condiviso con l'estensione dei widget.
 */
struct VociWidgetTelefono: Codable {
    var voci: [VoceWidgetTelefono]
    var vuoto: TestiVuoti?
    /** Le fermate preferite e i tragitti salvati che si possono scegliere nei widget. */
    var elenco: ElencoWidget?
}

struct ElencoWidget: Codable {
    var fermate: [VoceElenco]
    var tragitti: [VoceElenco]
}

struct VoceElenco: Codable {
    var id: String
    var nome: String
    var sotto: String?
}

struct TestiVuoti: Codable {
    var tragitto: String
    var vecchio: String
}

struct VoceWidgetTelefono: Codable {
    /** Da quando vale, in millisecondi. */
    var alle: Int64
    var tabellone: WidgetTabelloneVoce
    var vicina: WidgetVicinaVoce
    var tragitto: WidgetTragittoVoce?
    /** Il widget per ogni fermata e ogni tragitto che si puo' scegliere (id -> contenuto). */
    var fermate: [String: WidgetTabelloneVoce]?
    var tragitti: [String: WidgetTragittoVoce]?
}

struct RigaWidgetVoce: Codable, Hashable {
    var linea: String
    var colore: Int64
    var capolinea: String
    var poi: String
    var tra: String
    var tempoReale: Bool
}

struct WidgetTabelloneVoce: Codable {
    var etichetta: String
    var nome: String
    var fermataId: String
    var ora: String
    var righe: [RigaWidgetVoce]
    var nota: String
}

struct WidgetVicinaVoce: Codable {
    var nome: String
    var fermataId: String
    var distanza: String
    var righe: [RigaWidgetVoce]
    var nota: String?
    var etichetta: String
}

struct WidgetTragittoVoce: Codable {
    var id: String
    var nome: String
    var esci: String
    var numero: String
    var unita: String
    var sotto: String
    var linea: String
    var colore: Int64
    var poi: String?
    /** "64 → Metro B · 1 cambio · 32 min". */
    var viaggio: String?
}

/** Lo stato della metro come lo lascia l'app: i testi vengono dal motore. */
struct StatoMetroWidget: Codable {
    var titolo: String
    var ora: String
    var riassunto: String
    /** Quando e' stato calcolato, in millisecondi. */
    var calcolato: Int64
    var linee: [LineaMetroWidget]
}

struct LineaMetroWidget: Codable, Hashable {
    var id: String
    var nome: String
    var sigla: String
    var colore: Int64
    var codice: String
    var stato: String
    var segno: String
    var coloreStato: Int64
    var voce: String
    /** Dall'orario programmato, in millisecondi: quando riapre se e' chiusa, e l'ultima partenza prima della chiusura. */
    var riapre: Int64?
    var chiude: Int64?

    /** Quanto ci mette l'ultima corsa ad arrivare in fondo (come StatoLineaFerro.alle nel motore). */
    static let ultimaCorsa: Int64 = 40 * 60_000

    /** Il momento in cui quello che si vede smette di essere vero, se si sa. */
    var cambia: Int64? {
        if codice == "chiusa" { return riapre.flatMap { $0 > 0 ? $0 : nil } }
        guard ["regolare", "avviso", "stazione"].contains(codice), let chiude, chiude > 0 else { return nil }
        return chiude + Self.ultimaCorsa
    }

    /** La stessa linea piu' tardi, senza ricalcolare: chiusa dopo le ultime corse, "?" da quando riapre. */
    func alle(_ ms: Int64) -> LineaMetroWidget {
        guard let cambia, ms >= cambia else { return self }
        var l = self
        l.codice = codice == "chiusa" ? "ignoto" : "chiusa"
        l.segno = codice == "chiusa" ? "?" : "–"
        l.coloreStato = 0xFF757575
        l.voce = nome
        return l
    }
}

/** Una partenza di un treno seguito, come la scrive il motore (VoceTreno in TrenoAdesso.kt). */
struct VoceTrenoWidget: Codable, Hashable {
    var titolo: String
    var sotto: String
    var fermataId: String
    /** La partenza da orario e quando si e' guardato, in millisecondi (0: non ancora). */
    var parte: Int64
    var ritardo: Int
    var codice: String
    var breve: String
    var testo: String
    var guardato: Int64

    /** Fino a quando mostrarla (come VoceTreno.finoA nel motore). */
    var finoA: Int64 { parte + Int64(codice == "problema" ? 10 : max(ritardo, 0) + 2) * 60_000 }
}

enum GruppoWidget {
    /**
     * Il gruppo condiviso tra l'app e i widget. AltStore cambia il nome del
     * gruppo e lo scrive in ALTAppGroups.
     */
    static var nome: String {
        (Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String])?.first ?? "group.it.palinaroma"
    }

    static var memoria: UserDefaults { UserDefaults(suiteName: nome) ?? .standard }

    static let chiave = "widget_telefono"
    /** Lo stato della metro (CodificaStatoFerro del motore). */
    static let chiaveMetro = "stato_ferro"

    /** Le prossime partenze dei treni seguiti (CodificaVociTreno del motore). */
    static let chiaveTreno = "voci_treno"

    static func treni() -> [VoceTrenoWidget] {
        guard let testo = memoria.string(forKey: chiaveTreno), let dati = testo.data(using: .utf8) else { return [] }
        return (try? JSONDecoder().decode([VoceTrenoWidget].self, from: dati)) ?? []
    }

    static func statoMetro() -> StatoMetroWidget? {
        guard let testo = memoria.string(forKey: chiaveMetro), let dati = testo.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(StatoMetroWidget.self, from: dati)
    }

    static func leggi() -> VociWidgetTelefono? {
        guard let testo = memoria.string(forKey: chiave), let dati = testo.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(VociWidgetTelefono.self, from: dati)
    }
}
