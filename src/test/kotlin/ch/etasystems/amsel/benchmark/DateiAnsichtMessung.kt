package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.ui.compare.DateiAnsicht
import kotlin.random.Random

/**
 * Misst, was combine() im ViewModel je Aenderung (Zoom, Blaettern, Statuszeile) fuer die Annotationen
 * rechnet: bisher Filter + Zaehler je Datei neu, jetzt DateiAnsicht. Dazu der Vergleich zweier
 * UI-States (StateFlow): neue Liste gegen gleiche Instanz.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.DateiAnsichtMessungKt --args="<anzahl> <dateien>"
 */
fun main(args: Array<String>) {
    val n = args.getOrNull(0)?.toIntOrNull() ?: 100_000
    val dateien = args.getOrNull(1)?.toIntOrNull() ?: 50
    val r = Random(3)
    val alle = List(n) { i ->
        val s = r.nextFloat() * 3600f
        Annotation(
            id = "a$i", label = "Strix aluco_Waldkauz (50%)", audioFileId = "d${r.nextInt(dateien)}",
            startTimeSec = s, endTimeSec = s + 2f, lowFreqHz = 300f, highFreqHz = 3000f,
            candidates = listOf(SpeciesCandidate("Strix_aluco_Waldkauz", "Strix aluco", 0.5f, verified = r.nextInt(10) == 0))
        )
    }
    val geladen = (0 until dateien).map { "d$it" }.toSet()
    val aktiv = "d0"

    fun alt(): Pair<List<Annotation>, Map<String, Pair<Int, Int>>> =
        alle.filter { it.audioFileId == aktiv || it.audioFileId.isEmpty() } to geladen.associateWith { id ->
            val f = alle.filter { it.audioFileId == id || (it.audioFileId.isEmpty() && id == aktiv) }
            f.size to f.count { it.verified }
        }

    fun messen(name: String, mal: Int = 20, block: () -> Any) {
        repeat(3) { block() }
        val s = System.nanoTime()
        repeat(mal) { block() }
        println("%-46s %8.2f ms".format(java.util.Locale.US, name, (System.nanoTime() - s) / 1e6 / mal))
    }
    println("Annotationen: $n, Dateien: $dateien")
    messen("bisher: Filter + Zaehler je Aenderung") { alt() }
    val ansicht = DateiAnsicht()
    ansicht.berechne(alle, aktiv, geladen)
    messen("neu: Aenderung ohne neue Annotationen") { ansicht.berechne(alle, aktiv, geladen) }
    var k = 0
    messen("neu: Annotationen geaendert (Bestaetigen)") { ansicht.berechne(if (k++ % 2 == 0) alle.toList() else alle, aktiv, geladen) }
    val a1 = alt().first
    val a2 = alt().first
    messen("UI-State-Vergleich: zwei gleiche neue Listen") { a1 == a2 }
    messen("UI-State-Vergleich: dieselbe Instanz") { a1 == a1 }
}
