@file:OptIn(ExperimentalLayoutApi::class)

package it.palinaroma.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.avviso.Suoneria
import it.palinaroma.avviso.SvegliaActivity
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.TestiBuongiorno
import it.palinaroma.dati.inizialiGiorni
import it.palinaroma.dati.testoMinutiDelGiorno
import it.palinaroma.dati.tragittoDelBuongiorno
import it.palinaroma.ponte.AvvisoOra
import it.palinaroma.ponte.SvegliaDiscesa
import it.palinaroma.ponte.TestiSveglia
import it.palinaroma.sfondo.Sveglie
import kotlinx.coroutines.launch

/* Il buongiorno e "Svegliami alla fermata" nelle Impostazioni (e la sveglia nel viaggio). */

@Composable
fun SceltaBuongiornoVista() {
    val context = LocalContext.current
    val s by Archivio.buongiorno.collectAsStateWithLifecycle()
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    val ambito = rememberCoroutineScope()
    RigaInterruttore(TestiBuongiorno.TITOLO, TestiBuongiorno.SPIEGAZIONE, s.attivo, "buongiorno") { si ->
        if (si) chiediNotifiche()
        Archivio.impostaBuongiorno(s.copy(attivo = si))
    }
    if (!s.attivo) return
    var ora by remember { mutableStateOf("") }
    if (ora.isNotEmpty()) {
        val minuti = if (ora == "alle") s.minuti else if (s.entro >= 0) s.entro else 9 * 60
        DialogoOra(if (ora == "alle") TestiBuongiorno.ORA else TestiBuongiorno.ENTRO, conOra(System.currentTimeMillis(), minuti / 60, minuti % 60), { ora = "" }) { h, m ->
            Archivio.impostaBuongiorno(if (ora == "alle") s.copy(minuti = h * 60 + m) else s.copy(entro = h * 60 + m))
        }
    }
    Column(Modifier.padding(horizontal = 16.dp).testTag("scelte-buongiorno")) {
        RigaScelta(TestiBuongiorno.ORA, testoMinutiDelGiorno(s.minuti), "buongiorno-ora") { ora = "alle" }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            inizialiGiorni().forEachIndexed { i, g ->
                FilterChip(
                    selected = i + 1 in s.giorni,
                    onClick = { Archivio.impostaBuongiorno(s.copy(giorni = if (i + 1 in s.giorni) s.giorni - (i + 1) else s.giorni + (i + 1))) },
                    label = { Text(g) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                )
            }
        }
        if (salvati.isEmpty()) {
            Text(TestiBuongiorno.SENZA_TRAGITTI, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(vertical = 6.dp))
        } else {
            var menu by remember { mutableStateOf(false) }
            Box {
                RigaScelta(TestiBuongiorno.TRAGITTO, tragittoDelBuongiorno(s, salvati)?.nome.orEmpty(), "buongiorno-tragitto") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    salvati.forEach { t ->
                        DropdownMenuItem(text = { Text(t.nome) }, onClick = {
                            menu = false
                            Archivio.impostaBuongiorno(s.copy(tragittoId = t.id))
                        })
                    }
                }
            }
            var menuEntro by remember { mutableStateOf(false) }
            Box {
                RigaScelta(TestiBuongiorno.ENTRO, if (s.entro >= 0) testoMinutiDelGiorno(s.entro) else TestiBuongiorno.QUANDO_CAPITA, "buongiorno-entro") { if (s.entro >= 0) menuEntro = true else ora = "entro" }
                DropdownMenu(expanded = menuEntro, onDismissRequest = { menuEntro = false }) {
                    DropdownMenuItem(text = { Text(testoMinutiDelGiorno(s.entro.coerceAtLeast(0))) }, onClick = {
                        menuEntro = false
                        ora = "entro"
                    })
                    DropdownMenuItem(text = { Text(TestiBuongiorno.QUANDO_CAPITA) }, onClick = {
                        menuEntro = false
                        Archivio.impostaBuongiorno(s.copy(entro = -1))
                    })
                }
            }
        }
        var preparo by remember { mutableStateOf(false) }
        var esito by remember { mutableStateOf<String?>(null) }
        TextButton(
            onClick = {
                chiediNotifiche()
                preparo = true
                esito = null
                ambito.launch {
                    val n = Sveglie.preparaBuongiorno(System.currentTimeMillis())
                    preparo = false
                    if (n != null) Sveglie.mostraBuongiorno(context, n)
                    esito = n?.let { it.titolo + "\n" + it.testo } ?: TestiBuongiorno.NIENTE
                }
            },
            enabled = !preparo,
            modifier = Modifier.testTag("prova-buongiorno"),
        ) { Text(if (preparo) "…" else TestiBuongiorno.PROVA, color = Accento) }
        esito?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp).testTag("buongiorno-di-prova")) }
    }
}

@Composable
private fun RigaScelta(nome: String, valore: String, tag: String, apri: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(nome, Modifier.weight(1f))
        TextButton(onClick = apri, modifier = Modifier.testTag(tag)) { Text(valore, color = Accento, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) }
    }
}

/** "Svegliami alla fermata": acceso o spento, quanto prima, e la prova. [breve]: nel viaggio, senza la prova. */
@Composable
fun SceltaSvegliami(breve: Boolean = false) {
    val context = LocalContext.current
    val scelta by Archivio.svegliami.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    RigaInterruttore(TestiSveglia.TITOLO, TestiSveglia.SPIEGAZIONE, scelta.isNotEmpty(), "svegliami") { si ->
        if (si) chiediNotifiche()
        Archivio.impostaSvegliami(if (si) SvegliaDiscesa.PRIMA.codice else "")
    }
    if (scelta.isEmpty()) return
    Column(Modifier.padding(horizontal = 16.dp).testTag("scelte-sveglia")) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TestiSveglia.scelte().forEach { (codice, etichetta) ->
                FilterChip(
                    selected = scelta == codice, onClick = { Archivio.impostaSvegliami(codice) }, label = { Text(etichetta) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                    modifier = Modifier.testTag("sveglia-$codice"),
                )
            }
        }
        if (!breve) {
            TextButton(
                onClick = {
                    Suoneria.suona(context, AvvisoOra("sveglia-prova", TestiSveglia.PROVA, TestiSveglia.PROVA_TESTO))
                    runCatching { context.startActivity(Intent(context, SvegliaActivity::class.java)) }
                },
                modifier = Modifier.testTag("prova-sveglia"),
            ) { Text(TestiSveglia.PROVA, color = Accento) }
        }
    }
}
