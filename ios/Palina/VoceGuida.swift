import AVFoundation
import SwiftUI
import Motore

/**
 * La guida a voce: legge le frasi del motore (GuidaVoce.kt) come un navigatore, abbassando la
 * musica mentre parla. Di solito solo con le cuffie. A schermo spento parla se il viaggio tiene
 * sveglia Palina (Veglia.swift).
 */
@MainActor
final class VoceGuida: NSObject, ObservableObject, AVSpeechSynthesizerDelegate {
    static let condivisa = VoceGuida()

    /** "spenta", "cuffie" (se non si sceglie niente) o "sempre". */
    @Published private(set) var scelta: String
    private let sintesi = AVSpeechSynthesizer()

    private override init() {
        scelta = ModoVoce.companion.da(codice: UserDefaults.standard.string(forKey: "voce_guida")).codice
        super.init()
        sintesi.delegate = self
        // la categoria audio la sceglie Palina, non la sintesi
        sintesi.usesApplicationAudioSession = true
    }

    func imposta(_ codice: String) {
        scelta = codice
        UserDefaults.standard.set(codice, forKey: "voce_guida")
        if codice == ModoVoce.spenta.codice { zitta() }
    }

    /** Dove esce il suono adesso: cuffie, auricolari o auto. */
    private var cuffie: Bool {
        let uscite: Set<AVAudioSession.Port> = [.headphones, .bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .usbAudio, .carAudio]
        return AVAudioSession.sharedInstance().currentRoute.outputs.contains { uscite.contains($0.portType) }
    }

    /** Dice la [frase], se la scelta e le cuffie lo permettono e non sta suonando la sveglia. */
    func diSeServe(_ frase: String) {
        guard Sveglia.condivisa.suona == nil, GuidaVoceKt.parlaAdesso(codice: scelta, cuffie: cuffie) else { return }
        di(frase)
    }

    func di(_ frase: String) {
        let audio = AVAudioSession.sharedInstance()
        do {
            try audio.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .interruptSpokenAudioAndMixWithOthers])
            try audio.setActive(true)
        } catch {
            // al telefono (o se iOS non lo permette) non si parla
            return
        }
        if sintesi.isSpeaking { sintesi.stopSpeaking(at: .immediate) }
        let u = AVSpeechUtterance(string: frase)
        u.voice = AVSpeechSynthesisVoice(language: Self.lingua)
        u.prefersAssistiveTechnologySettings = false
        sintesi.speak(u)
    }

    private static var lingua: String {
        switch Lingue.shared.attuale.codice {
        case "en": return "en-GB"
        case "fr": return "fr-FR"
        case "es": return "es-ES"
        case "de": return "de-DE"
        case "pt": return "pt-BR"
        default: return "it-IT"
        }
    }

    /** Toccato "Fine viaggio": si smette anche a meta' frase. */
    func zitta() {
        if sintesi.isSpeaking { sintesi.stopSpeaking(at: .immediate) }
    }

    /** La musica torna al suo volume; se suona la sveglia l'audio e' suo. */
    private func finita() {
        guard !sintesi.isSpeaking, Sveglia.condivisa.suona == nil else { return }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor in self.finita() }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        Task { @MainActor in self.finita() }
    }
}

/** Spenta, con le cuffie o sempre; [breve]: nel viaggio, senza la prova. */
struct SceltaVoceGuida: View {
    var breve = false
    @ObservedObject private var voce = VoceGuida.condivisa
    @ObservedObject private var veglia = Veglia.condivisa

    var body: some View {
        let testi = TestiGuidaVoce.shared
        VStack(alignment: .leading, spacing: 6) {
            Text(testi.TITOLO)
            Text(testi.SPIEGAZIONE).font(.footnote).foregroundStyle(.secondary)
            Picker(testi.TITOLO, selection: Binding(get: { voce.scelta }, set: { voce.imposta($0) })) {
                ForEach([ModoVoce.spenta, .cuffie, .sempre], id: \.codice) { m in Text(testi.etichetta(codice: m.codice)).tag(m.codice) }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .accessibilityIdentifier("scelta-voce")
        }
        .padding(.vertical, 2)
        if voce.scelta != ModoVoce.spenta.codice {
            if !veglia.accesa { Text(testi.SCHERMO_SPENTO).font(.footnote).foregroundStyle(Tavolozza.accento) }
            if !breve { Button(testi.PROVA) { voce.di(testi.PROVA_FRASE) }.accessibilityIdentifier("prova-voce") }
        }
    }
}
