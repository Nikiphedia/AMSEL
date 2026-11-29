package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.audio.AudioResampler
import java.util.Locale
import java.util.Random

/**
 * Messlauf: Dauer des Umtaktens auf 32 kHz je Eingangsrate, Rauschen.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.ResampleMessungKt --args="<Sekunden>"
 */
fun main(args: Array<String>) {
    val sekunden = args.firstOrNull()?.toIntOrNull() ?: 600
    val rnd = Random(1)
    for (rate in listOf(44_100, 48_000, 96_000, 192_000, 256_000, 384_000)) {
        val ein = FloatArray(rate * sekunden) { (rnd.nextGaussian() * 0.1).toFloat() }
        AudioResampler.resample(ein.copyOf(rate), rate, 32_000)  // aufwaermen
        val t = System.nanoTime()
        AudioResampler.resample(ein, rate, 32_000)
        val ms = (System.nanoTime() - t) / 1e6
        println(String.format(Locale.US, "%6d Hz: %d s Audio in %.0f ms -> 30 min = %.1f s, Eingang %.0f MB",
            rate, sekunden, ms, ms * 1800 / sekunden / 1000, ein.size * 4 / 1e6))
    }
}
