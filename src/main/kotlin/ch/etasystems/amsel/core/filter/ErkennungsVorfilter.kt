package ch.etasystems.amsel.core.filter

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Vorfilter fuer die Artenerkennung wie in PIROL (InferenceWorker.prepareInput, AudioDspUtils):
 * Hochpass 200 Hz (Butterworth 2. Ordnung, Biquad) gegen Wind und Trittschall, danach jedes
 * Fenster auf Spitze 0.95 normiert. Wirkt nur auf die Kopie fuer die Erkennung.
 */
object ErkennungsVorfilter {

    const val HOCHPASS_HZ = 200f
    const val SPITZE = 0.95f

    /** Hochpass in place (Direct Form II transponiert, Q = 1/sqrt(2)). */
    fun hochpass(samples: FloatArray, sampleRate: Int, grenzeHz: Float = HOCHPASS_HZ) {
        val w0 = 2.0 * PI * grenzeHz / sampleRate
        val alpha = sin(w0) / (2.0 * 0.7071)
        val cosW0 = cos(w0)
        val a0 = 1 + alpha
        val b0 = ((1 + cosW0) / 2 / a0).toFloat()
        val b1 = (-(1 + cosW0) / a0).toFloat()
        val b2 = b0
        val a1 = (-2 * cosW0 / a0).toFloat()
        val a2 = ((1 - alpha) / a0).toFloat()
        var z1 = 0f
        var z2 = 0f
        for (i in samples.indices) {
            val x = samples[i]
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            samples[i] = y
        }
    }

    /** Skaliert so, dass der groesste Betrag [spitze] ist. Reine Stille bleibt unveraendert. */
    fun aufSpitze(samples: FloatArray, spitze: Float = SPITZE) {
        var max = 0f
        for (v in samples) max = maxOf(max, abs(v))
        if (max <= 0f) return
        val faktor = spitze / max
        for (i in samples.indices) samples[i] *= faktor
    }
}
