package ch.etasystems.amsel.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.ui.sonogram.SonogramToolbar
import ch.etasystems.amsel.ui.theme.AmselTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Zeichnet die Menueleiste ohne Fenster in PNGs: die Leiste allein und je ein offenes Menue.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.MenueBildKt --args="<Ordner> <Breite> <x1,x2,...>"
 * Die x-Werte sind die Klickpunkte der Menuetitel (aus dem ersten Bild abgelesen).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    val ordner = File(args.getOrNull(0) ?: "build/menue").apply { mkdirs() }
    val breite = args.getOrNull(1)?.toIntOrNull() ?: 1280
    val klicks = args.getOrNull(2)?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()

    fun bild(name: String, klickX: Float?) {
        val scene = ImageComposeScene(breite, 560, Density(1f))
        scene.setContent {
            AmselTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        SonogramToolbar(
                            hasAudio = true, selectionMode = false, hasSelection = true, hasActiveAnnotation = true,
                            annotationCount = 3, playbackPositionText = { "00:12.345" },
                            onImport = {}, onToggleSelection = {}, onToggleFilter = {},
                            hasProject = true, projectDirty = true, isSoloMode = true, freqZoom = 2f,
                            speciesCsvEnabled = true
                        )
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        var t = 0L
        repeat(5) { scene.render(t); t += 50_000_000L }
        if (klickX != null) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(klickX, 16f))
            scene.sendPointerEvent(PointerEventType.Press, Offset(klickX, 16f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(klickX, 16f))
            repeat(10) { scene.render(t); t += 50_000_000L }
        }
        val ziel = File(ordner, "$name.png")
        ziel.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("Bild: ${ziel.absolutePath}")
        scene.close()
    }

    bild("leiste_$breite", null)
    klicks.forEachIndexed { i, x -> bild("menue_${breite}_$i", x) }
}
