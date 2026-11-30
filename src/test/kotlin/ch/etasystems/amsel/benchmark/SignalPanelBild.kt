package ch.etasystems.amsel.benchmark

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.ui.signal.SignalBereich
import ch.etasystems.amsel.ui.signal.SignalPanel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Zeichnet den Signal-Tab ohne Fenster in ein PNG (synthetische Grillen-Pulsfolge).
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.SignalPanelBildKt --args="<ziel.png>"
 */
fun main(args: Array<String>) {
    val ziel = File(args.firstOrNull() ?: "build/signal_panel.png")
    val rate = 44_100
    val x = FloatArray((rate * 0.6).toInt())
    val rnd = java.util.Random(1)
    for (p in 0 until 22) {
        val a = ((0.02 + p * 0.025) * rate).toInt(); val n = (0.010 * rate).toInt()
        for (i in 0 until n) if (a + i < x.size) {
            val huelle = sin(PI * i / n)
            x[a + i] = (0.7 * huelle * sin(2 * PI * 4_500.0 * i / rate)).toFloat()
        }
    }
    for (i in x.indices) x[i] += (rnd.nextGaussian() * 0.01 + 0.05 * sin(2 * PI * 300.0 * i / rate)).toFloat()
    val wiedergabe = mutableFloatStateOf(10.2f)
    val scene = ImageComposeScene(1600, 440, Density(1f))
    scene.setContent {
        MaterialTheme(colorScheme = darkColorScheme()) {
            SignalPanel(
                bereich = SignalBereich(10f, 10.6f, 3_000f, 8_000f, "Auswahl"),
                laden = { _, _, _ -> AudioSegment(x, rate) },
                wiedergabeSec = wiedergabe,
                onExport = { _, _ -> },
                onClose = {}
            )
        }
    }
    var t = 0L
    fun warte(n: Int = 20) = repeat(n) { scene.render(t); t += 50_000_000L; Thread.sleep(50) }
    fun speichere(datei: File) {
        datei.parentFile?.mkdirs()
        datei.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("Bild: ${datei.absolutePath}")
    }
    warte(40)
    speichere(ziel)
    // Bedienung: Teilbereich ziehen (Oszilloskop), dann zwei Klicks fuer Cursor A und B, Maus ueber dem Spektrum
    val y = 160f
    fun maus(typ: androidx.compose.ui.input.pointer.PointerEventType, x: Float) {
        scene.sendPointerEvent(typ, androidx.compose.ui.geometry.Offset(x, y)); scene.render(t); t += 16_000_000L
    }
    maus(androidx.compose.ui.input.pointer.PointerEventType.Press, 230f)
    for (x in 240..460 step 20) maus(androidx.compose.ui.input.pointer.PointerEventType.Move, x.toFloat())
    maus(androidx.compose.ui.input.pointer.PointerEventType.Release, 460f)
    warte(10)
    for (x in listOf(250f, 288f)) {
        maus(androidx.compose.ui.input.pointer.PointerEventType.Press, x)
        maus(androidx.compose.ui.input.pointer.PointerEventType.Release, x)
        warte(8)  // laenger als die Doppelklick-Zeit
    }
    maus(androidx.compose.ui.input.pointer.PointerEventType.Move, 1100f)
    warte(20)
    speichere(File(ziel.parentFile, ziel.nameWithoutExtension + "_bedient.png"))
    // Tief hineinzoomen (Mausrad im Oszilloskop): einzelne Samples
    repeat(22) {
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(300f, y),
            scrollDelta = androidx.compose.ui.geometry.Offset(0f, -1f))
        scene.render(t); t += 16_000_000L
    }
    warte(10)
    speichere(File(ziel.parentFile, ziel.nameWithoutExtension + "_zoom.png"))
    scene.close()
}
