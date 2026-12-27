package it.palinaroma.avviso

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.ponte.TestiSveglia
import it.palinaroma.ui.Inchiostro
import it.palinaroma.ui.Oro
import it.palinaroma.ui.TemaPalina

/** La sveglia a schermo intero, sopra al blocco: dove si scende e un pulsante solo, grande. */
class SvegliaActivity : ComponentActivity() {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            val suona by Suoneria.suona.collectAsStateWithLifecycle()
            // fermata (qui, dalla notifica o dall'orologio): la schermata non serve piu'
            LaunchedEffect(suona == null) { if (suona == null) finish() }
            var ultimo by remember { mutableStateOf(suona) }
            if (suona != null) ultimo = suona
            TemaPalina(scuro = true, cifreLed = false) {
                Column(
                    Modifier.fillMaxSize().background(Oro).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp)
                        .semantics { testTagsAsResourceId = true },
                    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("⏰", fontSize = 64.sp)
                    Text(
                        ultimo?.titolo.orEmpty(), color = Inchiostro, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }.testTag("sveglia-titolo"),
                    )
                    Text(ultimo?.testo.orEmpty(), color = Inchiostro, fontSize = 20.sp, lineHeight = 26.sp, textAlign = TextAlign.Center)
                    Button(
                        onClick = {
                            Suoneria.ferma(this@SvegliaActivity)
                            InviaPolso.sveglio(this@SvegliaActivity)
                            finish()
                        },
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Inchiostro, contentColor = Oro),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag("sono-sveglio"),
                    ) { Text(TestiSveglia.FERMA, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
