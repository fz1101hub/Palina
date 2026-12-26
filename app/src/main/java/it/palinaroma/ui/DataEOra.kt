package it.palinaroma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import it.palinaroma.dati.tx
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/* Un giorno e un'ora, sempre di Roma anche con il telefono su un altro fuso. */

private val ROMA: ZoneId = ZoneId.of("Europe/Rome")

/** [ms] con il giorno scelto nel calendario ([utc]: la mezzanotte UTC che da' il selettore). */
fun conGiorno(ms: Long, utc: Long): Long =
    Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate().atTime(Instant.ofEpochMilli(ms).atZone(ROMA).toLocalTime()).atZone(ROMA).toInstant().toEpochMilli()

fun conOra(ms: Long, ora: Int, minuto: Int): Long =
    Instant.ofEpochMilli(ms).atZone(ROMA).toLocalDate().atTime(LocalTime.of(ora, minuto)).atZone(ROMA).toInstant().toEpochMilli()

/** Il calendario, dal giorno di oggi in poi; [scegli] riceve la mezzanotte UTC del giorno. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogoGiorno(iniziale: Long, chiudi: () -> Unit, scegli: (Long) -> Unit) {
    val oggi = LocalDate.now(ROMA)
    val stato = rememberDatePickerState(
        initialSelectedDateMillis = Instant.ofEpochMilli(iniziale).atZone(ROMA).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = oggi.year..oggi.year + 2,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(oggi)
        },
    )
    DatePickerDialog(
        onDismissRequest = chiudi,
        confirmButton = {
            TextButton(onClick = {
                stato.selectedDateMillis?.let(scegli)
                chiudi()
            }) { Text(tx("Conferma"), color = Accento, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = chiudi) { Text(tx("Annulla"), color = Secondario) } },
    ) { DatePicker(state = stato, showModeToggle = false) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogoOra(titolo: String, iniziale: Long, chiudi: () -> Unit, scegli: (Int, Int) -> Unit) {
    val inizio = Instant.ofEpochMilli(iniziale).atZone(ROMA)
    val stato = rememberTimePickerState(initialHour = inizio.hour, initialMinute = inizio.minute, is24Hour = true)
    Dialog(onDismissRequest = chiudi) {
        Surface(shape = RoundedCornerShape(20.dp), color = Superficie) {
            Column(
                // in orizzontale l'orologio e' piu' alto dello schermo: la finestra scorre
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(titolo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                TimePicker(state = stato)
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = chiudi) { Text(tx("Annulla"), color = Secondario) }
                    TextButton(onClick = {
                        scegli(stato.hour, stato.minute)
                        chiudi()
                    }) { Text(tx("Conferma"), color = Accento, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
