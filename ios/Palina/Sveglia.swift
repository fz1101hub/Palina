import AlarmKit
import AudioToolbox
import AVFoundation
import SwiftUI
import UserNotifications
import Motore

/**
 * "Svegliami alla fermata": prima di ogni discesa suona finche' non si tocca "Sono sveglio".
 * Tre strade, dalla migliore: una sveglia vera di iOS (da iOS 26, suona anche in silenzioso e ad
 * app chiusa); il suono di Palina, se il viaggio la tiene sveglia (vedi Veglia.swift); e, se
 * iOS l'ha fermata, tre notifiche con lo stesso suono. Quando suonare lo decide il motore.
 */
@MainActor
final class Sveglia: ObservableObject {
    static let condivisa = Sveglia()

    /** Quanto prima (il codice di SvegliaDiscesa), vuoto se e' spenta. */
    @Published private(set) var scelta: String
    /** Cosa sta suonando. */
    @Published private(set) var suona: AvvisoOra?
    /** Le sveglie di iOS (da iOS 26) non sono permesse: suona Palina. */
    @Published private(set) var senzaPermesso = false

    /** Chi segue il viaggio lo dice al motore. */
    var cambiata: (@MainActor () -> Void)?

    private static let suono = "sveglia.wav"
    private static let prefisso = "sveglia-fermata-"
    /** Dopo tre minuti si e' scesi, o la fermata e' passata. */
    private static let durata: TimeInterval = 3 * 60

    private var lettore: AVAudioPlayer?
    private var fine: Task<Void, Never>?
    /** La sveglia programmata: per quando e per quale discesa. */
    private var programmata: (id: String, alle: Int64)?
    /** Suona per "Prova la sveglia": non c'entra il viaggio. */
    private var inProva = false
    /** Potrebbero esserci notifiche programmate (anche dall'ultima volta che Palina era aperta). */
    private var daTogliere = true

    private init() {
        scelta = UserDefaults.standard.string(forKey: "svegliami") ?? ""
        if Prova.sveglia { scelta = "prima" }
    }

    func imposta(_ codice: String) {
        let prima = scelta
        scelta = codice
        UserDefaults.standard.set(codice, forKey: "svegliami")
        if codice.isEmpty { annulla() }
        cambiata?()
        guard prima.isEmpty, !codice.isEmpty else { return }
        Task {
            await chiediPermessi()
            // la sveglia del viaggio in corso era gia' programmata senza quella di iOS: adesso si puo'
            guard !scelta.isEmpty else { return }
            programmata = nil
            cambiata?()
        }
    }

    private func chiediPermessi() async {
        guard !Prova.attive else { return }
        _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        if #available(iOS 26.0, *) {
            senzaPermesso = !(await SveglieDiSistema.permesso(chiedi: true))
        }
    }

    // MARK: - Programmata

    /** La prossima sveglia del viaggio (nil: non ce ne sono altre): si sposta col mezzo. Quella che sta suonando va avanti. */
    func programma(_ s: AvvisoFuturo?) {
        guard let s, !scelta.isEmpty else {
            togliProgrammata()
            return
        }
        if let p = programmata, p.id == s.id, abs(p.alle - s.alleMs) < 20_000 { return }
        programmata = (s.id, s.alleMs)
        let quando = Date(timeIntervalSince1970: Double(s.alleMs) / 1000)
        if suona == nil { togliNotifiche() }
        Task {
            if #available(iOS 26.0, *), await SveglieDiSistema.metti(quando, titolo: s.titolo) {
                // intanto il viaggio e' finito, o la sveglia si e' spostata
                if programmata == nil { SveglieDiSistema.togli() }
                return
            }
            // un'altra sveglia e' arrivata intanto
            guard programmata?.id == s.id, programmata?.alle == s.alleMs else { return }
            mettiNotifiche(quando, s)
        }
    }

    private func togliProgrammata() {
        if #available(iOS 26.0, *) { SveglieDiSistema.togli() }
        guard programmata != nil || daTogliere else { return }
        programmata = nil
        if suona == nil { togliNotifiche() }
    }

    /** Niente piu' da svegliare: viaggio finito, o sveglia spenta. Zittisce anche quella che suona. */
    func annulla() {
        togliProgrammata()
        if #available(iOS 26.0, *) { SveglieDiSistema.zittisci() }
        if !inProva { ferma() }
    }

    /** Se iOS ferma Palina: tre notifiche, mezzo minuto una dall'altra, col suono della sveglia. */
    private func mettiNotifiche(_ quando: Date, _ s: AvvisoFuturo) {
        daTogliere = true
        for i in 0..<3 {
            let tra = quando.timeIntervalSinceNow + Double(i) * 30
            guard tra > 1 else { continue }
            let c = UNMutableNotificationContent()
            c.title = s.titolo
            c.body = s.testo
            c.sound = UNNotificationSound(named: UNNotificationSoundName(Self.suono))
            c.interruptionLevel = .timeSensitive
            c.userInfo = ["apri": "viaggio"]
            UNUserNotificationCenter.current().add(UNNotificationRequest(
                identifier: Self.prefisso + String(i), content: c, trigger: UNTimeIntervalNotificationTrigger(timeInterval: tra, repeats: false)
            ))
        }
    }

    private func togliNotifiche() {
        daTogliere = false
        let tutte = (0..<3).map { Self.prefisso + String($0) }
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: tutte)
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: tutte)
    }

    // MARK: - Adesso

    /**
     * L'ora e' arrivata e Palina e' sveglia: se la sveglia di iOS c'e' suona quella, altrimenti il
     * suono di Palina. True: suona Palina, e deve vibrare anche il polso (quella di iOS ci arriva da sola).
     */
    func suona(_ a: AvvisoOra) -> Bool {
        let alle = programmata.map { Double($0.alle) / 1000 }
        programmata = nil
        if #available(iOS 26.0, *), SveglieDiSistema.passaAlSuono() { return false }
        togliNotifiche()
        // le notifiche hanno gia' suonato e adesso Palina e' aperta: chi la guarda e' sveglio
        if let alle, Date().timeIntervalSince1970 - alle > 45, UIApplication.shared.applicationState == .active { return false }
        comincia(a)
        return true
    }

    /** "Prova la sveglia". */
    func prova() {
        comincia(AvvisoOra(id: "sveglia-prova", titolo: TestiSveglia.shared.PROVA, testo: TestiSveglia.shared.PROVA_TESTO))
        inProva = true
    }

    private func comincia(_ a: AvvisoOra) {
        ferma()
        suona = a
        // "playback" si sente anche col tasto del silenzioso
        let audio = AVAudioSession.sharedInstance()
        try? audio.setCategory(.playback, mode: .default, options: [.duckOthers])
        try? audio.setActive(true)
        if let url = Bundle.main.url(forResource: "sveglia", withExtension: "wav"), let l = try? AVAudioPlayer(contentsOf: url) {
            l.numberOfLoops = -1
            l.volume = 1
            l.play()
            lettore = l
        }
        fine = Task { [weak self] in
            let inizio = Date()
            var giro = 0
            while !Task.isCancelled, Date().timeIntervalSince(inizio) < Self.durata {
                if UIApplication.shared.applicationState == .active {
                    AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
                } else if giro % 6 == 0 {
                    // a schermo spento vibra (e accende lo schermo) la notifica
                    self?.notificaAdesso(a)
                }
                giro += 1
                try? await Task.sleep(nanoseconds: 1_500_000_000)
            }
            if !Task.isCancelled { self?.ferma() }
        }
    }

    private func notificaAdesso(_ a: AvvisoOra) {
        let c = UNMutableNotificationContent()
        c.title = a.titolo
        c.body = a.testo
        c.sound = lettore?.isPlaying == true ? .default : UNNotificationSound(named: UNNotificationSoundName(Self.suono))
        c.interruptionLevel = .timeSensitive
        c.userInfo = ["apri": "viaggio"]
        daTogliere = true
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.prefisso + "0", content: c, trigger: nil))
    }

    /** "Sono sveglio". */
    func ferma() {
        fine?.cancel()
        fine = nil
        inProva = false
        guard suona != nil || lettore != nil else { return }
        lettore?.stop()
        lettore = nil
        suona = nil
        togliNotifiche()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        PonteWatch.condiviso.sveglio()
    }
}

/** Alla sveglia di iOS non serve sapere altro. */
@available(iOS 26.0, *)
struct DatiSveglia: AlarmMetadata {}

/** Le sveglie di iOS 26 (AlarmKit): suonano come quelle dell'Orologio, anche in silenzioso e con Palina chiusa. */
@available(iOS 26.0, *)
@MainActor
private enum SveglieDiSistema {
    private static let chiave = "sveglia_sistema"
    private static let chiaveOra = "sveglia_sistema_ora"
    /** Quella che sta suonando (o ha appena suonato). */
    private static let chiaveSuona = "sveglia_sistema_suona"

    static func permesso(chiedi: Bool) async -> Bool {
        guard !Prova.attive else { return false }
        switch AlarmManager.shared.authorizationState {
        case .authorized: return true
        case .notDetermined:
            guard chiedi else { return false }
            return (try? await AlarmManager.shared.requestAuthorization()) == .authorized
        default: return false
        }
    }

    /** Al posto di quella di prima. False: non si puo', ci pensa Palina. */
    static func metti(_ quando: Date, titolo: String) async -> Bool {
        guard await permesso(chiedi: false) else { return false }
        togli()
        let id = UUID()
        let avviso = AlarmPresentation.Alert(
            title: LocalizedStringResource(stringLiteral: titolo),
            stopButton: AlarmButton(text: LocalizedStringResource(stringLiteral: TestiSveglia.shared.FERMA), textColor: .white, systemImageName: "checkmark")
        )
        let attributi = AlarmAttributes<DatiSveglia>(presentation: AlarmPresentation(alert: avviso), metadata: DatiSveglia(), tintColor: Tavolozza.oro)
        let alle = max(quando, Date().addingTimeInterval(3))
        let scelte = AlarmManager.AlarmConfiguration<DatiSveglia>.alarm(schedule: .fixed(alle), attributes: attributi)
        guard (try? await AlarmManager.shared.schedule(id: id, configuration: scelte)) != nil else { return false }
        UserDefaults.standard.set(id.uuidString, forKey: chiave)
        UserDefaults.standard.set(alle.timeIntervalSince1970, forKey: chiaveOra)
        return true
    }

    /**
     * L'ora e' arrivata: true se c'e' una sveglia di iOS che suona tra pochi secondi, suona adesso
     * o ha gia' suonato. Da qui non e' piu' quella "programmata": la prossima non la cancella.
     */
    static func passaAlSuono() -> Bool {
        guard let testo = UserDefaults.standard.string(forKey: chiave) else { return false }
        let tra = UserDefaults.standard.double(forKey: chiaveOra) - Date().timeIntervalSince1970
        guard tra < 30, tra > -600 else { return false }
        UserDefaults.standard.set(testo, forKey: chiaveSuona)
        UserDefaults.standard.removeObject(forKey: chiave)
        return true
    }

    /** Via quella programmata (se l'ora e' gia' passata suona, o ha suonato: resta). */
    static func togli() {
        guard let testo = UserDefaults.standard.string(forKey: chiave), let id = UUID(uuidString: testo) else { return }
        if UserDefaults.standard.double(forKey: chiaveOra) > Date().timeIntervalSince1970 {
            try? AlarmManager.shared.cancel(id: id)
        } else {
            UserDefaults.standard.set(testo, forKey: chiaveSuona)
        }
        UserDefaults.standard.removeObject(forKey: chiave)
    }

    /** Il viaggio e' finito mentre suonava. */
    static func zittisci() {
        guard let testo = UserDefaults.standard.string(forKey: chiaveSuona), let id = UUID(uuidString: testo) else { return }
        UserDefaults.standard.removeObject(forKey: chiaveSuona)
        // non ancora suonata: si toglie; se suona adesso si ferma
        if (try? AlarmManager.shared.stop(id: id)) == nil { try? AlarmManager.shared.cancel(id: id) }
    }
}

/**
 * La sveglia ha una finestra sua, sopra a quella di Palina: una scheda aperta ("Avvisami", la scelta
 * dell'ora...) impedirebbe di mostrarla dalla schermata sotto, e suonerebbe senza il pulsante per fermarla.
 */
@MainActor
final class FinestraSveglia {
    static let condivisa = FinestraSveglia()
    private var finestra: UIWindow?

    func mostra(_ si: Bool) {
        guard si else {
            finestra?.isHidden = true
            finestra = nil
            return
        }
        guard finestra == nil else { return }
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard let scena = scene.first(where: { $0.activationState == .foregroundActive }) ?? scene.first else { return }
        let f = UIWindow(windowScene: scena)
        f.windowLevel = .alert + 1
        let vista = UIHostingController(rootView: SvegliaVista())
        vista.view.accessibilityViewIsModal = true
        f.rootViewController = vista
        f.makeKeyAndVisible()
        finestra = f
    }
}

/** La sveglia a schermo intero: dove si scende e un pulsante solo, grande. */
struct SvegliaVista: View {
    @ObservedObject private var sveglia = Sveglia.condivisa
    @State private var ultimo: AvvisoOra?

    var body: some View {
        let a = sveglia.suona ?? ultimo
        ScrollView {
            VStack(spacing: 22) {
                Image(systemName: "alarm.waves.left.and.right.fill").font(.system(size: 64)).accessibilityHidden(true)
                Text(a?.titolo ?? "").font(.largeTitle.weight(.black)).multilineTextAlignment(.center)
                Text(a?.testo ?? "").font(.title3).multilineTextAlignment(.center)
                Button { sveglia.ferma() } label: {
                    Text(TestiSveglia.shared.FERMA).font(.title.bold()).frame(maxWidth: .infinity, minHeight: 88)
                }
                .buttonStyle(.borderedProminent)
                .tint(Tavolozza.inchiostro)
                .foregroundStyle(Tavolozza.oro)
                .accessibilityIdentifier("sono-sveglio")
            }
            .foregroundStyle(Tavolozza.inchiostro)
            .padding(24)
            .frame(maxWidth: 560)
            .containerRelativeFrame(.vertical, alignment: .center)
            .frame(maxWidth: .infinity)
        }
        .background(Tavolozza.oro.ignoresSafeArea())
        .onAppear { ultimo = sveglia.suona }
    }
}

/** "Svegliami alla fermata" nelle Impostazioni e ([breve]) nella schermata del viaggio. */
struct SceltaSvegliamiVista: View {
    var breve = false
    @ObservedObject private var sveglia = Sveglia.condivisa

    var body: some View {
        let testi = TestiSveglia.shared
        InterruttoreServizio(titolo: testi.TITOLO, testo: testi.SPIEGAZIONE, acceso: !sveglia.scelta.isEmpty, codice: "svegliami") {
            sveglia.imposta($0 ? SvegliaDiscesa.prima.codice : "")
        }
        if !sveglia.scelta.isEmpty {
            Picker(testi.TITOLO, selection: Binding(get: { sveglia.scelta }, set: { sveglia.imposta($0) })) {
                ForEach([SvegliaDiscesa.prima, .due, .cinque, .dieci, .quindici], id: \.codice) { s in Text(testi.etichetta(codice: s.codice)).tag(s.codice) }
            }
            .pickerStyle(.menu)
            .labelsHidden()
            .tint(Tavolozza.accento)
            .accessibilityIdentifier("quanto-prima")
            Text(testi.VOLUME).font(.footnote).foregroundStyle(.secondary)
            if !breve {
                Button(testi.PROVA) { sveglia.prova() }.accessibilityIdentifier("prova-sveglia")
            }
        }
    }
}
