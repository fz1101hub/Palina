import CoreLocation
import Foundation
import Motore

/** Dove sei, per le fermate vicine. */
@MainActor
final class Posizione: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published private(set) var lat: Double?
    @Published private(set) var lon: Double?
    @Published private(set) var negata = false
    /** Il permesso c'e'. */
    @Published private(set) var permessa = false
    /** Quando il telefono l'ha rilevata. */
    private(set) var rilevata: Date?
    /** In metri. */
    private(set) var precisione: Double = 5_000

    /** Dove sei, se rilevato da meno di 6 ore: con l'app sospesa resta in memoria quella di stamattina. */
    var recente: (lat: Double, lon: Double, rilevata: Date)? {
        guard let lat, let lon, let rilevata, abs(rilevata.timeIntervalSinceNow) < PosizioneRicordata.durata else { return nil }
        return (lat, lon, rilevata)
    }

    private let gestore = CLLocationManager()

    override init() {
        super.init()
        if let (lat, lon) = Prova.posizione {
            self.lat = lat
            self.lon = lon
            rilevata = Date()
            precisione = 10
            permessa = true
            return
        }
        permessa = gestore.authorizationStatus == .authorizedWhenInUse || gestore.authorizationStatus == .authorizedAlways
        gestore.delegate = self
        gestore.desiredAccuracy = kCLLocationAccuracyNearestTenMeters
        gestore.distanceFilter = 25
    }

    /** [chiesta]: l'ha toccata chi usa l'app. Nel primo avvio la domanda di iOS arriva solo cosi', al suo passo. */
    func avvia(chiesta: Bool = false) {
        guard Prova.posizione == nil else { return }
        switch gestore.authorizationStatus {
        case .notDetermined: if chiesta || !AllApertura.primaVolta { gestore.requestWhenInUseAuthorization() }
        case .denied, .restricted: negata = true
        default: gestore.startUpdatingLocation()
        }
    }

    /** Tornando in Palina: una posizione di adesso anche se non ci si e' mossi (il telefono da solo avvisa ogni 25 metri). */
    func rinnova() {
        guard Prova.posizione == nil, gestore.authorizationStatus == .authorizedWhenInUse || gestore.authorizationStatus == .authorizedAlways else { return }
        gestore.stopUpdatingLocation()
        gestore.startUpdatingLocation()
    }

    /** Dove sei adesso, con precisione da casa (entro 150 metri); nil se in qualche secondo non si sa. */
    func adesso() async -> (lat: Double, lon: Double)? {
        rinnova()
        for giro in 0..<17 {
            if let lat, let lon, let rilevata, abs(rilevata.timeIntervalSinceNow) < 60 || Prova.posizione != nil, precisione <= 150 { return (lat, lon) }
            if negata || giro == 16 { return nil }
            try? await Task.sleep(nanoseconds: 500_000_000)
        }
        return nil
    }

    /** [luogo] con le coordinate: "La mia posizione" diventa dove si e' adesso; nil se non si sa. */
    func risolvi(_ luogo: Luogo) async -> Luogo? {
        guard luogo.tipo == .posizione else { return luogo }
        avvia()
        var qui = await adesso()
        if qui == nil { qui = recente.map { ($0.lat, $0.lon) } }
        guard let qui else { return nil }
        return Luogo(nome: luogo.nome, dettaglio: luogo.dettaglio, lat: qui.lat, lon: qui.lon, tipo: .posizione)
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let stato = manager.authorizationStatus
        Task { @MainActor in
            self.negata = stato == .denied || stato == .restricted
            self.permessa = stato == .authorizedWhenInUse || stato == .authorizedAlways
            if stato == .authorizedWhenInUse || stato == .authorizedAlways { self.gestore.startUpdatingLocation() }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let ultima = locations.last else { return }
        Task { @MainActor in
            self.rilevata = ultima.timestamp
            self.precisione = ultima.horizontalAccuracy >= 0 ? ultima.horizontalAccuracy : 5_000
            self.lat = ultima.coordinate.latitude
            self.lon = ultima.coordinate.longitude
            Servizi.condivisi.posizioneNuova(ultima)
            ArrivoVivo.condiviso.posizione(ultima)
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {}
}
