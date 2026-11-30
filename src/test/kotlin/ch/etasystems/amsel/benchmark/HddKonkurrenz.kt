package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.audio.AudioDecoder
import ch.etasystems.amsel.core.importer.Vorauslesen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Misst, ob sich der Mehrkanal-Scan und das Vorauslesen im Stapel auf derselben Platte bremsen.
 *
 * Ablauf wie im Stapel: Datei A wird importiert (hier: einmal ganz gelesen, kalt von der Platte),
 * dann liest der Mehrkanal-Scan A abschnittweise mit allen Kanaelen, waehrend das Vorauslesen die
 * naechste Datei B kalt liest. Vergleich mit beidem allein.
 *
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.HddKonkurrenzKt
 *   --args="<B allein> <A> <B gleichzeitig> [<A2> <C>]"
 * Alle Dateien muessen kalt sein (seit dem letzten Neustart nicht gelesen, oder aus dem Cache verdraengt).
 * Mit <A2> <C>: zusaetzlich Mehrkanal-Lesen der kalten Datei A2 gleichzeitig mit dem Vorauslesen
 * der kalten Datei C (Fall: A ist aus dem Cache verdraengt).
 */
fun main(args: Array<String>) {
    require(args.size >= 3) { "Aufruf: <B allein> <A> <B gleichzeitig> [<A2> <C>]" }
    val (bAllein, a, bGleichzeitig) = args.take(3).map { File(it) }
    val a2 = args.getOrNull(3)?.let { File(it) }
    val c = args.getOrNull(4)?.let { File(it) }
    fun mb(bytes: Long, ms: Long) = "%.0f MB/s".format(java.util.Locale.US, bytes / 1e6 / (ms / 1000.0))

    /** Mehrkanal-Lesen wie der Scan: Abschnitte von 10 min, alle Kanaele. */
    fun mehrkanalLesen(datei: File): Pair<Long, Int> {
        val start = System.nanoTime()
        // Bis zum Ende (der Decoder begrenzt auf die Dateilaenge und liefert dann leere Kanaele)
        var von = 0f
        var kanaele = 0
        while (true) {
            val teil = AudioDecoder.decodeRangeAlleKanaele(datei, von, von + 600f).second
            if (teil.isEmpty() || teil[0].isEmpty()) break
            kanaele = teil.size
            von += 600f
        }
        return (System.nanoTime() - start) / 1_000_000 to kanaele
    }

    runBlocking {
        var t = System.nanoTime()
        val n0 = Vorauslesen.lese(listOf(bAllein))
        val vorauslesenAllein = (System.nanoTime() - t) / 1_000_000
        println("Vorauslesen allein (kalt): ${bAllein.name} ${vorauslesenAllein} ms, ${mb(n0, vorauslesenAllein)}")

        t = System.nanoTime()
        val nA = Vorauslesen.lese(listOf(a))
        val importLesen = (System.nanoTime() - t) / 1_000_000
        println("Import-Lesen A (kalt): ${a.name} ${importLesen} ms, ${mb(nA, importLesen)}")

        val (mkAllein, k) = mehrkanalLesen(a)
        println("Mehrkanal-Lesen A allein (warm, $k Kanaele): $mkAllein ms")

        val vor = async(Dispatchers.IO) {
            val s = System.nanoTime(); val n = Vorauslesen.lese(listOf(bGleichzeitig)); n to (System.nanoTime() - s) / 1_000_000
        }
        val mk = async(Dispatchers.IO) { mehrkanalLesen(a).first }
        val mkMit = mk.await()
        val (nB, vorMit) = vor.await()
        println("Gleichzeitig: Mehrkanal-Lesen A (warm) $mkMit ms, Vorauslesen B (kalt) $vorMit ms, ${mb(nB, vorMit)}")

        if (a2 != null && c != null) {
            // Fall: A ist aus dem Cache verdraengt, Scan und Vorauslesen lesen beide kalt von der Platte
            val vor2 = async(Dispatchers.IO) {
                val s = System.nanoTime(); val n = Vorauslesen.lese(listOf(c)); n to (System.nanoTime() - s) / 1_000_000
            }
            val mk2 = async(Dispatchers.IO) { mehrkanalLesen(a2).first }
            val mk2Ms = mk2.await()
            val (nC, vor2Ms) = vor2.await()
            println("Beide kalt gleichzeitig: Mehrkanal-Lesen A2 $mk2Ms ms, Vorauslesen C $vor2Ms ms, ${mb(nC, vor2Ms)}")
        }
    }
}
