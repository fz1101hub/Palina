import SwiftUI

/*
 * La Live Activity sulla schermata di blocco. Sta qui, e non nel widget, perche' l'app la disegna
 * nella prova che ne misura l'altezza (Palina/ProvaBlocco.swift).
 */

/** Il conto alla rovescia "4:32" (in oro se in tempo reale), o "ora" quando e' arrivato. */
struct Conto: View {
    let arrivo: Date
    let tempoReale: Bool
    /** "ora" nella lingua dell'app (lo scrive l'app, il widget non ha il motore). */
    let testoOra: String

    var body: some View {
        Group {
            // l'ora letta una volta: tra due letture l'intervallo potrebbe rovesciarsi
            let adesso = Date()
            if arrivo > adesso {
                Text(timerInterval: adesso...arrivo, countsDown: true)
            } else {
                Text(testoOra)
            }
        }
        .monospacedDigit()
        .multilineTextAlignment(.trailing)
        .foregroundStyle(tempoReale ? Color.oroPalina : Color.white)
    }
}

struct Linea: View {
    let nome: String
    let colore: Int64
    let grande: Bool

    var body: some View {
        Text(nome)
            .font(cifreDoto(grande ? 17 : 12))
            .foregroundStyle(.white)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .padding(.horizontal, grande ? 8 : 4)
            .padding(.vertical, grande ? 4 : 1)
            .background(Color(argb: colore), in: RoundedRectangle(cornerRadius: 5))
    }
}

/** I colori della tavola "Blocco" del disegno. */
private enum Blocco {
    static let fondo = Color(hex: 0x0E0B0B)
    static let bordo = Color(hex: 0x3A2E1A)
    static let nero = Color(hex: 0x050404)
    static let riga = Color(hex: 0x2B2323)
    static let tenue = Color(hex: 0xB9B1AB)
    static let chiaro = Color(hex: 0xE3D9CF)
    static let porpora = Color(hex: 0x862633)
    static let pulsante = Color(hex: 0x2A2424)
    static let inchiostro = Color(hex: 0x1C1A1A)
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

/** Le cifre a punti delle paline (Doto), anche nei widget. */
func cifreDoto(_ grandezza: CGFloat) -> Font { .custom("Doto-Black", size: grandezza) }

/** Un pulsante della Live Activity (come nel disegno): apre Palina con l'azione (palina://segui/...). */
private struct Pulsante: View {
    let testo: String
    let azione: AzioneSegui
    let pieno: Bool

    var body: some View {
        Link(destination: azione.url) {
            Text(testo)
                .font(.system(size: 14, weight: pieno ? .bold : .medium))
                .foregroundStyle(pieno ? Blocco.inchiostro : Color(hex: 0xF4EFEA))
                .lineLimit(1)
                .padding(.horizontal, pieno ? 15 : 13)
                .frame(height: 32)
                .background(pieno ? Color.oroPalina : Blocco.pulsante, in: Capsule())
        }
    }
}

/** La barra del disegno: avanza col tempo, i pallini delle fermate che mancano, il cerchio d'arrivo. */
private struct Barra: View {
    let inizio: Date
    let fine: Date
    let fermate: Int

    var body: some View {
        ProgressView(timerInterval: inizio...fine, countsDown: false) {
            EmptyView()
        } currentValueLabel: {
            EmptyView()
        }
        .progressViewStyle(.linear)
        .tint(.oroPalina)
        .padding(.trailing, 14)
        .overlay(alignment: .leading) {
            // le fermate che mancano, tra qui e l'arrivo
            if fermate > 0 {
                GeometryReader { g in
                    let n = min(fermate, 6)
                    ForEach(1...n, id: \.self) { i in
                        Circle()
                            .fill(Blocco.fondo)
                            .overlay(Circle().stroke(Color(hex: 0x8E8580), lineWidth: 2))
                            .frame(width: 9, height: 9)
                            .position(x: (g.size.width - 14) * CGFloat(i) / CGFloat(n + 1), y: g.size.height / 2)
                    }
                }
            }
        }
        .overlay(alignment: .trailing) {
            Circle()
                .strokeBorder(Color.oroPalina, lineWidth: 4)
                .background(Circle().fill(Blocco.fondo))
                .frame(width: 16, height: 16)
        }
        .frame(height: 18)
    }
}

/** Il numero della linea (Doto su porpora o sul colore della linea). */
private struct Numero: View {
    let nome: String
    let colore: Int64
    let grandezza: CGFloat
    let altezza: CGFloat

    var body: some View {
        Text(nome)
            .font(cifreDoto(grandezza))
            .foregroundStyle(.white)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            .padding(.horizontal, 5)
            .frame(minWidth: altezza * 1.4, minHeight: altezza, maxHeight: altezza)
            .background(Color(argb: colore), in: RoundedRectangle(cornerRadius: 7))
    }
}

/**
 * Sulla schermata di blocco: "Esci ora" con il conto alla rovescia nel riquadro, la barra con le
 * fermate e i pulsanti; a bordo la fascia d'oro "Scendi alla prossima". iOS taglia tutto quello
 * che supera [ALTEZZA] punti, e i pulsanti stanno in fondo: ogni passo mostra solo quello che ci
 * sta (la prova `-apri blocco` misura tutte le combinazioni).
 */
struct SchermataBlocco: View {
    static let ALTEZZA: CGFloat = 160

    let attributi: SeguiAttributi
    let stato: SeguiAttributi.ContentState
    let scaduto: Bool

    private var aBordo: Bool { stato.fase == "bordo" || stato.fase == "scendi" }
    private var conBarra: Bool { stato.fine.map { $0 > (stato.inizio ?? $0) } ?? false }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if stato.fase == "scendi" { fascia }
            VStack(alignment: .leading, spacing: 5) {
                if aBordo {
                    bordo
                } else {
                    attesa
                }
                if !pulsanti.isEmpty {
                    HStack(spacing: 8) {
                        Spacer(minLength: 0)
                        ForEach(pulsanti) { p in Pulsante(testo: p.testo, azione: p.azione, pieno: p.pieno) }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, aBordo ? 8 : 10)
            .padding(.bottom, aBordo ? 7 : 9)
        }
        .background(Blocco.fondo)
        .overlay(ContainerRelativeShape().strokeBorder(Blocco.bordo, lineWidth: 1))
    }

    private var fascia: some View {
        HStack(spacing: 12) {
            Image(systemName: "iphone.radiowaves.left.and.right")
                .font(.system(size: 22, weight: .semibold))
            VStack(alignment: .leading, spacing: 1) {
                Text(stato.titolo ?? "").font(.system(size: 20, weight: .black)).lineLimit(1).minimumScaleFactor(0.7)
                Text(scaduto ? attributi.testoScaduto : (stato.testo ?? "")).font(.system(size: 14, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8)
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(Blocco.inchiostro)
        .padding(.horizontal, 16)
        .padding(.vertical, 9)
        .background(Color.oroPalina)
    }

    /** Prima di salire: intestazione, "Esci ora" col testo, il riquadro dei minuti, la barra. */
    @ViewBuilder
    private var attesa: some View {
        // con la barra e i pulsanti la riga in fondo non ci sta: il dettaglio va accanto all'intestazione
        let rigaInFondo = pulsanti.isEmpty || !conBarra
        HStack(spacing: 7) {
            Image(systemName: "bus.fill")
                .font(.system(size: 10, weight: .bold))
                .foregroundStyle(Color.oroPalina)
                .frame(width: 17, height: 17)
                .background(Blocco.porpora, in: RoundedRectangle(cornerRadius: 5))
            Text(attributi.intestazione.isEmpty ? attributi.fermata : attributi.intestazione)
                .foregroundStyle(Blocco.tenue)
            if !rigaInFondo {
                Spacer(minLength: 6)
                Text(scaduto ? attributi.testoScaduto : (stato.dettaglio ?? stato.fonte))
                    .foregroundStyle(stato.tempoReale && !scaduto ? Color.oroPalina : Blocco.tenue)
                    .layoutPriority(1)
            }
        }
        .font(.system(size: 12.5))
        .lineLimit(1)
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(stato.titolo ?? ("→ " + attributi.capolinea))
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(stato.fase == "attesa" || stato.fase == "arrivo" || stato.fase == "scegli" ? Color.white : Color.oroPalina)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                Text(stato.testo ?? (attributi.fermata + " · " + stato.fonte))
                    .font(.system(size: 13))
                    .foregroundStyle(Blocco.chiaro)
                    .lineLimit(2)
                    .minimumScaleFactor(0.85)
            }
            Spacer(minLength: 0)
            if stato.fase != "scegli" {
                VStack(spacing: 0) {
                    Conto(arrivo: stato.arrivo, tempoReale: stato.tempoReale, testoOra: attributi.testoOra)
                        .font(cifreDoto(26))
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                    Text(stato.arrivo, style: .time)
                        .font(.system(size: 11.5))
                        .foregroundStyle(Color.oroPalina)
                }
                .frame(minWidth: 64)
                .padding(.vertical, 4)
                .padding(.horizontal, 6)
                .background(Blocco.nero, in: RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Blocco.riga, lineWidth: 1))
            }
        }
        if conBarra, let inizio = stato.inizio, let fine = stato.fine {
            Barra(inizio: inizio, fine: fine, fermate: stato.fermateMancanti ?? 0)
        }
        if rigaInFondo {
            HStack {
                Text(scaduto ? attributi.testoScaduto : (stato.dettaglio ?? stato.fonte))
                    .foregroundStyle(stato.tempoReale && !scaduto ? Color.oroPalina : Blocco.tenue)
                Spacer(minLength: 8)
                Text(attributi.fermata).foregroundStyle(Blocco.tenue)
            }
            .font(.system(size: 12))
            .lineLimit(1)
        }
    }

    /** A bordo: la linea e "Verso ...", la barra fino a dove scendi, le due fermate con le ore. */
    @ViewBuilder
    private var bordo: some View {
        HStack(spacing: 10) {
            Numero(nome: stato.linea ?? attributi.linea, colore: stato.colore ?? attributi.colore, grandezza: 16, altezza: 25)
            Text(stato.verso ?? attributi.capolinea).font(.system(size: 16, weight: .bold)).foregroundStyle(.white).lineLimit(1)
            Spacer(minLength: 4)
            Text(stato.arrivi ?? "").font(.system(size: 13.5)).foregroundStyle(Blocco.tenue).lineLimit(1)
        }
        // la fascia d'oro dice gia' dove scendere, e prende il posto del resto
        if stato.fase == "bordo" {
            if scaduto || stato.testo != nil {
                Text(scaduto ? attributi.testoScaduto : (stato.testo ?? ""))
                    .font(.system(size: 13)).foregroundStyle(scaduto ? Blocco.tenue : Blocco.chiaro).lineLimit(2).minimumScaleFactor(0.85)
            }
            if conBarra, let inizio = stato.inizio, let fine = stato.fine {
                Barra(inizio: inizio, fine: fine, fermate: 0)
            }
            HStack {
                Text(stato.daTesto ?? attributi.fermata)
                Spacer(minLength: 8)
                Text(stato.aTesto ?? "")
            }
            .font(.system(size: 12))
            .foregroundStyle(Blocco.tenue)
            .lineLimit(1)
        }
    }

    private struct DatiPulsante: Identifiable {
        let testo: String
        let azione: AzioneSegui
        let pieno: Bool
        var id: String { azione.rawValue }
    }

    /** I pulsanti del disegno: "Prendo il successivo" e "Sto uscendo"; a bordo "Fine viaggio" e "Apri". */
    private var pulsanti: [DatiPulsante] {
        var elenco: [DatiPulsante] = []
        if stato.mostraSuccessivo == true { elenco.append(DatiPulsante(testo: stato.testoSuccessivo ?? attributi.testoSuccessivo, azione: .successivo, pieno: false)) }
        if stato.mostraUscito == true { elenco.append(DatiPulsante(testo: attributi.testoUscito, azione: .uscito, pieno: true)) }
        if stato.mostraScegli == true { elenco.append(DatiPulsante(testo: attributi.testoScegli, azione: .scendi, pieno: true)) }
        if stato.mostraFine == true { elenco.append(DatiPulsante(testo: attributi.testoFine, azione: .fine, pieno: false)) }
        if aBordo, !attributi.testoApri.isEmpty { elenco.append(DatiPulsante(testo: attributi.testoApri, azione: .apri, pieno: true)) }
        return elenco
    }
}
