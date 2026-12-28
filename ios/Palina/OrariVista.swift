import SwiftUI
import Motore

/*
 * Le righe con cui si sceglie a che ora, o quanto prima, arriva una notifica: uguali dappertutto,
 * come su Android (OrariScelte.kt). Le scelte e i testi sono del motore (OrariNotifiche.kt).
 */

/** Un'ora della giornata, in minuti dalla mezzanotte (a Roma). */
struct SceltaOra: View {
    let titolo: String
    let minuti: Int
    let cambia: (Int) -> Void

    var body: some View {
        DatePicker(titolo, selection: Binding(
            get: {
                var parti = Calendar.diRoma.dateComponents([.year, .month, .day], from: Date())
                parti.hour = minuti / 60
                parti.minute = minuti % 60
                return Calendar.diRoma.date(from: parti) ?? Date()
            },
            set: { data in
                let parti = Calendar.diRoma.dateComponents([.hour, .minute], from: data)
                cambia((parti.hour ?? 0) * 60 + (parti.minute ?? 0))
            }
        ), displayedComponents: .hourAndMinute)
        .labelsHidden()
        .environment(\.timeZone, Calendar.diRoma.timeZone)
        .environment(\.locale, Locale(identifier: Lingue.shared.attuale.codice))
    }
}

/** "A che ora: 18:00". */
struct RigaCheOra: View {
    let minuti: Int
    let codice: String
    let cambia: (Int) -> Void

    var body: some View {
        let titolo = TestiOrari.shared.A_CHE_ORA
        HStack {
            Text(titolo)
            Spacer()
            SceltaOra(titolo: titolo, minuti: minuti, cambia: cambia)
        }
        .accessibilityIdentifier(codice)
    }
}

/** L'ora di una voce di OrariNotifiche (l'abbonamento, la domenica ecologica). */
struct RigaOraNotifica: View {
    let voce: String
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        RigaCheOra(minuti: Int(servizi.orari.valore(voce: voce)), codice: "ora-" + voce) { servizi.impostaOrari(voce, Int32($0)) }
    }
}

/** "Quanto prima" di una voce di OrariNotifiche, con un menu. */
struct RigaAnticipoNotifica: View {
    let voce: String
    var titolo: String = TestiOrari.shared.QUANTO_PRIMA
    @ObservedObject private var servizi = Servizi.condivisi

    var body: some View {
        let valore = servizi.orari.valore(voce: voce)
        Picker(titolo, selection: Binding(get: { valore }, set: { servizi.impostaOrari(voce, $0) })) {
            ForEach(TestiOrari.shared.opzioni(voce: voce, adesso: valore), id: \.valore) { o in Text(o.testo).tag(o.valore) }
        }
        .tint(Tavolozza.accento)
        .accessibilityIdentifier("anticipo-" + voce)
    }
}
