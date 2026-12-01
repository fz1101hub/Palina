import Foundation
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
        motore.avvia(attuale: vistaDaChiavi(), adessoMs: Self.adesso)
        _ = importa(testo)
    }

    /** All'apertura: la prima volta le chiavi di oggi diventano voci; poi iCloud, se c'e'. */
    func avvia() {
        motore.avvia(attuale: vistaDaChiavi(), adessoMs: Self.adesso)
        versione += 1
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
        if motore.registra(nuova: vistaDaChiavi(), adessoMs: Self.adesso) {
            versione += 1
            inviaICloud(subito: false)
        }
    }

    var stato: String { motore.stato(adessoMs: Self.adesso) }
    var dispositivi: [VoceDispositivo] { motore.dispositivi(adessoMs: Self.adesso, canali: nil) }
    var copie: [VoceCopia] { motore.copie() }

    func rimuoviDispositivo(_ id: String) {
        motore.rimuoviDispositivo(id: id)
        if iCloudInQuestaVersione { cloud.removeObject(forKey: "dispositivo." + id) }
        versione += 1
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
        if motore.daInviare { inviaICloud(subito: false) }
    }

    /** Scrive il file di questo iPhone qualche secondo dopo l'ultima modifica (o subito). */
    private func inviaICloud(subito: Bool) {
        guard iCloudInQuestaVersione else { return }
        invioCloud?.cancel()
        invioCloud = Task { [weak self] in
            if !subito { try? await Task.sleep(nanoseconds: 3_000_000_000) }
            guard let self, !Task.isCancelled else { return }
            let testo = self.motore.fileDaInviare(adessoMs: Self.adesso)
            // il limite di iCloud e' 1 MB in tutto: i dati di Palina sono molto meno
            guard testo.utf8.count < 900_000 else { return }
            self.cloud.set(testo, forKey: "dispositivo." + self.motore.dispositivo.id)
            self.iCloudAttivo = self.cloud.synchronize() && FileManager.default.ubiquityIdentityToken != nil
            self.motore.inviato(adessoMs: Self.adesso)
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
