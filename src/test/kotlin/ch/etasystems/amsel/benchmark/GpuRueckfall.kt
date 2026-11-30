package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.classifier.GpuInferenz
import ch.etasystems.amsel.core.classifier.InferenzWunsch
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import kotlinx.coroutines.runBlocking

/**
 * Prueft den Rueckfall auf die CPU, wenn die NVIDIA-Bibliotheken fehlen (Rechner ohne NVIDIA-Karte).
 * Dafuer in einer Umgebung starten, in der CUDA und cuDNN nicht zu finden sind (ProgramFiles auf
 * einen leeren Ordner, CUDA_PATH leer, PATH ohne NVIDIA). Rechnet 9 s Rauschen mit BirdNET V3,
 * einmal ohne und einmal mit GPU-Wunsch.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.GpuRueckfallKt
 */
fun main() {
    println("ProgramFiles=${System.getenv("ProgramFiles")} CUDA_PATH=${System.getenv("CUDA_PATH")}")
    println("PATH mit NVIDIA: ${System.getenv("PATH").orEmpty().split(';').filter { "nvidia" in it.lowercase() || "cuda" in it.lowercase() }}")
    val rnd = java.util.Random(3)
    val samples = FloatArray(32_000 * 9) { (rnd.nextGaussian() * 0.05).toFloat() }
    for (gpu in listOf(false, true)) {
        val modell = OnnxBirdNetV3(inferenzWunsch = InferenzWunsch(gpu))
        try {
            val fehler = modell.pruefen()
            val start = System.nanoTime()
            val treffer = runBlocking { modell.classify(samples, 32_000, 3f, 0f, 0.99f, 3) }
            println(
                "GPU-Wunsch=$gpu: pruefen=${fehler ?: "ok"}, Zustand=${GpuInferenz.zustand}, " +
                    "${treffer.size} Ergebnisse in ${(System.nanoTime() - start) / 1_000_000} ms"
            )
        } finally {
            modell.close()
        }
    }
}
