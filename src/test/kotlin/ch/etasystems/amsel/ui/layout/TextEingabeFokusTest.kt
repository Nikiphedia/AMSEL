package ch.etasystems.amsel.ui.layout

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals

/** Globale Tastenkuerzel ruhen, solange ein markiertes Textfeld den Fokus hat (Befund B7). */
class TextEingabeFokusTest {

    @Test
    fun `Fokus im Textfeld wird erkannt, verschwundenes Feld wird ausgetragen`() {
        val zeigen = mutableStateOf(true)
        val fokus = FocusRequester()
        val scene = ImageComposeScene(400, 200, Density(1f))
        try {
            scene.setContent {
                val sichtbar by zeigen
                var text by remember { mutableStateOf("") }
                Column {
                    Text("Kopf")
                    if (sichtbar) {
                        OutlinedTextField(
                            value = text, onValueChange = { text = it },
                            modifier = Modifier.focusRequester(fokus).textEingabe()
                        )
                        LaunchedEffect(Unit) { fokus.requestFocus() }
                    }
                }
            }
            var t = 0L
            repeat(5) { scene.render(t); t += 16_000_000L }
            assertEquals(true, TextEingabeFokus.tipptGerade, "Textfeld mit Fokus")

            // Feld verschwindet mit Fokus (Panel geschlossen): darf die Kuerzel nicht dauerhaft sperren
            zeigen.value = false
            repeat(5) { scene.render(t); t += 16_000_000L }
            assertEquals(false, TextEingabeFokus.tipptGerade, "Feld entfernt")
        } finally {
            scene.close()
        }
    }

    @Test
    fun `Fokus wechselt zwischen zwei Feldern ohne Rest`() {
        val f1 = FocusRequester()
        val f2 = FocusRequester()
        val scene = ImageComposeScene(400, 200, Density(1f))
        try {
            scene.setContent {
                Column {
                    OutlinedTextField("", {}, Modifier.focusRequester(f1).textEingabe())
                    OutlinedTextField("", {}, Modifier.focusRequester(f2).textEingabe())
                }
            }
            var t = 0L
            fun bild() = repeat(3) { scene.render(t); t += 16_000_000L }
            bild()
            assertEquals(false, TextEingabeFokus.tipptGerade, "ohne Fokus")
            f1.requestFocus(); bild()
            assertEquals(true, TextEingabeFokus.tipptGerade, "Feld 1")
            f2.requestFocus(); bild()
            assertEquals(true, TextEingabeFokus.tipptGerade, "Feld 2")
            f2.freeFocus(); bild()
        } finally {
            scene.close()
        }
        // Nach dem Schliessen der Szene ist kein Feld mehr eingetragen
        assertEquals(false, TextEingabeFokus.tipptGerade, "Szene geschlossen")
    }
}
