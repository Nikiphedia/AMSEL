package ch.etasystems.amsel.benchmark

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.ui.signal.SignalBereich
import ch.etasystems.amsel.ui.signal.SignalInhalt
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Stellt die Wiedergabe im Signal-Fenster nach wie im Hauptfenster (CompareScreen): beim Start der
 * Wiedergabe kommt ein neues State-Objekt. Zeitbasis verkleinert, dann laeuft die Position 1.5 s.
 * Bilder vorher und nachher: die Zeitachse muss mitgelaufen sein.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.SignalFolgenBildKt --args="<ordner>"
 */
fun main(args: Array<String>) {
    val ordner = File(args.firstOrNull() ?: "build/signal_folgen").apply { mkdirs() }
    val rate = 22_050
    // 3 s: Pulse alle 100 ms, damit man das Blaettern sieht
    val x = FloatArray(rate * 3) { i ->
        val t = i.toDouble() / rate
        val imPuls = (t * 10) % 1.0 < 0.3
        (if (imPuls) 0.5 * sin(2 * PI * 2000 * t) else 0.0).toFloat()
    }
    val spielt = mutableStateOf(false)
    val roh = mutableFloatStateOf(10f)
    val scene = ImageComposeScene(1450, 860, Density(1f))
    scene.setContent {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface {
                // wie CompareScreen: neues derivedStateOf, sobald die Wiedergabe startet
                val laeuft = spielt.value
                val wiedergabe = remember(laeuft) { derivedStateOf { if (laeuft) roh.value else -1e9f } }
                SignalInhalt(
                    bereich = SignalBereich(10f, 13f, null, null, "Ansicht", rate = rate),
                    laden = { _, _, _ -> AudioSegment(x, rate) },
                    wiedergabeSec = wiedergabe,
                    onExport = { _, _ -> }
                )
            }
        }
    }
    var t = 0L
    fun warte(n: Int = 20) = repeat(n) { scene.render(t); t += 50_000_000L; Thread.sleep(30) }
    fun speichere(name: String) {
        val d = File(ordner, name)
        d.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("Bild: ${d.absolutePath}")
    }
    warte(40)
    // Zeitbasis verkleinern: Mausrad im Oszilloskop (4 Stufen: 500 -> 20 ms/div)
    repeat(4) {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(100f, 250f), scrollDelta = Offset(0f, -1f))
        scene.render(t); t += 16_000_000L
    }
    warte(5)
    speichere("1_vorher.png")
    spielt.value = true
    var pos = 10f
    while (pos < 11.5f) {
        pos += 0.016f
        roh.value = pos
        scene.render(t); t += 16_000_000L
    }
    warte(5)
    speichere("2_nach_1500ms.png")
    scene.close()
}
