import CoreLocation
import CryptoKit
import SwiftUI
import UIKit
import Motore

/** AES-GCM con CryptoKit: lo stesso formato di Android e della pagina che apre chi ha il link. */
final class CifrarioIphone: NSObject, Cifrario {
    func chiaveNuova() -> String { Self.base64(SymmetricKey(size: .bits128).withUnsafeBytes { Data($0) }) }

    func cifra(testo: String, chiave: String) -> String {
        guard let k = Self.byte(chiave), let s = try? AES.GCM.seal(Data(testo.utf8), using: SymmetricKey(data: k)), let tutto = s.combined else { return "" }
        // "combined": 12 byte a caso, il cifrato e il sigillo di 16
        return Self.base64(tutto)
    }

    private static func base64(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    private static func byte(_ t: String) -> Data? {
        var s = t.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while s.count % 4 != 0 { s += "=" }
        return Data(base64Encoded: s)
    }
}

/**
 * "Arrivo dal vivo": la condivisione in corso. Cosa si manda, e quando, lo decide il motore
 * (ArrivoDalVivo.kt); qui la posizione, il messaggio e la memoria per riprenderla.
 */
@MainActor
final class ArrivoVivo: ObservableObject {
    static let condiviso = ArrivoVivo()

    /** L'interruttore delle Impostazioni: spento finche' non lo si accende. */
    @Published private(set) var acceso: Bool
    @Published private(set) var attivo: ArrivoCondiviso?
    /** Il server che serve per il link e' acceso: se no la funzione non si mostra. */
    @Published private(set) var disponibile = ArrivoDalVivo.shared.acceso
    @Published private(set) var preparo = false
    @Published private(set) var errore: String?
    /** Il messaggio da mandare: apre la scelta di a chi. */
    @Published var daMandare: String?

    private let memoria = UserDefaults.standard
    private let motore = ArrivoDalVivo.shared
    private let cifrario = CifrarioIphone()
    private var dove: PuntoVivo?
    private var inviando = false

    private init() {
        acceso = UserDefaults.standard.bool(forKey: "arrivo_dal_vivo")
        attivo = ArrivoDalVivo.shared.leggi(testo: UserDefaults.standard.string(forKey: "arrivo_condiviso"))
        if Prova.guida {
            acceso = true
            ArrivoDalVivo.shared.perProva(si: true)
            disponibile = true
        }
        if acceso { Task { if let si = try? await ArrivoDalVivo.shared.disponibile() { disponibile = si.boolValue } } }
        Veglia.condivisa.precisa(attivo != nil)
    }

    func imposta(_ si: Bool, _ stato: StatoSegui?) {
        acceso = si
        memoria.set(si, forKey: "arrivo_dal_vivo")
        // spegnendolo durante un viaggio chi ha il link non vede piu' niente
        if !si { smetti(stato) }
    }

    private func salva(_ c: ArrivoCondiviso?) {
        attivo = c
        Veglia.condivisa.precisa(c != nil)
        memoria.set(motore.scrivi(c: c), forKey: "arrivo_condiviso")
    }

    /** Una posizione nuova, mentre si viaggia. */
    func posizione(_ p: CLLocation) {
        guard p.horizontalAccuracy >= 0 else { return }
        dove = PuntoVivo(lat: p.coordinate.latitude, lon: p.coordinate.longitude, precisione: p.horizontalAccuracy, quando: Int64(p.timestamp.timeIntervalSince1970 * 1000))
    }

    /** Prepara il link (la prima volta) e apre la scelta di a chi mandarlo. */
    func manda(_ s: StatoSegui, viaggia: @escaping () -> Bool) async {
        guard !preparo else { return }
        errore = nil
        if attivo == nil {
            preparo = true
            defer { preparo = false }
            guard let e = try? await motore.comincia(cifrario: cifrario, s: s, dove: dove) else {
                errore = TestiArrivo.shared.SENZA_RETE
                return
            }
            guard let c = e.condiviso else {
                errore = e.messaggio
                return
            }
            // "Fine viaggio" toccato mentre si preparava: il link non serve piu'
            guard viaggia() else {
                chiudi(c, "", false)
                return
            }
            salva(c)
        }
        if let c = attivo { daMandare = ArrivoDalVivoKt.messaggioArrivo(s: s, c: c) }
    }

    func smetti(_ s: StatoSegui?) { finisci(s, arrivato: false) }

    private func finisci(_ s: StatoSegui?, arrivato: Bool) {
        guard let c = attivo else { return }
        salva(nil)
        chiudi(c, ArrivoDalVivoKt.arrivoDelViaggio(s: s), arrivato)
    }

    private func chiudi(_ c: ArrivoCondiviso, _ nome: String, _ arrivato: Bool) {
        let lavoro = UIApplication.shared.beginBackgroundTask(withName: "arrivo")
        Task {
            try? await motore.finisci(cifrario: cifrario, c: c, nome: nome, arrivato: arrivato)
            UIApplication.shared.endBackgroundTask(lavoro)
        }
    }

    /** Un giro del viaggio, con lo stato di adesso (nil: finito, o si segue altro). [ultimo]: quello di prima. */
    func giro(_ s: StatoSegui?, ultimo: StatoSegui?) {
        guard let c = attivo else { return }
        guard let s, s.viaggio != nil else {
            finisci(ultimo, arrivato: ArrivoDalVivoKt.viaggioArrivato(s: ultimo))
            return
        }
        if ArrivoDalVivoKt.viaggioArrivato(s: s) {
            finisci(s, arrivato: true)
            return
        }
        guard !inviando else { return }
        inviando = true
        Task {
            let resta = try? await motore.aggiorna(cifrario: cifrario, c: c, s: s, dove: dove)
            inviando = false
            // il server non la tiene piu' (dura al massimo sei ore)
            if resta?.boolValue == false, attivo?.id == c.id { salva(nil) }
        }
    }
}

struct SceltaArrivoVivo: View {
    @ObservedObject private var arrivo = ArrivoVivo.condiviso
    @EnvironmentObject private var seguito: Seguito

    var body: some View {
        let testi = TestiArrivo.shared
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE + " " + testi.PRIVACY, acceso: arrivo.acceso, codice: "arrivo-dal-vivo") {
            arrivo.imposta($0, seguito.stato)
        }
    }
}

/** Nel viaggio: "Manda dove sono", e mentre si condivide "Smetti". Niente, se nelle Impostazioni e' spento. */
struct PannelloArrivoVivo: View {
    let stato: StatoSegui
    @ObservedObject private var arrivo = ArrivoVivo.condiviso
    @ObservedObject private var veglia = Veglia.condivisa
    @EnvironmentObject private var seguito: Seguito
    @EnvironmentObject private var posizione: Posizione

    var body: some View {
        let testi = TestiArrivo.shared
        VStack(alignment: .leading, spacing: 4) {
            Text(testi.TITOLO).bold()
            Text(arrivo.attivo != nil ? testi.ATTIVO : testi.PRIVACY).font(.footnote).foregroundStyle(.secondary)
            if let errore = arrivo.errore { Text(errore).font(.footnote).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("errore-arrivo") }
            if posizione.negata {
                Text(testi.SERVE_POSIZIONE).font(.footnote).foregroundStyle(Tavolozza.accento)
            } else if arrivo.attivo != nil, !veglia.accesa {
                Text(testi.SCHERMO_SPENTO).font(.footnote).foregroundStyle(Tavolozza.accento)
            }
        }
        .sheet(isPresented: Binding(get: { arrivo.daMandare != nil }, set: { if !$0 { arrivo.daMandare = nil } })) {
            FoglioCondividi(testo: arrivo.daMandare ?? "").presentationDetents([.medium, .large])
        }
        Button {
            Task { await arrivo.manda(stato) { seguito.stato?.viaggio != nil } }
        } label: {
            HStack {
                Text(arrivo.preparo ? testi.PREPARO : arrivo.attivo != nil ? testi.DI_NUOVO : testi.MANDA).bold()
                if arrivo.preparo { Spacer(); ProgressView() }
            }
        }
        .disabled(arrivo.preparo || posizione.negata)
        .accessibilityIdentifier("manda-arrivo")
        if arrivo.attivo != nil {
            Button(testi.SMETTI, role: .destructive) { arrivo.smetti(stato) }.accessibilityIdentifier("smetti-arrivo")
        }
    }
}

/** La scelta di iOS di a chi mandare un testo, aperta da codice (ShareLink vuole il testo gia' pronto). */
struct FoglioCondividi: UIViewControllerRepresentable {
    let testo: String

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [testo], applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
