package ch.etasystems.amsel.benchmark

import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.core.classifier.ScanFortschritt
import ch.etasystems.amsel.ui.compare.ScanFortschrittAnzeige
import ch.etasystems.amsel.ui.settings.UnifiedSettingsDialog
import ch.etasystems.amsel.ui.theme.AmselTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Zeichnet den Einstellungsdialog (alle Bereiche) und die Fortschrittsanzeige ohne Fenster in PNGs.
 * Liest die Einstellungen des Nutzers, schreibt nichts.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.EinstellungenBildKt --args="<ordner>"
 */
fun main(args: Array<String>) {
    val ordner = File(args.firstOrNull() ?: "build/einstellungen_bild").apply { mkdirs() }
    for (i in 0 until 7) {
        val scene = ImageComposeScene(1100, 800, Density(1f))
        scene.setContent { AmselTheme { Surface { UnifiedSettingsDialog(onDismiss = {}, startBereich = i) } } }
        var t = 0L
        repeat(12) { scene.render(t); t += 50_000_000L }
        val d = File(ordner, "einstellungen_$i.png")
        d.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("Bild: ${d.absolutePath}")
        scene.close()
    }
    val s = 1_000_000_000L
    val f = ScanFortschritt("20260210_174302.wav", 50 * 3600f, 12.5f * 3600, 76, 300, 1234, 0, 600 * s)
    val scene = ImageComposeScene(300, 120, Density(1f))
    scene.setContent { AmselTheme { Surface { ScanFortschrittAnzeige(f, Modifier.width(260.dp).padding(12.dp), mitDatei = true, onAbbrechen = {}) } } }
    var t = 0L
    repeat(6) { scene.render(t); t += 50_000_000L }
    val d = File(ordner, "fortschritt.png")
    d.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    println("Bild: ${d.absolutePath}")
    scene.close()
}
