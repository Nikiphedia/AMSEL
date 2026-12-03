package ch.etasystems.amsel.benchmark

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.ui.annotation.AnnotationPanel
import kotlin.random.Random

/**
 * Misst die Erkennungsliste mit vielen Eintraegen (erfundene Ortungstabelle: viele, stark
 * ueberlappende Erkennungen). Je Schritt Zeit fuer ein Bild nach der Aenderung.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.ListenLastMessungKt --args="<anzahl> [<arten>]"
 */
fun main(args: Array<String>) {
    val n = args.getOrNull(0)?.toIntOrNull() ?: 5000
    val artenZahl = args.getOrNull(1)?.toIntOrNull() ?: 3
    val rnd = Random(7)
    val namen = List(artenZahl) { "Genus$it species$it" }
    fun liste(seed: Int) = List(n) { i ->
        val r = Random(seed * 100_003 + i)
        val art = namen[r.nextInt(namen.size)]
        val start = r.nextFloat() * 1800f
        val konf = 0.1f + r.nextFloat() * 0.9f
        Annotation(
            id = "a$i", label = "${art}_${art} (${(konf * 100).toInt()}%)", isBirdNetDetection = true,
            startTimeSec = start, endTimeSec = start + 0.5f + r.nextFloat() * 20f, lowFreqHz = 300f, highFreqHz = 3000f,
            candidates = listOf(SpeciesCandidate("${art}_${art}", art, konf, modell = "sitta"))
        )
    }
    val annotationen = mutableStateOf(liste(1))
    val aktiv = mutableStateOf<String?>(null)
    val scene = ImageComposeScene(320, 900, Density(1f))
    scene.setContent {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface {
                AnnotationPanel(
                    annotations = annotationen.value, activeAnnotationId = aktiv.value, editingLabelId = null,
                    onSelect = { aktiv.value = it }, onDelete = {}, onUpdateLabel = { _, _ -> }, onStartEdit = {}, onStopEdit = {}
                )
            }
        }
    }
    var t = 0L
    fun bild(): Double { val s = System.nanoTime(); scene.render(t); t += 16_000_000L; return (System.nanoTime() - s) / 1e6 }
    fun mittel(name: String, mal: Int = 5, vorher: () -> Unit) {
        val zeiten = List(mal) { vorher(); bild() }
        println("%-42s %8.1f ms (min %.1f, max %.1f)".format(java.util.Locale.US, name, zeiten.average(), zeiten.min(), zeiten.max()))
    }
    println("Eintraege: $n, Arten: $artenZahl")
    println("%-42s %8.1f ms".format(java.util.Locale.US, "erstes Bild", bild()))
    repeat(5) { bild() }
    mittel("Bild ohne Aenderung") { }
    var k = 0
    mittel("andere Erkennung gewaehlt") { aktiv.value = "a${k++ * 37 % n}" }
    var s = 2
    mittel("neue Liste (z.B. nach Bestaetigen)") { annotationen.value = liste(s++) }
    mittel("gleiche Liste, Kopie (neue Instanz)") { annotationen.value = annotationen.value.toList() }
    var j = 0
    mittel("eine Erkennung bestaetigt") {
        val alt = annotationen.value
        val i = (j++ * 7919) % n
        annotationen.value = alt.toMutableList().also { l ->
            l[i] = l[i].copy(candidates = l[i].candidates.map { it.copy(verified = !it.verified) })
        }
    }
    // Zeitanteile ohne Bild: was rechnet die Liste je Aenderung?
    val probe = annotationen.value
    val f = ch.etasystems.amsel.ui.annotation.ListenFilter()
    fun zeit(name: String, block: () -> Unit) { val s0 = System.nanoTime(); repeat(5) { block() }; println("%-42s %8.1f ms".format(java.util.Locale.US, name, (System.nanoTime() - s0) / 5e6)) }
    zeit("  equals zweier gleicher Listen") { check(probe == probe.toList()) }
    zeit("  Gruppieren nach Art") { probe.groupBy { ch.etasystems.amsel.ui.annotation.ListenFilter.artSchluessel(it) } }
    zeit("  Konfidenz aus Label je Eintrag") { probe.forEach { ch.etasystems.amsel.ui.annotation.ListenFilter.konfidenz(it) } }
    zeit("  Filter anwenden (inaktiv)") { f.anwenden(probe) }
    zeit("  Ueberlappungen (wie Panel)") {
        val ids = HashSet<String>(); val sorted = probe.sortedBy { it.startTimeSec }
        for (i in sorted.indices) { for (j2 in i + 1 until sorted.size) { if (sorted[j2].startTimeSec < sorted[i].endTimeSec) { ids.add(sorted[i].id); ids.add(sorted[j2].id) } else break } }
    }
    zeit("  Gruppen komplett (wie Panel)") {
        probe.groupBy { ch.etasystems.amsel.ui.annotation.ListenFilter.artSchluessel(it) }.map { (k, ev) ->
            Triple(k, ev.sortedBy { it.startTimeSec }, ev.maxOfOrNull { ch.etasystems.amsel.ui.annotation.ListenFilter.konfidenz(it) ?: 0f })
        }
    }
    scene.close()
    @Suppress("UNUSED_VARIABLE") val unbenutzt = rnd
}
