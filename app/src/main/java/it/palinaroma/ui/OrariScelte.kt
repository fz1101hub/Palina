package it.palinaroma.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.OpzioneOrario
import it.palinaroma.dati.TestiOrari
import it.palinaroma.dati.testoMinutiDelGiorno

/* Le righe con cui si sceglie a che ora, o quanto prima, arriva una notifica: uguali dappertutto. */

/** "Tragitto: Casa → Lavoro": il valore si tocca per cambiarlo. */
@Composable
internal fun RigaScelta(nome: String, valore: String, tag: String, modifier: Modifier = Modifier, apri: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(nome, Modifier.weight(1f))
        TextButton(onClick = apri, modifier = Modifier.testTag(tag)) { Text(valore, color = Accento, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) }
    }
}

/** "A che ora: 18:00", in [minuti] dalla mezzanotte: si apre l'orologio. */
@Composable
internal fun RigaCheOra(minuti: Int, tag: String, modifier: Modifier = Modifier, titolo: String = TestiOrari.A_CHE_ORA, cambia: (Int) -> Unit) {
    var aperto by remember { mutableStateOf(false) }
    if (aperto) DialogoOra(titolo, conOra(System.currentTimeMillis(), minuti / 60, minuti % 60), { aperto = false }) { h, m -> cambia(h * 60 + m) }
    RigaScelta(titolo, testoMinutiDelGiorno(minuti), tag, modifier) { aperto = true }
}

/** "Quanto prima: 30 min prima", con un menu. */
@Composable
internal fun RigaQuantoPrima(valore: Int, opzioni: List<OpzioneOrario>, tag: String, modifier: Modifier = Modifier, titolo: String = TestiOrari.QUANTO_PRIMA, cambia: (Int) -> Unit) {
    var aperto by remember { mutableStateOf(false) }
    Box(modifier) {
        RigaScelta(titolo, opzioni.firstOrNull { it.valore == valore }?.testo.orEmpty(), tag) { aperto = true }
        DropdownMenu(expanded = aperto, onDismissRequest = { aperto = false }) {
            opzioni.forEach { o ->
                DropdownMenuItem(
                    text = { Text(o.testo, fontWeight = if (o.valore == valore) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        aperto = false
                        cambia(o.valore)
                    },
                    modifier = Modifier.testTag("$tag-${o.valore}"),
                )
            }
        }
    }
}

/** L'ora di una voce di [it.palinaroma.dati.OrariNotifiche]. */
@Composable
internal fun RigaOraNotifica(voce: String, modifier: Modifier = Modifier) {
    val orari by Archivio.orariNotifiche.collectAsStateWithLifecycle()
    RigaCheOra(orari.valore(voce), "ora-$voce", modifier) { Archivio.impostaOrariNotifiche(Archivio.orariNotifiche.value.con(voce, it)) }
}

/** Il "quanto prima" di una voce di [it.palinaroma.dati.OrariNotifiche]. */
@Composable
internal fun RigaAnticipoNotifica(voce: String, modifier: Modifier = Modifier, titolo: String = TestiOrari.QUANTO_PRIMA) {
    val orari by Archivio.orariNotifiche.collectAsStateWithLifecycle()
    val valore = orari.valore(voce)
    RigaQuantoPrima(valore, TestiOrari.opzioni(voce, valore), "anticipo-$voce", modifier, titolo) { Archivio.impostaOrariNotifiche(Archivio.orariNotifiche.value.con(voce, it)) }
}
