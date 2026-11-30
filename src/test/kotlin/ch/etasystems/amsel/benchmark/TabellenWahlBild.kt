package ch.etasystems.amsel.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.core.importer.ImportPlan
import ch.etasystems.amsel.core.importer.ImportSchritt
import ch.etasystems.amsel.core.importer.TabellenVariante
import ch.etasystems.amsel.ui.compare.TabellenWahlDialog
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Zeichnet den Dialog zur Wahl der Rescan-Variante ohne Fenster in ein PNG (erfundene Varianten).
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.TabellenWahlBildKt --args="<ziel.png>"
 */
fun main(args: Array<String>) {
    val ziel = File(args.firstOrNull() ?: "build/tabellen_wahl.png")
    val o = File("Session")
    val varianten = listOf(
        TabellenVariante(File(o, "recording.selections.txt"), null, "Original (im Feld verifiziert)"),
        TabellenVariante(File(o, "recording.rescan-20261129-081500.selections.txt"), "20261129-081500",
            "Rescan 29.11.2026 08:15 - BirdNET V3.0", "Schwelle 0.50, Ueberlappung 0 %, abgebrochen, unvollstaendig (25 % gescannt)", true),
        TabellenVariante(File(o, "recording.rescan-20261128-170000.selections.txt"), "20261128-170000",
            "Rescan 28.11.2026 17:00 - Perch v2", "Schwelle 0.30, Ueberlappung 50 %, 41 Detektionen")
    )
    val plan = ImportPlan(
        "PIROL-Session", "PIROL-Session 2026-11-29_ab12cd: 2 Aufnahme-Segment(e), Erkennungen mit Verifikation",
        listOf(ImportSchritt.AudioLaden(File(o, "recording.wav")), ImportSchritt.RavenTabelle(varianten[0].tabelle)),
        varianten = varianten
    )
    val scene = ImageComposeScene(900, 560, Density(1f))
    scene.setContent {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize())
                TabellenWahlDialog(plan, onImport = { println("Gewaehlt: ${it.schritte.last().datei.name}") }, onAbbrechen = {})
            }
        }
    }
    var t = 0L
    repeat(10) { scene.render(t); t += 50_000_000L }
    ziel.parentFile?.mkdirs()
    ziel.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    println("Bild: ${ziel.absolutePath}")
    scene.close()
}
