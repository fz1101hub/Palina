import AVFoundation
import SwiftUI
import Vision
import VisionKit
import Motore

// "Inquadra la palina": la fotocamera legge il numero della fermata (nell'iPhone, con VisionKit) e
// il motore dice quale fermata e' (Inquadra.kt). Le immagini non si salvano.

struct InquadraVista: View {
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var navigazione: Navigazione
    @State private var letta: PalinaLetta?
    @State private var inquadratura: Inquadratura?
    /** Nil finche' non si sa se la fotocamera c'e' e si puo' usare. */
    @State private var disponibile: Bool?

    var body: some View {
        let testi = TestiInquadra.shared
        VStack(alignment: .leading, spacing: 12) {
            Text(testi.SPIEGAZIONE)
            if disponibile == true {
                ZStack {
                    LettoreTesti { guarda($0) }
                        .clipShape(RoundedRectangle(cornerRadius: 16))
                    // dove mettere il numero
                    RoundedRectangle(cornerRadius: 16).stroke(Tavolozza.oro, lineWidth: 3).frame(width: 240, height: 96).accessibilityHidden(true)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if disponibile == false {
                Text(AVCaptureDevice.authorizationStatus(for: .video) == .denied ? testi.PERMESSO : testi.NON_DISPONIBILE)
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("senza-fotocamera")
                if AVCaptureDevice.authorizationStatus(for: .video) == .denied {
                    Button(tx("Apri le impostazioni")) {
                        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                    }
                }
            }
            if let l = letta {
                VStack(alignment: .leading, spacing: 4) {
                    Text(testi.LONTANA).font(.footnote).foregroundStyle(.secondary)
                    Text(l.nome).font(.title3.bold())
                    Text(tx("Palina {0}", l.numero)).foregroundStyle(.secondary)
                    HStack(spacing: 20) {
                        Button(testi.APRI) { apri(l) }.bold()
                        Button(tx("No")) {
                            inquadratura?.ricomincia()
                            letta = nil
                        }
                        .foregroundStyle(.secondary)
                    }
                    .padding(.top, 4)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
                .accessibilityIdentifier("palina-letta")
            }
            Button(testi.SCRIVI) { navigazione.percorso = [.cercaPalina] }.accessibilityIdentifier("scrivi-numero")
            Text(testi.PRIVACY).font(.footnote).foregroundStyle(.secondary)
            if disponibile != true { Spacer() }
        }
        .padding(16)
        .background(Color(.systemGroupedBackground))
        .navigationTitle(testi.TITOLO)
        .navigationBarTitleDisplayMode(.inline)
        .accessibilityIdentifier("schermo-inquadra")
        .onAppear { posizione.avvia() }
        .task(id: archivio.versione) { inquadratura = archivio.orario.map { Inquadratura(orario: $0) } }
        .task {
            guard DataScannerViewController.isSupported else {
                disponibile = false
                return
            }
            // la domanda di iOS, la prima volta
            let si = await AVCaptureDevice.requestAccess(for: .video)
            disponibile = si && DataScannerViewController.isAvailable
        }
    }

    private func guarda(_ testi: [String]) {
        guard letta == nil, let i = inquadratura else { return }
        guard let l = i.guarda(testi: testi, lat: posizione.lat ?? .nan, lon: posizione.lon ?? .nan) else { return }
        if l.sicura { apri(l) } else { letta = l }
    }

    /** Indietro dalla fermata si torna alla Home, non alla fotocamera. */
    private func apri(_ l: PalinaLetta) { navigazione.percorso = [.fermata(l.fermataId)] }
}

/** La fotocamera di VisionKit: ogni mezzo secondo i testi (e i codici QR) che vede. */
private struct LettoreTesti: UIViewControllerRepresentable {
    let trovati: ([String]) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let c = DataScannerViewController(
            recognizedDataTypes: [.text(), .barcode(symbologies: [.qr])], qualityLevel: .balanced, recognizesMultipleItems: true,
            isHighFrameRateTrackingEnabled: false, isPinchToZoomEnabled: true, isGuidanceEnabled: false, isHighlightingEnabled: true
        )
        context.coordinator.segui(c)
        return c
    }

    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {
        context.coordinator.trovati = trovati
        if !controller.isScanning { try? controller.startScanning() }
    }

    static func dismantleUIViewController(_ controller: DataScannerViewController, coordinator: Coordinatore) {
        coordinator.ferma()
        controller.stopScanning()
    }

    func makeCoordinator() -> Coordinatore { Coordinatore(trovati: trovati) }

    @MainActor
    final class Coordinatore {
        var trovati: ([String]) -> Void
        private var lavori: [Task<Void, Never>] = []
        private var visti: [RecognizedItem] = []

        init(trovati: @escaping ([String]) -> Void) { self.trovati = trovati }

        func segui(_ c: DataScannerViewController) {
            lavori.append(Task { [weak self, weak c] in
                guard let elenco = c?.recognizedItems else { return }
                for await v in elenco { self?.visti = v }
            })
            // lo stesso numero va visto piu' volte: l'elenco invece arriva solo quando cambia
            lavori.append(Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(nanoseconds: 500_000_000)
                    guard let self else { return }
                    let testi: [String] = self.visti.compactMap { v in
                        switch v {
                        case .text(let t): return t.transcript
                        case .barcode(let b): return b.payloadStringValue
                        @unknown default: return nil
                        }
                    }
                    if !testi.isEmpty { self.trovati(testi) }
                }
            })
        }

        func ferma() {
            lavori.forEach { $0.cancel() }
            lavori = []
        }
    }
}
