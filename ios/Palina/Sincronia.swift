import Foundation
import GoogleSignIn
import Security
import UIKit
import Motore

/**
 * Backup e sincronizzazione sull'iPhone: la cartella dei dati dell'utente
 * (Application Support/Utente, nel backup del telefono), iCloud chiave-valore
 * (quando l'app e' firmata con l'account sviluppatore) e il collegamento con le
 * chiavi di oggi. La logica e' nel motore (MotoreSincronia), uguale su Android.
 */
final class CartellaSwift: NSObject, CartellaUtente {
    private let url: URL

    init(url: URL) {
        self.url = url
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    }

    func leggi(nome: String) -> String? { try? String(contentsOf: url.appendingPathComponent(nome), encoding: .utf8) }

    func scrivi(nome: String, testo: String) {
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        try? testo.write(to: url.appendingPathComponent(nome), atomically: true, encoding: .utf8)
    }

    func elenco() -> [String] { (try? FileManager.default.contentsOfDirectory(atPath: url.path)) ?? [] }

    func cancella(nome: String) { try? FileManager.default.removeItem(at: url.appendingPathComponent(nome)) }
}

/** Il token di Google per il motore: lo legge solo durante un giro, sul thread principale. */
final class TokenGoogle: @unchecked Sendable {
    var valore: String?
}

extension Notification.Name {
    /** I dati dell'utente sono cambiati da un altro dispositivo, da un file o da una copia. */
    static let datiUtenteCambiati = Notification.Name("PalinaDatiUtenteCambiati")
}

@MainActor
final class Sincronia: ObservableObject {
    static let condivisa = Sincronia()

    /** Cambia a ogni modifica, unione o copia: la schermata del backup si ridisegna. */
    @Published private(set) var versione = 0
    private let memoria = UserDefaults.standard
    private let motore: MotoreSincronia
    private let cloud = NSUbiquitousKeyValueStore.default
    private var invioCloud: Task<Void, Never>?

    /** iCloud c'e' solo con l'app firmata con l'account sviluppatore (PalinaICloud = YES nella build). */
    let iCloudInQuestaVersione: Bool = (Bundle.main.object(forInfoDictionaryKey: "PalinaICloud") as? String) == "YES"
    @Published private(set) var iCloudAttivo = false

    private let cartella = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Utente")

    /**
     * Google Drive c'e' con il client iOS del progetto Google Cloud (PALINA_GOOGLE_ID
     * nella build: la parte prima di ".apps.googleusercontent.com").
     */
    let googleInQuestaVersione: Bool = !((Bundle.main.object(forInfoDictionaryKey: "PalinaGoogleID") as? String) ?? "").isEmpty
    @Published private(set) var googleCollegato = UserDefaults.standard.bool(forKey: "google_collegato")
    @Published private(set) var erroreGoogle: String?
    private let tokenGoogle = TokenGoogle()
    private lazy var drive: CanaleDrive = {
        let token = tokenGoogle
        return GoogleDriveKt.canaleDriveConToken { token.valore }
    }()
    private var giroGoogle = false
    private var invioGoogle: Task<Void, Never>?

    private init() {
        let dispositivo = InfoDispositivo(id: Sincronia.idDispositivo(), nome: UIDevice.current.model, sistema: "ios")
        motore = MotoreSincronia(cartella: CartellaSwift(url: cartella), dispositivo: dispositivo)
    }

    /**
     * Prova sul simulatore (-provaBackup YES): due preferite, esportate; poi l'app
     * come appena reinstallata (niente dati dell'utente) e il file reimportato.
     */
    func provaEsportaReinstallaImporta() {
        memoria.set(["70078", "05000"], forKey: "preferiti")
        memoria.set(CodificaNomi.shared.scrivi(nomi: ["70078": "Lavoro"]), forKey: "nomi_fermate")
        cambiati()
        guard let url = fileDaEsportare(), let testo = try? String(contentsOf: url, encoding: .utf8) else { return }
        for chiave in ["preferiti", "linee_fissate", "nomi_fermate", "tragitti_salvati", "luoghi_recenti", "promemoria"] {
            memoria.removeObject(forKey: chiave)
        }
        try? FileManager.default.removeItem(at: cartella)
        NotificationCenter.default.post(name: .datiUtenteCambiati, object: nil)
        _ = motore.avvia(attuale: vistaDaChiavi(), adessoMs: Self.adesso)
        _ = importa(testo)
    }

    /**
     * I dati di questo iPhone aperti (una volta sola), anche in sottofondo quando iOS avvia l'app
     * senza finestra: senza, la sincronizzazione partirebbe da un elenco vuoto.
     */
    private func apriDati() {
        guard !motore.avviato else { return }
        // dati uniti l'ultima volta ma non ancora scritti nelle chiavi (app chiusa in quel momento)
        if let v = motore.avvia(attuale: vistaDaChiavi(), adessoMs: Self.adesso) { applica(v) }
        versione += 1
    }

    /** All'apertura: la prima volta le chiavi di oggi diventano voci; poi iCloud, se c'e'. */
    func avvia() {
        apriDati()
        guard iCloudInQuestaVersione else { return }
        NotificationCenter.default.addObserver(forName: NSUbiquitousKeyValueStore.didChangeExternallyNotification, object: cloud, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.leggiICloud() }
        }
        iCloudAttivo = cloud.synchronize() && FileManager.default.ubiquityIdentityToken != nil
        leggiICloud()
        inviaICloud(subito: true)
    }

    /** Dopo ogni modifica di preferite, nomi, tragitti, luoghi, promemoria o "senza gradini". */
    func cambiati() {
        apriDati()
        if motore.registra(nuova: vistaDaChiavi(), adessoMs: Self.adesso) {
            versione += 1
            inviaICloud(subito: false)
            inviaGoogleTraPoco()
        }
    }

    var stato: String { motore.stato(adessoMs: Self.adesso) }
    var dispositivi: [VoceDispositivo] {
        var canali: Set<String> = []
        if iCloudInQuestaVersione { canali.insert("iCloud") }
        if googleCollegato { canali.insert(GoogleDriveKt.CANALE_GOOGLE) }
        return motore.dispositivi(adessoMs: Self.adesso, canali: canali)
    }
    var copie: [VoceCopia] { motore.copie() }

    func rimuoviDispositivo(_ id: String) {
        motore.rimuoviDispositivo(id: id)
        if iCloudInQuestaVersione { cloud.removeObject(forKey: "dispositivo." + id) }
        if googleCollegato { Task { try? await drive.rimuoviSulPrincipale(id: id) } }
        versione += 1
    }

    // --- Google Drive: la cartella "Palina" con un file per dispositivo (le chiamate sono nel motore)

    /** Un giro con Google Drive, se e' collegato: all'apertura, ogni minuto, dopo le modifiche e in sottofondo. */
    func sincronizzaGoogle() async {
        guard googleInQuestaVersione, googleCollegato, !giroGoogle else { return }
        giroGoogle = true
        defer { giroGoogle = false }
        apriDati()
        do {
            tokenGoogle.valore = try await Self.tokenGoogle()
        } catch {
            // senza rete il permesso non si puo' rinnovare: non e' il permesso che manca
            erroreGoogle = TestiBackup.shared.GOOGLE_NON_RISPONDE
            versione += 1
            return
        }
        if let esito = try? await drive.sincronizzaSulPrincipale(m: motore, adessoMs: Self.adesso, applica: { [weak self] v in self?.applica(v) }) {
            erroreGoogle = esito.errore
        }
        versione += 1
    }

    /** "Collega Google Drive": accesso a Google con il solo permesso drive.file. */
    func collegaGoogle() async {
        guard googleInQuestaVersione, let schermata = Self.schermataInCima() else { return }
        let accesso = GIDSignIn.sharedInstance
        accesso.configuration = GIDConfiguration(clientID: Self.clientIdGoogle)
        do {
            var utente = accesso.currentUser
            if utente == nil, accesso.hasPreviousSignIn() { utente = try? await accesso.restorePreviousSignIn() }
            if let utente {
                if !(utente.grantedScopes ?? []).contains(GoogleDriveKt.PERMESSO_DRIVE) {
                    _ = try await utente.addScopes([GoogleDriveKt.PERMESSO_DRIVE], presenting: schermata)
                }
            } else {
                _ = try await accesso.signIn(withPresenting: schermata, hint: nil, additionalScopes: [GoogleDriveKt.PERMESSO_DRIVE])
            }
            impostaGoogle(true)
            await sincronizzaGoogle()
        } catch {
            erroreGoogle = TestiBackup.shared.GOOGLE_NEGATO
            versione += 1
        }
    }

    func scollegaGoogle() {
        impostaGoogle(false)
        // si esce anche da Google: ricollegando si puo' scegliere un altro account
        GIDSignIn.sharedInstance.signOut()
        erroreGoogle = nil
        versione += 1
    }

    private func impostaGoogle(_ si: Bool) {
        googleCollegato = si
        memoria.set(si, forKey: "google_collegato")
    }

    /** Qualche secondo dopo l'ultima modifica: il file si scrive una volta sola. */
    private func inviaGoogleTraPoco() {
        guard googleCollegato else { return }
        invioGoogle?.cancel()
        invioGoogle = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            guard !Task.isCancelled else { return }
            await self?.sincronizzaGoogle()
        }
    }

    private static var clientIdGoogle: String {
        ((Bundle.main.object(forInfoDictionaryKey: "PalinaGoogleID") as? String) ?? "") + ".apps.googleusercontent.com"
    }

    /** Il token di adesso (GoogleSignIn lo rinnova quando sta per scadere), senza chiedere nulla. */
    private static func tokenGoogle() async throws -> String? {
        let accesso = GIDSignIn.sharedInstance
        if accesso.configuration == nil { accesso.configuration = GIDConfiguration(clientID: clientIdGoogle) }
        var utente = accesso.currentUser
        if utente == nil, accesso.hasPreviousSignIn() {
            do { utente = try await accesso.restorePreviousSignIn() } catch { if soloRete(error) { throw error } }
        }
        guard let utente, (utente.grantedScopes ?? []).contains(GoogleDriveKt.PERMESSO_DRIVE) else { return nil }
        do {
            return try await utente.refreshTokensIfNeeded().accessToken.tokenString
        } catch {
            if soloRete(error) { throw error }
            return nil
        }
    }

    /** Senza rete, o il server di Google non risponde: AppAuth (dentro GoogleSignIn) ha un suo dominio di errori. */
    private static func soloRete(_ errore: Error) -> Bool {
        let e = errore as NSError
        if e.domain == NSURLErrorDomain { return true }
        // OIDErrorCodeNetworkError e OIDErrorCodeServerError
        if e.domain == "org.openid.appauth.general", e.code == -5 || e.code == -6 { return true }
        guard let sotto = e.userInfo[NSUnderlyingErrorKey] as? Error else { return false }
        return soloRete(sotto)
    }

    private static func schermataInCima() -> UIViewController? {
        let scena = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
        var cima = scena?.windows.first { $0.isKeyWindow }?.rootViewController
        while let sopra = cima?.presentedViewController { cima = sopra }
        return cima
    }

    func ripristina(_ nome: String) -> Bool {
        guard let v = motore.ripristinaCopia(nome: nome, adessoMs: Self.adesso) else { return false }
        applica(v)
        return true
    }

    /** Il file da condividere, nella cartella temporanea. */
    func fileDaEsportare() -> URL? {
        let adesso = Self.adesso
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(motore.nomeEsportazione(adessoMs: adesso))
        do {
            try motore.esporta(adessoMs: adesso).write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch {
            return nil
        }
    }

    func importa(_ testo: String) -> EsitoImportazione {
        let esito = motore.importa(testo: testo, adessoMs: Self.adesso)
        if let v = esito.vista { applica(v) } else { versione += 1 }
        return esito
    }

    // --- le chiavi di oggi (le leggono anche widget, Apple Watch e Siri)

    private func vistaDaChiavi() -> VistaUtente {
        SincroniaKt.vistaDaChiavi(
            preferiti: memoria.stringArray(forKey: "preferiti") ?? [],
            fissate: memoria.stringArray(forKey: "linee_fissate") ?? [],
            nomi: memoria.string(forKey: "nomi_fermate"),
            tragitti: memoria.string(forKey: "tragitti_salvati"),
            luoghi: memoria.string(forKey: "luoghi_recenti"),
            promemoria: memoria.string(forKey: "promemoria"),
            senzaGradini: memoria.bool(forKey: "tragitti_senza_gradini")
        )
    }

    /** I dati arrivati: si riscrivono le chiavi e i dati dell'app si rileggono. */
    private func applica(_ v: VistaUtente) {
        let c = SincroniaKt.chiaviDaVista(v: v)
        memoria.set(c.preferiti, forKey: "preferiti")
        memoria.set(c.fissate, forKey: "linee_fissate")
        memoria.set(c.nomi, forKey: "nomi_fermate")
        memoria.set(c.tragitti, forKey: "tragitti_salvati")
        memoria.set(c.luoghi, forKey: "luoghi_recenti")
        memoria.set(c.promemoria, forKey: "promemoria")
        memoria.set(c.senzaGradini, forKey: "tragitti_senza_gradini")
        // le chiavi hanno i dati uniti: se l'app si chiude adesso, alla riapertura sono gia' questi
        memoria.synchronize()
        motore.applicata()
        OpzioniTragitti.shared.senzaGradini = c.senzaGradini
        versione += 1
        NotificationCenter.default.post(name: .datiUtenteCambiati, object: nil)
    }

    // --- iCloud chiave-valore: una chiave per dispositivo, con tutti i dati gia' uniti

    private func leggiICloud() {
        guard iCloudInQuestaVersione else { return }
        let mia = "dispositivo." + motore.dispositivo.id
        let testi = cloud.dictionaryRepresentation.compactMap { chiave, valore -> String? in
            guard chiave.hasPrefix("dispositivo."), chiave != mia else { return nil }
            return valore as? String
        }
        if let v = motore.riceviTesti(testi: testi, canale: "iCloud", adessoMs: Self.adesso) { applica(v) } else { versione += 1 }
        if motore.daInviare(canale: "iCloud", adessoMs: Self.adesso) { inviaICloud(subito: false) }
    }

    /** Scrive il file di questo iPhone qualche secondo dopo l'ultima modifica (o subito). */
    private func inviaICloud(subito: Bool) {
        guard iCloudInQuestaVersione else { return }
        invioCloud?.cancel()
        invioCloud = Task { [weak self] in
            if !subito { try? await Task.sleep(nanoseconds: 3_000_000_000) }
            guard let self, !Task.isCancelled else { return }
            let mandata = self.motore.improntaDati()
            let testo = self.motore.fileDaInviare(adessoMs: Self.adesso)
            // il limite di iCloud e' 1 MB in tutto: i dati di Palina sono molto meno
            guard testo.utf8.count < 900_000 else { return }
            self.cloud.set(testo, forKey: "dispositivo." + self.motore.dispositivo.id)
            self.iCloudAttivo = self.cloud.synchronize() && FileManager.default.ubiquityIdentityToken != nil
            self.motore.inviato(canale: "iCloud", mandata: mandata, adessoMs: Self.adesso)
            self.versione += 1
        }
    }

    private static var adesso: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    /**
     * L'identificativo di questo iPhone, nel portachiavi "solo questo dispositivo":
     * non passa a un iPhone nuovo con il backup, che cosi' e' un altro dispositivo.
     */
    private static func idDispositivo() -> String {
        let domanda: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "it.palinaroma.dispositivo",
            kSecAttrAccount as String: "id",
            kSecReturnData as String: true,
        ]
        var risultato: AnyObject?
        if SecItemCopyMatching(domanda as CFDictionary, &risultato) == errSecSuccess,
           let dati = risultato as? Data, let id = String(data: dati, encoding: .utf8), !id.isEmpty {
            return id
        }
        let nuovo = DatiUtenteKt.nuovoIdDispositivo()
        let voce: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "it.palinaroma.dispositivo",
            kSecAttrAccount as String: "id",
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: Data(nuovo.utf8),
        ]
        SecItemAdd(voce as CFDictionary, nil)
        return nuovo
    }
}
