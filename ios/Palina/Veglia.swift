import CoreLocation
import UIKit

/**
 * Tiene sveglia Palina durante "Guidami" e "Avvisami", anche a schermo spento: iOS ferma le
 * app chiuse, ma non quelle che usano la posizione durante un percorso, come i navigatori.
 * Cosi' i ritardi si aggiornano e, persa una coincidenza, si cerca un altro percorso. Basta il
 * permesso "Mentre usi l'app"; iOS mostra l'indicatore blu. Si spegne dalle Impostazioni.
 */
@MainActor
final class Veglia: NSObject, ObservableObject, CLLocationManagerDelegate {
    static let condivisa = Veglia()

    /** L'interruttore: acceso finche' non lo si spegne. */
    @Published private(set) var accesa = UserDefaults.standard.object(forKey: "veglia") == nil || UserDefaults.standard.bool(forKey: "veglia")
    private(set) var attiva = false
    /** Una posizione mentre si viaggia: serve solo qui, per "Sei ancora a Termini?". */
    var nuova: (@MainActor (CLLocation) -> Void)?
    private var ultimaDetta = Date.distantPast

    private let gestore = CLLocationManager()
    private var sessione: CLBackgroundActivitySession?

    private override init() {
        super.init()
        gestore.delegate = self
        // la precisione minima con cui iOS non sospende l'app: consuma poco (Wi-Fi e celle, di solito senza GPS)
        gestore.desiredAccuracy = kCLLocationAccuracyHundredMeters
        gestore.distanceFilter = kCLDistanceFilterNone
        gestore.pausesLocationUpdatesAutomatically = false
        gestore.activityType = .otherNavigation
        gestore.showsBackgroundLocationIndicator = true
    }

    /** Mentre si condivide "Arrivo dal vivo" serve sapere bene dove si e'; altrimenti basta poco. */
    func precisa(_ si: Bool) {
        gestore.desiredAccuracy = si ? kCLLocationAccuracyNearestTenMeters : kCLLocationAccuracyHundredMeters
    }

    private var permessa: Bool { gestore.authorizationStatus == .authorizedWhenInUse || gestore.authorizationStatus == .authorizedAlways }

    func imposta(accesa si: Bool) {
        accesa = si
        UserDefaults.standard.set(si, forKey: "veglia")
        if !si { segui(false) }
    }

    /** [si]: c'e' qualcosa da seguire. Si puo' cominciare solo con Palina davanti; finito si spegne subito. */
    func segui(_ si: Bool) {
        let serve = si && accesa && permessa
        guard serve != attiva else { return }
        if serve {
            guard UIApplication.shared.applicationState != .background else { return }
            attiva = true
            sessione = CLBackgroundActivitySession()
            gestore.allowsBackgroundLocationUpdates = true
            gestore.startUpdatingLocation()
        } else {
            attiva = false
            gestore.stopUpdatingLocation()
            gestore.allowsBackgroundLocationUpdates = false
            sessione?.invalidate()
            sessione = nil
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let ultima = locations.last else { return }
        Task { @MainActor in
            // arriva circa ogni secondo: per chiedere "Sei ancora a Termini?" ne basta una ogni tanto
            guard Date().timeIntervalSince(self.ultimaDetta) >= 15 else { return }
            self.ultimaDetta = Date()
            self.nuova?(ultima)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}

/** Con Palina tenuta sveglia da un viaggio, gli aggiornamenti delle schermate aspettano che torni davanti. */
@MainActor
enum Davanti {
    static func aspetta() async {
        while !Task.isCancelled, UIApplication.shared.applicationState == .background {
            try? await Task.sleep(nanoseconds: 3_000_000_000)
        }
    }
}
