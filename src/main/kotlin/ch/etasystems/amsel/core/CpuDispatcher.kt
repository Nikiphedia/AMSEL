package ch.etasystems.amsel.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Zentrale Dispatcher fuer CPU-intensive Arbeit in AMSEL.
 * Begrenzt die Parallelitaet um UI-Responsivitaet zu erhalten.
 */
object AmselDispatchers {
    /** Fuer CPU-intensive Arbeit: maximal (Cores - 1) Threads, mindestens 2 */
    val Compute = Dispatchers.Default.limitedParallelism(
        (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(2)
    )
    /**
     * Fuer ONNX-Inferenz: so viele Fenster gleichzeitig wie [Compute] Threads hat.
     * Jeder run() rechnet mit einem Thread (siehe OnnxBirdNetV3.ensureSession).
     */
    val Inference = Dispatchers.Default.limitedParallelism(
        (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(2)
    )
    /**
     * Fuer Inferenz ganz auf der GPU (DFT als Matrix): 4 gleichzeitige run() halten die Karte voll
     * (gemessen RTX 5060 Ti: 4 und 11 gleich schnell), der Rest der CPU bleibt frei.
     */
    val InferenceGpu = Dispatchers.Default.limitedParallelism(4)

    private val hintergrundZaehler = AtomicInteger()

    /** Threads fuer den Scan im Hintergrund: die Haelfte der Kerne, mindestens 1. */
    val HINTERGRUND_THREADS = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)

    /**
     * Fuer ONNX-Inferenz "im Hintergrund" (Einstellung `scanImHintergrund`): halb so viele
     * Threads wie Kerne, Prioritaet "unter normal" (Windows: BELOW_NORMAL). Der Scan dauert laenger,
     * der Rechner bleibt fuer anderes bedienbar. Eigene Threads, weil die Prioritaet sonst auch
     * andere Arbeit von [Dispatchers.Default] traefe. Da run() mit einem Thread rechnet
     * (IntraOp = 1), laeuft die Inferenz auf genau diesen Threads.
     *
     * Gemessen (2026-11-30, 12 Threads, ein anderes Programm hielt die CPU bei 100 %): Inferenz je
     * 30 min normal 46 s, im Hintergrund 431 s. Laeuft anderes unter Volllast, weicht der Scan also
     * fast ganz aus; ohne Fremdlast rechnet er mit halb so vielen Threads.
     */
    val InferenceHintergrund = Executors.newFixedThreadPool(HINTERGRUND_THREADS) { aufgabe ->
        Thread(aufgabe, "amsel-hintergrund-" + hintergrundZaehler.incrementAndGet()).apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 2
        }
    }.asCoroutineDispatcher()
}
