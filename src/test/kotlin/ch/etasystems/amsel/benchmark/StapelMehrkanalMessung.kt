package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.audio.AudioDecoder
import ch.etasystems.amsel.core.classifier.GpuInferenz
import ch.etasystems.amsel.core.classifier.InferenzWunsch
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import ch.etasystems.amsel.core.importer.Vorauslesen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Mehrkanal-Scan im Stapel mit und ohne Vorauslesen der naechsten Datei, so wie die App abwechselnd
 * liest und rechnet: Datei A einmal ganz lesen (Import), dann je 10-min-Abschnitt alle Kanaele lesen
 * und jeden Kanal klassifizieren. Mit [B] liest das Vorauslesen B gleichzeitig zum Scan.
 *
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.StapelMehrkanalMessungKt
 *   --args="<Ordner mit cuDNN oder cpu> <A> [<B>]"   (A und B kalt, nicht im Datei-Cache)
 */
fun main(args: Array<String>) {
    val wunsch = if (args[0] == "cpu") InferenzWunsch(false) else InferenzWunsch(true, args[0])
    val a = File(args[1])
    val b = args.getOrNull(2)?.let { File(it) }
    val modell = OnnxBirdNetV3(inferenzWunsch = wunsch)
    modell.pruefen()?.let { error(it) }
    println("Rechnet auf: ${GpuInferenz.zustand}")
    runBlocking {
        var t = System.nanoTime()
        Vorauslesen.lese(listOf(a))
        println("Import-Lesen A: ${(System.nanoTime() - t) / 1_000_000} ms")

        val vor = b?.let { datei ->
            async(Dispatchers.IO) { val s = System.nanoTime(); Vorauslesen.lese(listOf(datei)); (System.nanoTime() - s) / 1_000_000 }
        }
        t = System.nanoTime()
        var lesenNs = 0L
        var von = 0f
        while (true) {
            val l = System.nanoTime()
            val (rate, kanaele) = AudioDecoder.decodeRangeAlleKanaele(a, von, von + 600f)
            lesenNs += System.nanoTime() - l
            if (kanaele.isEmpty() || kanaele[0].isEmpty()) break
            for (k in kanaele) modell.classify(k, rate, 3f, 0f, 0.1f, 0)
            von += 600f
        }
        val scanMs = (System.nanoTime() - t) / 1_000_000
        println("Mehrkanal-Scan A: $scanMs ms, davon Lesen ${lesenNs / 1_000_000} ms" +
            (vor?.let { ", Vorauslesen B gleichzeitig: ${it.await()} ms" } ?: ", ohne Vorauslesen"))
    }
    modell.close()
}
