package ch.etasystems.amsel.benchmark

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.ui.hilfe.HilfeInhalt
import ch.etasystems.amsel.ui.hilfe.HilfeSeite
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Zeichnet das Hilfe-Fenster ohne Fenster in PNGs (Anleitung, Tastenkuerzel, Neuerungen).
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.HilfeBildKt --args="<ordner>"
 */
fun main(args: Array<String>) {
    val ordner = File(args.firstOrNull() ?: "build/hilfe_bild").apply { mkdirs() }
    for (seite in HilfeSeite.entries) {
        val scene = ImageComposeScene(1100, 800, Density(1f))
        scene.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface { HilfeInhalt(seite) } } }
        var t = 0L
        repeat(10) { scene.render(t); t += 50_000_000L }
        val d = File(ordner, "hilfe_${seite.name.lowercase()}.png")
        d.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("Bild: ${d.absolutePath}")
        scene.close()
    }
}
