import MapKit
import SwiftUI
import Motore

/** La ricerca dei tragitti: resta viva passando dall'elenco al dettaglio e alla scelta dei luoghi. */
@MainActor
final class Tragitti: ObservableObject {
    @Published private(set) var stato: StatoTragitti?
    /** In attesa della posizione per partire (o arrivare) da "La mia posizione". */
    @Published private(set) var aspettoPosizione = false
    @Published private(set) var inCorso = false
    @Published private(set) var caricandoAltri = false
    private(set) var motore: MotoreTragitti?
    private var orario: Orario?
    private let memoria = UserDefaults.standard

    /** "Evita una linea" o una fermata (o "Usa di nuovo" se e' gia' evitata): vale 24 ore, solo su questo iPhone. */
    func evita(_ linea: LineaEvitata) {
        guard let motore else { return }
        motore.evita(linea: linea)
        memoria.set(motore.testoLineeEvitate(), forKey: "tragitti_linee_evitate")
        // i widget dei tragitti salvati si rifanno senza (o di nuovo con) quella linea
        DatiWidgetIphone.condiviso.chiedi(forza: true)
        aggiorna()
    }

    /** Il piano B di un tragitto salvato: lo sceglie, senza la linea ferma (che torna da sola dopo tre ore). */
    func pianoB(_ t: TragittoSalvato, evitate: [LineaEvitata]) {
        guard let motore else { return }
        motore.applicaPianoB(evitate: evitate)
        memoria.set(motore.testoLineeEvitate(), forKey: "tragitti_linee_evitate")
        DatiWidgetIphone.condiviso.chiedi(forza: true)
        scegliSalvato(t)
    }

    /** Senza gradini: percorsi e mezzi per sedia a rotelle (o passeggino); si salva. */
    func impostaSenzaGradini(_ si: Bool) {
        motore?.impostaSenzaGradini(si: si)
        OpzioniTragitti.shared.senzaGradini = si
        memoria.set(si, forKey: "tragitti_senza_gradini")
        aggiorna()
        Sincronia.condivisa.cambiati()
    }

    /** Con l'orario aperto (o con quello nuovo, dopo un aggiornamento). */
    func prepara(orario: Orario) {
        guard self.orario !== orario else { return }
        self.orario = orario
        // un orario scaricato con Palina aperta: partenza, arrivo e risultati restano
        if let motore { motore.cambiaOrario(nuovo: orario) } else { motore = MotoreTragitti(orario: orario) }
        aggiorna()
    }

    func aggiorna() { stato = motore?.stato() }

    func versoFermata(_ id: String) {
        motore?.versoFermata(fermataId: id)
        aggiorna()
    }

    func scegli(_ luogo: Luogo, campo: String) {
        guard let motore else { return }
        memoria.set(motore.ricorda(salvati: memoria.string(forKey: "luoghi_recenti") ?? "", luogo: luogo), forKey: "luoghi_recenti")
        if campo == "da" { motore.scegliDa(luogo: luogo) } else { motore.scegliA(luogo: luogo) }
        aggiorna()
        Sincronia.condivisa.cambiati()
    }

    /** Un posto scelto per un'altra cosa (il volo, "Dove ci vediamo"): resta tra i recenti. */
    func ricorda(_ luogo: Luogo) {
        guard let motore, luogo.tipo != .posizione else { return }
        memoria.set(motore.ricorda(salvati: memoria.string(forKey: "luoghi_recenti") ?? "", luogo: luogo), forKey: "luoghi_recenti")
        Sincronia.condivisa.cambiati()
    }

    var recenti: [Luogo] { motore?.recenti(salvati: memoria.string(forKey: "luoghi_recenti") ?? "") ?? [] }

    /** "Passa per...": una sosta lungo il tragitto ([minuti] nil: quelli di prima, o un quarto d'ora). */
    func impostaSosta(_ luogo: Luogo, minuti: Int32?) {
        guard let motore else { return }
        memoria.set(motore.ricorda(salvati: memoria.string(forKey: "luoghi_recenti") ?? "", luogo: luogo), forKey: "luoghi_recenti")
        motore.impostaSosta(luogo: luogo, minuti: minuti ?? stato?.sosta?.minuti ?? 15)
        aggiorna()
    }

    func togliSosta() { motore?.togliSosta(); aggiorna() }

    /** Partenza, arrivo e ora insieme (dal volo, dal parcheggio, da "Dove ci vediamo"); senza ora: adesso. */
    func imposta(da: Luogo, a: Luogo, parte: Int64? = nil, arriva: Int64? = nil) {
        guard let motore else { return }
        motore.togliSosta()
        motore.scegliDa(luogo: da)
        motore.scegliA(luogo: a)
        if let arriva { motore.arriva(istante: arriva) } else if let parte { motore.parti(istante: parte) } else { motore.adesso() }
        aggiorna()
    }

    /** Dall'ultimo mezzo per casa o da un appuntamento: da qui fin li', per l'ora detta. */
    func vai(_ richiesta: RichiestaVai) { motore?.vai(richiesta: richiesta); aggiorna() }

    func inverti() { motore?.inverti(); aggiorna() }
    func adesso() { motore?.adesso(); aggiorna() }
    func parti(_ data: Date) { motore?.parti(istante: Int64(data.timeIntervalSince1970 * 1000)); aggiorna() }
    func arriva(_ data: Date) { motore?.arriva(istante: Int64(data.timeIntervalSince1970 * 1000)); aggiorna() }

    /** Cerca se e' cambiato qualcosa o se i risultati hanno piu' di due minuti. */
    func cercaSeServe(posizione: Posizione) async {
        guard let motore, motore.serveRicerca(posizioneNota: posizione.lat != nil) else {
            // (cambiata la partenza mentre si aspettava la posizione, con i risultati ancora buoni)
            aspettoPosizione = false
            return
        }
        await cerca(posizione: posizione)
    }

    func cerca(posizione: Posizione) async {
        guard let motore else { return }
        if motore.servePosizione(), posizione.lat == nil, !posizione.negata {
            // la posizione arriva tra poco: la ricerca riparte quando c'e' (da [chiave]); se dopo
            // 10 secondi non c'e' ancora si va avanti, e il motore dice che manca la posizione
            aspettoPosizione = true
            for _ in 0..<20 where posizione.lat == nil && !posizione.negata {
                try? await Task.sleep(nanoseconds: 500_000_000)
                if Task.isCancelled {
                    aspettoPosizione = false
                    return
                }
            }
        }
        aspettoPosizione = false
        inCorso = true
        let nuovo = try? await motore.cerca(lat: posizione.lat ?? .nan, lon: posizione.lon ?? .nan)
        inCorso = false
        stato = nuovo ?? motore.stato()
        if let nuovo, !nuovo.riprova, !nuovo.carte.isEmpty { Servizi.condivisi.registraRicerca() }
        // dopo i risultati: i mezzi che sono l'ultima o la penultima corsa
        if let conUltime = try? await motore.ultimeCorse() { stato = conUltime }
    }

    /** Parte e arriva come il tragitto salvato [t] (o al contrario, per il ritorno). */
    func scegliSalvato(_ t: TragittoSalvato) {
        motore?.scegliSalvato(t: t)
        aggiorna()
    }

    func scegliRitorno(_ t: TragittoSalvato) {
        guard let ritorno = TragittiSalvatiKt.tragittoDiRitorno(t: t) else { return }
        motore?.scegliTragitto(partenza: ritorno.first!, arrivo: ritorno.second!)
        aggiorna()
    }

    /** L'ordine dei risultati: "" (prima le partenze), "cambi", "piedi". */
    func ordina(_ ordine: String) {
        motore?.ordina(ordine: ordine)
        aggiorna()
    }

    /** "Prima o dopo?": la chiave cambia quando la risposta non vale piu'. */
    var chiaveQuando: String { motore?.chiaveQuando() ?? "" }

    func quandoPartire() async -> EsitoQuandoPartire {
        (try? await motore?.quandoPartire()) ?? EsitoQuandoPartire(risposta: "", partenze: [], errore: TestiQuandoPartire.shared.NIENTE)
    }

    func altri(dopo: Bool) async {
        guard let motore, !caricandoAltri else { return }
        caricandoAltri = true
        let nuovo = try? await motore.altri(dopo: dopo)
        caricandoAltri = false
        stato = nuovo ?? motore.stato()
        if let conUltime = try? await motore.ultimeCorse() { stato = conUltime }
    }
}

/** I campi Da e A, quando partire e i tragitti trovati. */
struct TragittiVista: View {
    @EnvironmentObject private var archivio: Archivio
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var navigazione: Navigazione
    @State private var sceltaOrario: Bool? = nil
    @State private var nomeDaSalvare: String? = nil
    @EnvironmentObject private var salvati: Salvati

    var body: some View {
        List {
            if let stato = tragitti.stato {
                Section {
                    ModuloLuoghi(stato: stato)
                }
                Section {
                    SceltaQuando(stato: stato, scegli: { arrivo in
                        if let arrivo { sceltaOrario = arrivo } else { tragitti.adesso() }
                    })
                    .listRowInsets(EdgeInsets(top: 8, leading: 12, bottom: 8, trailing: 12))
                    .listRowBackground(Color.clear)
                    // senza scale, con mezzi accessibili: resta scelto
                    Toggle(isOn: Binding(get: { stato.senzaGradini }, set: { tragitti.impostaSenzaGradini($0) })) {
                        Label(tx("Senza gradini"), systemImage: "figure.roll")
                    }
                    .tint(Tavolozza.oro)
                    .accessibilityIdentifier("senza-gradini")
                    sosta(stato)
                    // in macchina fino a un parcheggio di scambio, poi coi mezzi: gli stessi posti e la stessa ora
                    if stato.da != nil, stato.a != nil {
                        Button {
                            SceltaAuto.condivisa.apri(stato)
                            navigazione.percorso.append(.auto)
                        } label: {
                            Label(TestiAuto.shared.TITOLO, systemImage: "car")
                        }
                        .accessibilityIdentifier("auto-metro")
                    }
                    lineeEvitate(stato)
                }
                if tragitti.motore?.servePosizione() == true && posizione.negata {
                    Section {
                        Text(TragittiKt.avvisoPermessoTragitti(negatoPerSempre: true)).foregroundStyle(Tavolozza.accento)
                        Button(tx("Apri le impostazioni")) {
                            if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                        }
                    }
                }
                risultati(stato)
            } else {
                HStack { ProgressView(); Text(tx("Apro l'orario…")).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(tx("Tragitto"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if let da = tragitti.stato?.da, let a = tragitti.stato?.a {
                    let salvato = salvati.salvato(da: da, a: a)
                    Button {
                        if let salvato { salvati.rimuovi(salvato.id) } else { nomeDaSalvare = TragittiSalvatiKt.nomeTragittoSalvato(partenza: da, arrivo: a) }
                    } label: {
                        Image(systemName: salvato != nil ? "star.fill" : "star")
                    }
                    .accessibilityLabel(salvato != nil ? tx("Togli dai tragitti salvati") : tx("Salva il tragitto"))
                    .accessibilityIdentifier("salva-tragitto")
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    Task { await tragitti.cerca(posizione: posizione) }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .accessibilityLabel(tx("Calcola di nuovo"))
                .disabled(tragitti.stato?.a == nil)
            }
        }
        .alert(tx("Salva il tragitto"), isPresented: Binding(get: { nomeDaSalvare != nil }, set: { if !$0 { nomeDaSalvare = nil } })) {
            TextField(tx("Nome"), text: Binding(get: { nomeDaSalvare ?? "" }, set: { nomeDaSalvare = String($0.prefix(40)) }))
            Button(tx("Salva")) {
                if let da = tragitti.stato?.da, let a = tragitti.stato?.a { salvati.salva(da: da, a: a, nome: nomeDaSalvare ?? "") }
                nomeDaSalvare = nil
            }
            Button(tx("Annulla"), role: .cancel) { nomeDaSalvare = nil }
        } message: {
            Text(tx("Lo ritrovi in Home con «esci tra», nel widget e tenendo premuta l'icona di Palina."))
        }
        .onAppear {
            if let orario = archivio.orario { tragitti.prepara(orario: orario) }
            posizione.avvia()
        }
        .task(id: chiave) {
            await tragitti.cercaSeServe(posizione: posizione)
            if Prova.apriPrimoTragitto, tragitti.stato?.carte.isEmpty == false, navigazione.percorso.last == .tragitti {
                navigazione.percorso.append(.dettaglioTragitto(0))
            }
            if Prova.auto, let stato = tragitti.stato, stato.a != nil, navigazione.percorso.last == .tragitti {
                SceltaAuto.condivisa.apri(stato)
                navigazione.percorso.append(.auto)
            }
        }
        // "Parti tra 4 min" segue l'ora anche restando su questa schermata
        .task {
            while !Task.isCancelled {
                await Davanti.aspetta()
                try? await Task.sleep(nanoseconds: 20_000_000_000)
                if !tragitti.inCorso { tragitti.aggiorna() }
            }
        }
        .sheet(item: Binding(
            get: { sceltaOrario.map { OrarioDaScegliere(arrivo: $0) } },
            set: { sceltaOrario = $0?.arrivo }
        )) { scelta in
            DialogoOrario(arrivo: scelta.arrivo, iniziale: Date(timeIntervalSince1970: Double(tragitti.stato?.istante ?? 0) / 1000)) { data in
                if scelta.arrivo { tragitti.arriva(data) } else { tragitti.parti(data) }
                sceltaOrario = nil
            }
            .presentationDetents([.medium])
        }
    }

    /** "Passa per...": senza sosta apre la scelta del posto; con la sosta quanto fermarsi, e per toglierla. */
    @ViewBuilder
    private func sosta(_ stato: StatoTragitti) -> some View {
        if let scelta = stato.sosta, let etichetta = stato.etichettaSosta {
            HStack {
                Menu {
                    Section(TestiSosta.shared.DURATA) {
                        ForEach(SosteKt.minutiSosta().map { Int32(truncating: $0) }, id: \.self) { m in
                            Button(TestiSosta.shared.minuti(m: m)) { tragitti.impostaSosta(scelta.luogo, minuti: m) }
                        }
                    }
                } label: {
                    Label(etichetta, systemImage: "mappin.circle").multilineTextAlignment(.leading)
                }
                Spacer()
                Button { tragitti.togliSosta() } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                    .buttonStyle(.borderless)
                    .accessibilityLabel(TestiSosta.shared.TOGLI)
            }
            .accessibilityIdentifier("passa-per")
        } else {
            NavigationLink(value: Destinazione.luogo(campo: "sosta", testo: "")) {
                Label(TestiSosta.shared.AGGIUNGI, systemImage: "mappin.circle")
            }
            .accessibilityIdentifier("passa-per")
        }
    }

    /** Le linee e le fermate evitate (tocca per usarle di nuovo) e "Evita" con quelle dei risultati. */
    @ViewBuilder
    private func lineeEvitate(_ stato: StatoTragitti) -> some View {
        ForEach(stato.evitate, id: \.chiave) { l in
            Button {
                tragitti.evita(l)
            } label: {
                HStack {
                    Label(l.etichetta, systemImage: "nosign")
                    Spacer()
                    Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary)
                }
            }
            .foregroundStyle(.primary)
            .accessibilityLabel(TestiLineeEvitate.shared.togli(nome: l.nome))
            .accessibilityIdentifier("linea-evitata")
        }
        if !stato.daEvitare.isEmpty || !stato.fermateDaEvitare.isEmpty {
            Menu {
                if !stato.daEvitare.isEmpty {
                    Section(TestiLineeEvitate.shared.LINEE) {
                        ForEach(stato.daEvitare, id: \.chiave) { l in
                            Button(l.nome) { tragitti.evita(l) }
                        }
                    }
                }
                if !stato.fermateDaEvitare.isEmpty {
                    Section(TestiLineeEvitate.shared.FERMATE) {
                        ForEach(stato.fermateDaEvitare, id: \.chiave) { f in
                            Button(f.nomeNelMenu) { tragitti.evita(f) }
                        }
                    }
                }
            } label: {
                Label(TestiLineeEvitate.shared.EVITA, systemImage: "arrow.triangle.branch")
            }
            .accessibilityIdentifier("evita-linea")
        }
        if !stato.evitate.isEmpty {
            Text(TestiLineeEvitate.shared.SPIEGAZIONE).font(.footnote).foregroundStyle(.secondary)
        }
    }

    /** Ricerca di nuovo quando cambiano luoghi, orario, linee evitate o arriva la posizione. */
    private var chiave: String {
        guard let s = tragitti.stato else { return "" }
        let evitate = s.evitate.map { $0.chiave }.joined(separator: ",")
        return "\(s.da?.inRigaSwift ?? "")#\(s.a?.inRigaSwift ?? "")#\(s.quando)#\(s.quando == 0 ? 0 : s.istante)#\(posizione.lat != nil)#\(s.senzaGradini)#\(evitate)#\(s.etichettaSosta ?? "")#\(s.sosta?.luogo.inRigaSwift ?? "")"
    }

    @ViewBuilder
    private func risultati(_ stato: StatoTragitti) -> some View {
        if tragitti.aspettoPosizione {
            HStack { ProgressView(); Text(tx("Cerco dove sei…")).foregroundStyle(.secondary) }
        } else if tragitti.inCorso || stato.inCorso {
            HStack(spacing: 12) { ProgressView(); Text(tx("Calcolo i tragitti…")).foregroundStyle(.secondary) }
        } else {
            // lo sciopero nel giorno del viaggio; linee e fermate sospese secondo gli avvisi: "Evitala" ricalcola senza
            if stato.sciopero != nil || !stato.interruzioni.isEmpty {
                Section {
                    if let s = stato.sciopero {
                        HStack(alignment: .center, spacing: 10) {
                            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Tavolozza.accento)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.titolo).font(.body.weight(.semibold))
                                if !s.dettaglio.isEmpty {
                                    Text(s.dettaglio).font(.footnote).foregroundStyle(.secondary).lineLimit(4)
                                }
                            }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(s.perVoce)
                        .accessibilityIdentifier("sciopero-tragitti")
                    }
                    ForEach(stato.interruzioni, id: \.evitata.chiave) { i in
                        HStack(alignment: .center, spacing: 10) {
                            Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Tavolozza.accento)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(i.titolo).font(.body.weight(.semibold))
                                if !i.dettaglio.isEmpty {
                                    Text(i.dettaglio).font(.footnote).foregroundStyle(.secondary).lineLimit(3)
                                }
                            }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(i.perVoce)
                            Spacer(minLength: 4)
                            Button(TestiInterruzioni.shared.EVITALA) { tragitti.evita(i.evitata) }
                                .buttonStyle(.borderedProminent)
                                .tint(Tavolozza.oro)
                                .foregroundStyle(Tavolozza.inchiostro)
                                .accessibilityIdentifier("evita-interruzione")
                        }
                        .accessibilityIdentifier("interruzione")
                    }
                }
            }
            // senza rete, pioggia: come sono stati calcolati e ordinati
            if !stato.note.isEmpty {
                Section {
                    ForEach(stato.note, id: \.self) { Text($0).font(.footnote) }
                }
                .listRowBackground(Tavolozza.oro.opacity(0.14))
                .accessibilityIdentifier("nota-tragitti")
            }
            if let messaggio = stato.messaggio {
                Section {
                    Text(messaggio).foregroundStyle(stato.riprova ? Tavolozza.accento : .secondary)
                    if stato.riprova {
                        Button(tx("Riprova")) { Task { await tragitti.cerca(posizione: posizione) } }
                    }
                    if stato.conTaxi {
                        NavigationLink(TestiPunti.shared.TAXI_VICINO, value: Destinazione.taxi).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("taxi-vicino")
                    }
                }
            }
            if stato.prima {
                Button(tx("Partenze precedenti")) { Task { await tragitti.altri(dopo: false) } }
                    .disabled(tragitti.caricandoAltri)
            }
            if stato.carte.count > 1 {
                Picker(tx("Ordine"), selection: Binding(get: { stato.ordine }, set: { tragitti.ordina($0) })) {
                    ForEach(stato.ordini.indices, id: \.self) { i in
                        Text(stato.nomiOrdini[i]).tag(stato.ordini[i])
                    }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .accessibilityIdentifier("ordine")
            }
            // quanto cambia partendo un po' prima o un po' dopo (non con un'ora di arrivo o una sosta)
            if !stato.carte.isEmpty, stato.quando != 2, stato.sosta == nil { PannelloQuandoPartire() }
            if !stato.carte.isEmpty {
                Section {
                    ForEach(Array(stato.carte.enumerated()), id: \.offset) { i, carta in
                        NavigationLink(value: Destinazione.dettaglioTragitto(i)) { CartaTragittoVista(carta: carta) }
                            .accessibilityIdentifier("tragitto")
                    }
                }
            }
            if stato.dopo {
                Button(tragitti.caricandoAltri ? tx("Cerco…") : tx("Partenze successive")) { Task { await tragitti.altri(dopo: true) } }
                    .disabled(tragitti.caricandoAltri)
            }
            if let aPiedi = stato.aPiedi {
                Section {
                    NavigationLink(value: Destinazione.dettaglioTragitto(-1)) {
                        HStack(spacing: 12) {
                            Image(systemName: "figure.walk").font(.title3).foregroundStyle(.secondary)
                            VStack(alignment: .leading) {
                                Text(aPiedi.orari).font(.body.weight(.semibold))
                                if !aPiedi.cambiEPiedi.isEmpty {
                                    Text(aPiedi.cambiEPiedi).font(.footnote).foregroundStyle(.secondary)
                                }
                            }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(aPiedi.perVoce)
                    }
                }
            }
            if let calcolato = stato.calcolato {
                Text(calcolato).font(.footnote).foregroundStyle(.secondary)
            }
            if !stato.carte.isEmpty || stato.aPiedi != nil {
                Attribuzione()
            }
        }
    }
}

private struct OrarioDaScegliere: Identifiable {
    let arrivo: Bool
    var id: Bool { arrivo }
}

extension Luogo {
    /** Il luogo su una riga (per riconoscere un cambio di partenza o arrivo). */
    var inRigaSwift: String { "\(tipo.name)|\(lat)|\(lon)|\(nome)" }
}

/** Da e A, con il pulsante per scambiarli. */
private struct ModuloLuoghi: View {
    let stato: StatoTragitti
    @EnvironmentObject private var tragitti: Tragitti

    var body: some View {
        HStack {
            VStack(spacing: 0) {
                NavigationLink(value: Destinazione.luogo(campo: "da", testo: "")) {
                    CampoLuogo(etichetta: tx("Da§partenza"), luogo: stato.da, vuoto: tx("Scegli la partenza"), partenza: true)
                }
                .accessibilityIdentifier("campo-da")
                Divider().padding(.leading, 30)
                NavigationLink(value: Destinazione.luogo(campo: "a", testo: "")) {
                    CampoLuogo(etichetta: tx("A§arrivo"), luogo: stato.a, vuoto: tx("Dove vuoi andare?"), partenza: false)
                }
                .accessibilityIdentifier("campo-a")
            }
            Button {
                tragitti.inverti()
            } label: {
                Image(systemName: "arrow.up.arrow.down").font(.title3.bold()).foregroundStyle(Tavolozza.accento)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(tx("Scambia partenza e arrivo"))
        }
    }
}

private struct CampoLuogo: View {
    let etichetta: String
    let luogo: Luogo?
    let vuoto: String
    let partenza: Bool

    var body: some View {
        HStack(spacing: 14) {
            PallinoTappa(partenza: partenza)
            VStack(alignment: .leading, spacing: 1) {
                Text(etichetta).font(.caption).foregroundStyle(.secondary)
                Text(luogo?.nome ?? vuoto)
                    .font(luogo == nil ? .body : .body.weight(.semibold))
                    .foregroundStyle(luogo == nil ? .secondary : .primary)
                    .lineLimit(1)
                if let dettaglio = luogo?.dettaglio, !dettaglio.isEmpty {
                    Text(dettaglio).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 8)
        .contentShape(Rectangle())
    }
}

/** Cerchio bianco bordato di porpora per la partenza, pieno d'oro per l'arrivo. */
struct PallinoTappa: View {
    let partenza: Bool
    var lato: CGFloat = 16

    var body: some View {
        Circle()
            .fill(partenza ? Color.white : Tavolozza.oro)
            .overlay(Circle().stroke(partenza ? Tavolozza.porpora : Tavolozza.inchiostro, lineWidth: 3))
            .frame(width: lato, height: lato)
    }
}

/** Adesso / Parti alle… / Arriva entro… */
private struct SceltaQuando: View {
    let stato: StatoTragitti
    let scegli: (Bool?) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                chip(tx("Adesso"), scelto: stato.quando == 0) { scegli(nil) }
                chip(stato.etichettaParti, scelto: stato.quando == 1) { scegli(false) }
                chip(stato.etichettaArriva, scelto: stato.quando == 2) { scegli(true) }
            }
        }
    }

    private func chip(_ testo: String, scelto: Bool, azione: @escaping () -> Void) -> some View {
        Button(action: azione) {
            Text(testo)
                .font(.subheadline.weight(scelto ? .semibold : .regular))
                .foregroundStyle(scelto ? Tavolozza.inchiostro : .primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(scelto ? Tavolozza.oro : Color(.secondarySystemGroupedBackground), in: Capsule())
                .overlay(Capsule().stroke(Color(.separator), lineWidth: scelto ? 0 : 0.5))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(scelto ? .isSelected : [])
    }
}

/** Oggi o domani e l'ora, per partire o arrivare. */
struct DialogoOrario: View {
    let arrivo: Bool
    let conferma: (Date) -> Void
    @Environment(\.dismiss) private var chiudi
    @State private var ora: Date
    @State private var domani: Bool

    /** Gli orari sono di Roma, anche con l'iPhone impostato su un altro fuso. */
    private static let calendarioRoma: Calendar = .diRoma

    init(arrivo: Bool, iniziale: Date, conferma: @escaping (Date) -> Void) {
        self.arrivo = arrivo
        self.conferma = conferma
        let inizio = iniziale < Date().addingTimeInterval(-60) ? Date() : iniziale
        _ora = State(initialValue: inizio)
        _domani = State(initialValue: Self.calendarioRoma.isDateInTomorrow(inizio))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                Picker(tx("Giorno"), selection: $domani) {
                    Text(tx("Oggi")).tag(false)
                    Text(tx("Domani")).tag(true)
                }
                .pickerStyle(.segmented)
                DatePicker(tx("Ora"), selection: $ora, displayedComponents: .hourAndMinute)
                    .datePickerStyle(.wheel)
                    .labelsHidden()
                    .environment(\.locale, Locale(identifier: Lingue.shared.attuale.codice))
                    .environment(\.timeZone, Self.calendarioRoma.timeZone)
                Spacer()
            }
            .padding()
            .navigationTitle(arrivo ? tx("Vuoi arrivare entro le…") : tx("Vuoi partire alle…"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(tx("Annulla")) { chiudi() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(tx("Conferma")) {
                        let calendario = Self.calendarioRoma
                        let parti = calendario.dateComponents([.hour, .minute], from: ora)
                        let giorno = calendario.date(byAdding: .day, value: domani ? 1 : 0, to: calendario.startOfDay(for: Date())) ?? Date()
                        let scelta = calendario.date(bySettingHour: parti.hour ?? 0, minute: parti.minute ?? 0, second: 0, of: giorno) ?? Date()
                        conferma(scelta)
                    }
                    .bold()
                }
            }
        }
    }
}

/** Una carta nell'elenco: orari, durata, la sequenza dei mezzi, il primo mezzo, cambi e tempo reale. */
struct CartaTragittoVista: View {
    let carta: CartaTragitto

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            // ultima o penultima corsa della giornata: in cima, perche' cambia la scelta
            if let ultima = carta.ultimaCorsa {
                Text(ultima.uppercased())
                    .font(.system(size: 11, weight: .bold))
                    .tracking(1)
                    .foregroundStyle(Tavolozza.accento)
                    .accessibilityIdentifier("ultima-corsa")
            }
            HStack {
                Text(carta.orari).font(.title3.bold()).monospacedDigit()
                Spacer()
                Text(carta.durata).font(.title3.bold())
            }
            if let parti = carta.partiTra {
                Text(parti).font(.subheadline.bold()).foregroundStyle(Tavolozza.accento)
            }
            SequenzaPezzi(pezzi: carta.pezzi)
            if let sosta = carta.sosta { Text(sosta).font(.footnote.bold()).foregroundStyle(Tavolozza.accento) }
            if let cambio = carta.cambio {
                Label(cambio, systemImage: "exclamationmark.triangle.fill").font(carta.cambioARischio ? .footnote.bold() : .footnote).foregroundStyle(Tavolozza.accento)
            }
            if let condivisione = carta.condivisione {
                Text("🛴 " + condivisione).font(.footnote).foregroundStyle(Tavolozza.accento)
            }
            if let primo = carta.primoMezzo {
                Text(primo).font(.subheadline).lineLimit(2)
            }
            HStack {
                Text(carta.cambiEPiedi).font(.footnote).foregroundStyle(.secondary)
                Spacer()
                if carta.soppressa {
                    Text(tx("Corsa soppressa")).font(.footnote.bold()).foregroundStyle(Tavolozza.accento)
                } else if carta.tempoReale {
                    Label(tx("tempo reale"), systemImage: "dot.radiowaves.up.forward")
                        .font(.caption).foregroundStyle(Tavolozza.accento)
                } else {
                    Text(tx("da orario")).font(.caption).foregroundStyle(.secondary)
                }
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(carta.perVoce)
    }
}

/** [a piedi 5] › [714] › [Metro B] */
struct SequenzaPezzi: View {
    let pezzi: [PezzoTragitto]

    var body: some View {
        DisposizioneACapo(spazio: 4) {
            ForEach(Array(pezzi.enumerated()), id: \.offset) { i, pezzo in
                if i > 0 { Text("›").font(.subheadline.bold()).foregroundStyle(.secondary) }
                if pezzo.aPiedi {
                    HStack(spacing: 1) {
                        Image(systemName: "figure.walk").font(.footnote)
                        Text(pezzo.testo).font(.footnote)
                    }
                    .foregroundStyle(.secondary)
                } else {
                    BadgeLinea(nome: pezzo.testo, colore: pezzo.colore)
                }
            }
        }
    }
}

/** Attribuzione richiesta da Transitous, con il collegamento alle fonti. */
struct Attribuzione: View {
    var body: some View {
        Link(destination: URL(string: Transitous.shared.FONTI)!) {
            Text(TragittiKt.attribuzioneTransitous())
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.leading)
        }
    }
}

// MARK: - Scelta di partenza e arrivo

struct SceltaLuogoVista: View {
    let campo: String
    @State var testo: String
    @EnvironmentObject private var tragitti: Tragitti
    @EnvironmentObject private var preferiti: Preferiti
    @EnvironmentObject private var posizione: Posizione
    @EnvironmentObject private var salvati: Salvati
    @Environment(\.dismiss) private var chiudi
    @State private var trovati: LuoghiTrovati?
    @State private var cercando = false
    /** "Sono a casa adesso": si aspetta una posizione precisa, o non e' arrivata. */
    @State private var cercoCasa = false
    @State private var senzaPosizione = false
    @FocusState private var fuoco: Bool

    var body: some View {
        List {
            Section {
                HStack {
                    Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                    TextField(tx("Indirizzo, luogo o fermata"), text: $testo)
                        .focused($fuoco)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                    if !testo.isEmpty {
                        Button { testo = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                            .buttonStyle(.borderless)
                            .accessibilityLabel(tx("Cancella"))
                    }
                }
                if cercando { ProgressView().frame(maxWidth: .infinity) }
            }
            if testo.trimmingCharacters(in: .whitespaces).count < 3 {
                // la casa e una sosta sono posti fermi: "la mia posizione" non vale
                let fermo = ["casa", "sosta", "incontro-suo", "semplice", "inizio-casa", "inizio-lavoro"].contains(campo)
                let perCasa = campo == "casa" || campo == "inizio-casa"
                if !fermo {
                    Section {
                        riga(Luogo.companion.posizione(), icona: "location.fill", dettaglio: tx("Dal telefono: va a Transitous solo per calcolare il tragitto"))
                    }
                }
                let recenti = tragitti.recenti.filter { !fermo || $0.haCoordinate }
                let preferite = tragitti.motore?.preferite(ids: preferiti.fermate) ?? []
                if perCasa {
                    Section {
                        Button {
                            Task {
                                // la casa resta per sempre: solo una posizione di adesso e precisa
                                guard !cercoCasa else { return }
                                cercoCasa = true
                                senzaPosizione = false
                                posizione.avvia(chiesta: true)
                                let qui = await posizione.adesso()
                                cercoCasa = false
                                if let qui { scegli(UltimoMezzoKt.casaQui(lat: qui.lat, lon: qui.lon)) } else { senzaPosizione = true }
                            }
                        } label: {
                            HStack(spacing: 12) {
                                Group { if cercoCasa { ProgressView() } else { Image(systemName: "house.fill").foregroundStyle(Tavolozza.accento) } }.frame(width: 28)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(TestiUltimoMezzo.shared.SONO_QUI).font(.body.weight(.semibold)).foregroundStyle(Color.primary)
                                    Text(TestiUltimoMezzo.shared.SONO_QUI_NOTA).font(.footnote).foregroundStyle(Color.secondary)
                                }
                                Spacer(minLength: 0)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("sono-a-casa")
                        if senzaPosizione { Text(tx("Posizione non disponibile: attiva la localizzazione e riprova.")).font(.footnote).foregroundStyle(Tavolozza.accento) }
                    }
                    let proposte = UltimoMezzoKt.luoghiPerCasa(salvati: salvati.elenco, recenti: recenti + preferite, preferite: [])
                    if !proposte.isEmpty {
                        Section { ForEach(Array(proposte.enumerated()), id: \.offset) { _, l in riga(l) } }
                    }
                }
                if !perCasa, !recenti.isEmpty {
                    Section(tx("Recenti")) { ForEach(Array(recenti.enumerated()), id: \.offset) { _, l in riga(l) } }
                }
                if !perCasa, !preferite.isEmpty {
                    Section(tx("Fermate preferite")) {
                        ForEach(Array(preferite.enumerated()), id: \.offset) { _, l in riga(l, icona: "heart.fill") }
                    }
                }
            } else if let trovati {
                if !trovati.fermate.isEmpty {
                    Section(tx("Fermate")) { ForEach(Array(trovati.fermate.enumerated()), id: \.offset) { _, l in riga(l) } }
                }
                if !trovati.luoghi.isEmpty {
                    Section(tx("Indirizzi e luoghi")) { ForEach(Array(trovati.luoghi.enumerated()), id: \.offset) { _, l in riga(l) } }
                }
                if let errore = trovati.errore { Text(errore).foregroundStyle(.secondary) }
                if let nessuno = trovati.nessuno, !cercando { Text(nessuno).foregroundStyle(.secondary) }
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle(titolo)
        .navigationBarTitleDisplayMode(.inline)
        // con un testo gia' scritto (dalla Home) si vedono subito i risultati, senza tastiera
        .onAppear { fuoco = testo.isEmpty }
        .task(id: "\(testo)#\(tragitti.stato != nil)") { await cerca() }
    }

    private var titolo: String {
        switch campo {
        case "da": return tx("Da dove parti?")
        case "casa", "inizio-casa": return TestiUltimoMezzo.shared.DOVE
        case "inizio-lavoro": return TestiPrimoAvvio.shared.LAVORO
        case "raggio": return TestiRaggio.shared.DA
        case "sosta": return TestiSosta.shared.AGGIUNGI
        case "volo", "incontro-mio": return tx("Da dove parti?")
        case "incontro-suo": return TestiIncontro.shared.ALTRO
        default: return tx("Dove vai?")
        }
    }

    private func scegli(_ luogo: Luogo) {
        switch campo {
        case "casa": Servizi.condivisi.impostaUltimoMezzo(Servizi.condivisi.ultimoMezzo.conCasa(luogo: luogo))
        case "inizio-casa": SceltaPrimoAvvio.condivisa.casa = luogo
        case "inizio-lavoro": tragitti.ricorda(luogo); SceltaPrimoAvvio.condivisa.lavoro = luogo
        case "raggio": tragitti.ricorda(luogo); SceltaRaggio.condivisa.parti(luogo)
        case "sosta": tragitti.impostaSosta(luogo, minuti: nil)
        case "volo": tragitti.ricorda(luogo); SceltaVolo.condivisa.parti(luogo)
        case "incontro-mio": tragitti.ricorda(luogo); SceltaIncontro.condivisa.scegliMio(luogo)
        case "incontro-suo": tragitti.ricorda(luogo); SceltaIncontro.condivisa.scegliSuo(luogo)
        case "semplice": tragitti.ricorda(luogo); SceltaSemplice.condivisa.scelta = luogo
        default: tragitti.scegli(luogo, campo: campo)
        }
        chiudi()
    }

    private func cerca() async {
        let t = testo.trimmingCharacters(in: .whitespaces)
        guard t.count >= 3, let motore = tragitti.motore else {
            trovati = nil
            cercando = false
            return
        }
        try? await Task.sleep(nanoseconds: 400_000_000)
        if Task.isCancelled { return }
        trovati = LuoghiTrovati(fermate: motore.fermateTrovate(testo: t), luoghi: [], errore: nil, nessuno: nil)
        cercando = true
        let risultato = try? await motore.cercaLuoghi(testo: t, lat: posizione.lat ?? .nan, lon: posizione.lon ?? .nan)
        if Task.isCancelled { return }
        if let risultato { trovati = risultato }
        cercando = false
    }

    private func riga(_ luogo: Luogo, icona: String? = nil, titolo: String? = nil, dettaglio: String? = nil) -> some View {
        Button {
            scegli(luogo)
        } label: {
            HStack(spacing: 12) {
                Group {
                    if luogo.tipo == TipoLuogo.fermata && icona == nil {
                        Circle().fill(.white).overlay(Circle().stroke(Tavolozza.porpora, lineWidth: 3)).frame(width: 14, height: 14)
                    } else {
                        Image(systemName: icona ?? (luogo.tipo == TipoLuogo.posizione ? "location.fill" : "mappin.and.ellipse"))
                            .foregroundStyle(icona != nil || luogo.tipo == TipoLuogo.posizione ? Tavolozza.accento : .secondary)
                    }
                }
                .frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text(titolo ?? luogo.nome).font(.body.weight(.semibold)).lineLimit(2).foregroundStyle(Color.primary)
                    let sotto = dettaglio ?? luogo.dettaglio
                    if !sotto.isEmpty { Text(sotto).font(.footnote).foregroundStyle(Color.secondary).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("luogo")
    }
}

// MARK: - Dettaglio di un tragitto

struct DettaglioTragittoVista: View {
    let indice: Int
    @EnvironmentObject private var tragitti: Tragitti
    @State private var vetture: [VetturaTragitto] = []
    @State private var camera: MapCameraPosition = .automatic
    @State private var avvisi: [SchedaAvviso] = []
    @ObservedObject private var servizi = Servizi.condivisi
    /** Che biglietto serve, e se basta quello gia' timbrato. */
    @State private var biglietto: BigliettoTragitto?

    var body: some View {
        let dettaglio = tragitti.motore?.dettaglio(indice: Int32(indice))
        Group {
            if let dettaglio {
                GeometryReader { g in
                VStack(spacing: 0) {
                    mappa
                        .frame(height: g.size.height * 0.45)
                    List {
                        PulsanteGuidami(indice: indice)
                        RigaEstremo(partenza: true, testo: dettaglio.partenza, ora: dettaglio.oraPartenza)
                        ForEach(Array(dettaglio.blocchi.enumerated()), id: \.offset) { i, blocco in
                            // "Passa per...": la sosta tra i due pezzi del viaggio
                            if let sosta = blocco.sostaPrima {
                                Label(sosta, systemImage: "mappin.circle.fill").font(.subheadline.bold()).foregroundStyle(Tavolozza.accento)
                            }
                            // il cambio stretto o a rischio, prima del mezzo che si puo' perdere
                            if let cambio = blocco.cambio {
                                Label(cambio, systemImage: "exclamationmark.triangle.fill")
                                    .font(blocco.cambioARischio ? .footnote.bold() : .footnote).foregroundStyle(Tavolozza.accento)
                                    .accessibilityIdentifier("cambio-dettaglio")
                            }
                            if blocco.aPiedi {
                                BloccoAPiedi(blocco: blocco)
                            } else {
                                BloccoMezzo(indice: indice, numero: i, blocco: blocco, vettura: vetture.first { $0.blocco == Int32(i) })
                            }
                        }
                        RigaEstremo(partenza: false, testo: dettaglio.arrivo, ora: dettaglio.oraArrivo)
                        if let biglietto { RigaBiglietto(biglietto: biglietto) }
                        // gli avvisi di Roma Mobilita' dopo il viaggio, che resta in cima
                        SezioneAvvisi(avvisi: avvisi)
                        Attribuzione()
                    }
                    .listStyle(.plain)
                }
                }
            } else {
                Text(tx("Questo tragitto non è più disponibile: torna indietro e cercalo di nuovo."))
                    .foregroundStyle(.secondary)
                    .padding(24)
            }
        }
        .navigationTitle(dettaglio?.titolo ?? tx("Tragitto"))
        .navigationBarTitleDisplayMode(.inline)
        // sopra la mappa il titolo resta leggibile
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(spacing: 0) {
                    Text(dettaglio?.titolo ?? tx("Tragitto")).font(.headline).monospacedDigit()
                    if let sotto = dettaglio?.sottotitolo {
                        Text(sotto).font(.caption).foregroundStyle(.secondary)
                    }
                }
                .accessibilityElement(children: .combine)
            }
            ToolbarItem(placement: .topBarTrailing) {
                if let testo = tragitti.motore?.condividi(indice: Int32(indice)) {
                    ShareLink(item: testo) { Image(systemName: "square.and.arrow.up") }
                        .accessibilityLabel(tx("Condividi il tragitto"))
                }
            }
        }
        // il tragitto scelto: le sue linee sono tra quelle che usi
        .onAppear { ScelteAvvisi.condivise.registra(tragitti.motore?.lineeUsate(indice: Int32(indice)) ?? []) }
        .task(id: "\(servizi.biglietto?.dal ?? 0)#\(CodificaAbbonamento.shared.scrivi(a: servizi.abbonamento))") {
            biglietto = try? await tragitti.motore?.biglietto(
                indice: Int32(indice), biglietto: CodificaBiglietto.shared.scrivi(b: servizi.biglietto), abbonamento: CodificaAbbonamento.shared.scrivi(a: servizi.abbonamento)
            )
        }
        .task { avvisi = (try? await tragitti.motore?.avvisi(indice: Int32(indice))) ?? [] }
        .task { await seguiVetture() }
    }

    private var mappa: some View {
        let pezzi = tragitti.motore?.mappa(indice: Int32(indice)) ?? []
        let estremi = tragitti.motore?.estremi(indice: Int32(indice)) ?? []
        return Map(position: $camera) {
            ForEach(Array(pezzi.enumerated()), id: \.offset) { _, pezzo in
                // a piedi tratteggiato, i mezzi a tinta piena nel colore della linea
                MapPolyline(coordinates: pezzo.punti.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) })
                    .stroke(
                        pezzo.aPiedi ? Color.gray : Color(argb: pezzo.colore),
                        style: pezzo.aPiedi
                            ? StrokeStyle(lineWidth: 4, lineCap: .round, dash: [1, 7])
                            : StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round)
                    )
            }
            if estremi.count == 2 {
                Annotation("", coordinate: CLLocationCoordinate2D(latitude: estremi[0].lat, longitude: estremi[0].lon), anchor: .center) {
                    PallinoTappa(partenza: true, lato: 18)
                }
                Annotation("", coordinate: CLLocationCoordinate2D(latitude: estremi[1].lat, longitude: estremi[1].lon), anchor: .center) {
                    PallinoTappa(partenza: false, lato: 18)
                }
            }
            ForEach(Array(vetture.enumerated()), id: \.offset) { _, v in
                Annotation("", coordinate: CLLocationCoordinate2D(latitude: v.lat, longitude: v.lon), anchor: .center) {
                    Text(v.linea)
                        .font(.caption2.bold())
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .foregroundStyle(.white)
                        .frame(width: 28, height: 28)
                        .background(Color(argb: v.colore), in: Circle())
                        .overlay(Circle().stroke(.white, lineWidth: 2))
                        .accessibilityLabel(v.testo)
                }
            }
            UserAnnotation()
        }
        .mapControls { MapUserLocationButton() }
    }

    /** Le vetture dei bus e tram del tragitto, ogni 15 secondi. */
    private func seguiVetture() async {
        guard let motore = tragitti.motore else { return }
        while !Task.isCancelled {
            await Davanti.aspetta()
            if let trovate = try? await motore.vetture(indice: Int32(indice)) { vetture = trovate }
            try? await Task.sleep(nanoseconds: 15_000_000_000)
        }
    }
}

/** "Parti da Casa  19:12" / "Arrivi a Colosseo  19:45". */
private struct RigaEstremo: View {
    let partenza: Bool
    let testo: String
    let ora: String

    var body: some View {
        HStack(spacing: 12) {
            PallinoTappa(partenza: partenza, lato: 18).frame(width: 24)
            Text(testo).font(.body.bold()).lineLimit(2)
            Spacer()
            Text(ora).font(.body.bold()).monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }
}

private struct BloccoAPiedi: View {
    let blocco: BloccoTragitto
    @State private var aperto = false

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Puntini().frame(width: 24)
            VStack(alignment: .leading, spacing: 4) {
                Label(blocco.titolo, systemImage: "figure.walk").foregroundStyle(.secondary)
                if !blocco.passi.isEmpty {
                    Button(aperto ? tx("Nascondi le indicazioni") : tx("Indicazioni a piedi")) { aperto.toggle() }
                        .buttonStyle(.borderless)
                        .foregroundStyle(Tavolozza.accento)
                    if aperto {
                        ForEach(Array(blocco.passi.enumerated()), id: \.offset) { _, passo in
                            Text(passo).font(.footnote)
                        }
                    }
                }
            }
            .padding(.vertical, 6)
        }
    }
}

/** La linea tratteggiata dei tratti a piedi. */
private struct Puntini: View {
    var body: some View {
        GeometryReader { g in
            Path { p in
                p.move(to: CGPoint(x: g.size.width / 2, y: 0))
                p.addLine(to: CGPoint(x: g.size.width / 2, y: g.size.height))
            }
            .stroke(Color.secondary, style: StrokeStyle(lineWidth: 4, lineCap: .round, dash: [0.5, 8]))
        }
    }
}

private struct BloccoMezzo: View {
    let indice: Int
    let numero: Int
    let blocco: BloccoTragitto
    let vettura: VetturaTragitto?
    @EnvironmentObject private var tragitti: Tragitti
    @State private var aperto = false
    @State private var salita: VoceFermata?

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            RoundedRectangle(cornerRadius: 3)
                .fill(Color(argb: blocco.colore))
                .frame(width: 6)
                .frame(width: 24)
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 10) {
                    BadgeLinea(nome: blocco.linea, colore: blocco.colore, grande: true)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(blocco.titolo).font(.body.weight(.semibold)).lineLimit(2)
                        if !blocco.gestore.isEmpty { Text(blocco.gestore).font(.footnote).foregroundStyle(.secondary) }
                        // "mezzo accessibile · di solito +3′"
                        if !blocco.note.isEmpty { Text(blocco.note).font(.footnote).foregroundStyle(.secondary) }
                    }
                }
                if blocco.soppresso {
                    Text(tx("Corsa soppressa")).bold().foregroundStyle(Tavolozza.accento)
                }
                if let vettura {
                    Label(vettura.testo, systemImage: "dot.radiowaves.up.forward")
                        .font(.footnote)
                        .foregroundStyle(Tavolozza.accento)
                        .padding(8)
                        .background(Tavolozza.oro.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                }
                if let sali = blocco.sali { RigaTappaVista(riga: sali) }
                Button {
                    aperto.toggle()
                } label: {
                    HStack(spacing: 4) {
                        Text(blocco.fermate)
                        if !blocco.intermedie.isEmpty { Image(systemName: aperto ? "chevron.up" : "chevron.down").font(.caption) }
                    }
                }
                .buttonStyle(.borderless)
                .foregroundStyle(blocco.intermedie.isEmpty ? Color.secondary : Tavolozza.accento)
                .disabled(blocco.intermedie.isEmpty)
                if aperto {
                    ForEach(Array(blocco.intermedie.enumerated()), id: \.offset) { _, tappa in
                        HStack {
                            Text(tappa.nome).font(.footnote).lineLimit(1)
                            Spacer()
                            Text(tappa.ora).font(.footnote).foregroundStyle(.secondary).monospacedDigit()
                        }
                    }
                }
                if let scendi = blocco.scendi { RigaTappaVista(riga: scendi) }
                if let uscita = blocco.uscita {
                    Label(uscita, systemImage: "figure.walk.departure").font(.subheadline.weight(.semibold)).foregroundStyle(Tavolozza.accento).accessibilityIdentifier("uscita-metro")
                }
                ForEach(Array(blocco.avvisi.enumerated()), id: \.offset) { _, avviso in
                    Label(avviso, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Tavolozza.accento)
                        .padding(8)
                        .background(Tavolozza.oro.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                }
                if let salita {
                    NavigationLink(value: Destinazione.fermata(salita.id)) {
                        Text(tx("Tempi d'attesa a {0} ›", salita.nome)).bold().foregroundStyle(Tavolozza.accento)
                    }
                    .buttonStyle(.borderless)
                }
            }
            .padding(.vertical, 8)
        }
        .task { salita = try? await tragitti.motore?.fermataSalita(indice: Int32(indice), blocco: Int32(numero)) }
    }
}

private struct RigaTappaVista: View {
    let riga: RigaTappa

    var body: some View {
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 1) {
                Text(riga.testo).lineLimit(2)
                if !riga.dettagli.isEmpty { Text(riga.dettagli).font(.footnote).foregroundStyle(.secondary) }
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 1) {
                Text(riga.ora).bold().monospacedDigit().foregroundStyle(riga.evidenzia ? Tavolozza.accento : .primary)
                Text(riga.stato).font(.caption).foregroundStyle(riga.evidenzia ? Tavolozza.accento : .secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
