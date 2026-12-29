package it.palinaroma.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * La puntina per fissare una linea in cima alla fermata: piena quando la linea
 * e' fissata, solo contorno quando non lo e'. Il colore lo decide chi la usa (tint).
 */
private fun puntina(piena: Boolean): ImageVector =
    ImageVector.Builder(
        name = if (piena) "PuntinaPiena" else "Puntina",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = if (piena) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(9f, 3f)
            lineTo(15f, 3f)
            lineTo(14f, 9f)
            lineTo(18f, 13f)
            lineTo(6f, 13f)
            lineTo(10f, 9f)
            close()
        }
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(12f, 13f)
            lineTo(12f, 21f)
        }
    }.build()

val PuntinaPiena: ImageVector = puntina(piena = true)
val PuntinaVuota: ImageVector = puntina(piena = false)

/** Il microfono della ricerca. */
val Microfono: ImageVector =
    ImageVector.Builder(name = "Microfono", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        // la capsula
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 5.5f)
            arcTo(3f, 3f, 0f, false, true, 15f, 5.5f)
            lineTo(15f, 11.5f)
            arcTo(3f, 3f, 0f, false, true, 9f, 11.5f)
            close()
        }
        // la forcella e il piede
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round) {
            moveTo(5.8f, 11.5f)
            arcTo(6.2f, 6.2f, 0f, false, false, 18.2f, 11.5f)
            moveTo(12f, 17.7f)
            lineTo(12f, 21f)
        }
    }.build()

/** La sedia a rotelle per "Senza gradini" (a tratti, il colore lo decide chi la usa). */
val SediaARotelle: ImageVector =
    ImageVector.Builder(
        name = "SediaARotelle",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // la testa
        path(fill = SolidColor(Color.Black)) {
            moveTo(13.8f, 4f)
            arcTo(1.9f, 1.9f, 0f, true, true, 10f, 4f)
            arcTo(1.9f, 1.9f, 0f, true, true, 13.8f, 4f)
            close()
        }
        // il busto, il sedile e la gamba
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(11.9f, 7.5f)
            lineTo(11.9f, 13.5f)
            lineTo(16.5f, 13.5f)
            lineTo(18.5f, 19f)
            moveTo(11.9f, 10.5f)
            lineTo(16f, 10.5f)
        }
        // la ruota
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(8.2f, 12.4f)
            arcTo(4.6f, 4.6f, 0f, true, false, 14.6f, 18.4f)
        }
    }.build()
