package it.palinaroma.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.BuildConfig
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Novita
import it.palinaroma.dati.TestiNovita
import it.palinaroma.dati.TestiPrimoAvvio
import it.palinaroma.dati.conVoce
import it.palinaroma.dati.notificheIniziali
import it.palinaroma.dati.novita
import it.palinaroma.dati.novitaDopo
import it.palinaroma.dati.novitaPrecedenti
import it.palinaroma.dati.novitaRecenti
import it.palinaroma.dati.tragittiIniziali

/*
 * Il primo avvio in tre passi (casa e lavoro, notifiche, posizione) e "Cosa c'e' di nuovo" dopo un
 * aggiornamento. Testi e regole sono nel motore (Novita.kt), uguali sull'iPhone.
 */

/** Le scelte dei tre passi: restano mentre si cerca un indirizzo e si torna. */
object SceltaPrimoAvvio {
    var passo by mutableIntStateOf(1)
    var casa by mutableStateOf<Luogo?>(null)
    var lavoro by mutableStateOf<Luogo?>(null)

    fun ricomincia() {
        passo = 1
        casa = Archivio.ultimoMezzo.value.casa
        lavoro = null
    }

    /** Alla fine: i tragitti tra casa e lavoro pronti in Home, e la casa per "Portami a casa". */
    fun salva() {
        casa?.let { c -> Archivio.impostaUltimoMezzo(Archivio.ultimoMezzo.value.conCasa(c)) }
        tragittiIniziali(casa, lavoro).forEach { Archivio.salvaTragitto(it.da, it.a, it.nome) }
    }
}

@Composable
fun PrimoAvvioSchermo(finito: () -> Unit, scegliLuogo: (String) -> Unit) {
    val s = SceltaPrimoAvvio
    fun fine() {
        s.salva()
        finito()
    }
    BackHandler(enabled = s.passo > 1) { s.passo-- }
    Scaffold(containerColor = Sfondo) { margini ->
        Column(Modifier.padding(margini).fillMaxSize().padding(20.dp).testTag("primo-avvio"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TestiPrimoAvvio.passo(s.passo), color = Secondario, modifier = Modifier.weight(1f))
                TextButton(onClick = { fine() }, modifier = Modifier.testTag("salta-tutto")) { Text(TestiPrimoAvvio.SALTA_TUTTO, color = Secondario) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (s.passo == 1) {
                    Text(TestiPrimoAvvio.TITOLO, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    Text(TestiPrimoAvvio.SOTTO, color = Secondario)
                }
                when (s.passo) {
                    1 -> PassoPosti(scegliLuogo)
                    2 -> PassoNotifiche()
                    else -> PassoPosizione()
                }
            }
            Button(
                onClick = { if (s.passo < 3) s.passo++ else fine() },
                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("avanti"),
            ) { Text(if (s.passo < 3) TestiPrimoAvvio.AVANTI else TestiPrimoAvvio.FINE, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun TitoloPasso(titolo: String, nota: String) {
    Text(titolo, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
    Text(nota, color = Secondario)
}

@Composable
private fun PassoPosti(scegliLuogo: (String) -> Unit) {
    val s = SceltaPrimoAvvio
    TitoloPasso(TestiPrimoAvvio.POSTI, TestiPrimoAvvio.POSTI_NOTA)
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        CampoLuogo(TestiPrimoAvvio.CASA, s.casa, TestiPrimoAvvio.SCEGLI, partenza = true) { scegliLuogo("inizio-casa") }
        HorizontalDivider(color = Divisore, modifier = Modifier.padding(start = 44.dp))
        CampoLuogo(TestiPrimoAvvio.LAVORO, s.lavoro, TestiPrimoAvvio.SCEGLI, partenza = false) { scegliLuogo("inizio-lavoro") }
    }
}

@Composable
private fun PassoNotifiche() {
    val context = LocalContext.current
    val avvisi by Archivio.sceltaAvvisi.collectAsStateWithLifecycle()
    val buongiorno by Archivio.buongiorno.collectAsStateWithLifecycle()
    val ultimo by Archivio.ultimoMezzo.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    var consentite by remember { mutableStateOf(Avvisatore.notificheConsentite(context)) }
    TitoloPasso(TestiPrimoAvvio.NOTIFICHE, TestiPrimoAvvio.NOTIFICHE_NOTA)
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        notificheIniziali(SceltaPrimoAvvio.casa != null).forEach { v ->
            val acceso = when (v.codice) {
                "avvisi" -> avvisi.tue || avvisi.frequenti || avvisi.scioperi
                "buongiorno" -> buongiorno.attivo
                else -> ultimo.attivo
            }
            RigaInterruttore(v.titolo, v.testo, acceso, "inizio-" + v.codice) { si ->
                when (v.codice) {
                    "avvisi" -> Archivio.impostaSceltaAvvisi(listOf("tue", "frequenti", "scioperi", "domani").fold(avvisi) { a, voce -> a.conVoce(voce, si) })
                    "buongiorno" -> Archivio.impostaBuongiorno(buongiorno.copy(attivo = si))
                    // la casa si salva alla fine: qui serve gia'
                    else -> Archivio.impostaUltimoMezzo(ultimo.conAttivo(si).let { u -> SceltaPrimoAvvio.casa?.let { u.conCasa(it) } ?: u })
                }
            }
        }
    }
    // chiusa la domanda di Android si torna qui
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(ciclo) { ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) { consentite = Avvisatore.notificheConsentite(context) } }
    if (consentite) {
        Text(TestiPrimoAvvio.NOTIFICHE_FATTE, color = Secondario)
    } else {
        TextButton(onClick = chiediNotifiche, modifier = Modifier.testTag("consenti-notifiche")) { Text(TestiPrimoAvvio.CONSENTI, color = Accento, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PassoPosizione() {
    val context = LocalContext.current
    var permesso by rememberPermessoPosizione()
    val chiedi = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { esiti ->
        permesso = esiti.values.any { it }
        if (!permesso && permessoNegatoPerSempre(context)) apriImpostazioniApp(context)
    }
    TitoloPasso(TestiPrimoAvvio.POSIZIONE, TestiPrimoAvvio.POSIZIONE_NOTA)
    if (permesso) {
        Text(TestiPrimoAvvio.POSIZIONE_FATTA, fontWeight = FontWeight.Medium, modifier = Modifier.background(AccentoFondo, RoundedCornerShape(14.dp)).padding(12.dp))
    } else {
        Button(
            onClick = { chiedi.launch(PERMESSI_POSIZIONE) },
            colors = ButtonDefaults.buttonColors(containerColor = Porpora),
            modifier = Modifier.testTag("usa-posizione"),
        ) { Text(TestiPrimoAvvio.USA_POSIZIONE) }
    }
}

// --- cosa c'e' di nuovo

/** [vista]: la build delle ultime novita' viste; 0 per tutte (dalle Impostazioni). */
@Composable
fun NovitaSchermo(vista: Int, finito: () -> Unit, prova: (String) -> Unit) {
    val elenco = remember(vista) { novitaDopo(vista).ifEmpty { novita() } }
    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiNovita.TITOLO, sottotitolo = "Palina " + BuildConfig.VERSION_NAME, indietro = finito) }) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f).testTag("novita"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(novitaRecenti(elenco)) { RigaNovita(it, prova) }
                val prima = novitaPrecedenti(elenco)
                if (prima.isNotEmpty()) {
                    item { Intestazione(TestiNovita.PRIMA, rientro = 4.dp) }
                    items(prima) { RigaNovita(it, prova) }
                }
                item { Text(TestiNovita.DOVE, style = MaterialTheme.typography.bodySmall, color = Secondario) }
            }
            Button(
                onClick = finito,
                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 50.dp).testTag("ho-capito"),
            ) { Text(TestiNovita.AVANTI, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun RigaNovita(n: Novita, prova: (String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("una-novita")) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(n.segno, fontSize = 26.sp, modifier = Modifier.clearAndSetSemantics { })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(n.titolo, fontWeight = FontWeight.Bold)
                Text(n.testo, style = MaterialTheme.typography.bodyMedium, color = Secondario)
                if (n.prova.isNotEmpty()) {
                    Box(
                        Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { prova(n.prova) }.semantics { contentDescription = TestiNovita.PROVA + ": " + n.titolo }.testTag("provala"),
                        contentAlignment = Alignment.CenterStart,
                    ) { Text(TestiNovita.PROVA, color = Accento, fontWeight = FontWeight.Bold, modifier = Modifier.clearAndSetSemantics { }) }
                } else {
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
    }
}
