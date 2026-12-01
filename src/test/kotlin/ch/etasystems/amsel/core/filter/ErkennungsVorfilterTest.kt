package ch.etasystems.amsel.core.filter

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Vorfilter der Erkennung wie PIROL: Hochpass 200 Hz, Spitze 0.95. */
class ErkennungsVorfilterTest {

    private val rate = 32_000

    private fun sinus(hz: Float, sek: Float = 1f) = FloatArray((rate * sek).toInt()) { sin(2 * PI * hz * it / rate).toFloat() * 0.5f }

    /** Spitze nach dem Einschwingen (zweite Haelfte). */
    private fun spitze(s: FloatArray) = s.drop(s.size / 2).maxOf { abs(it) }

    @Test
    fun `Hochpass daempft Wind und laesst Vogelstimmen durch`() {
        val tief = sinus(50f).also { ErkennungsVorfilter.hochpass(it, rate) }
        val grenze = sinus(200f).also { ErkennungsVorfilter.hochpass(it, rate) }
        val vogel = sinus(2000f).also { ErkennungsVorfilter.hochpass(it, rate) }
        // 2. Ordnung: 50 Hz zwei Oktaven unter der Grenze ca. -24 dB
        assertTrue(spitze(tief) < 0.5f * 0.08f, "50 Hz: ${spitze(tief)}")
        // an der Grenze -3 dB
        assertEquals(0.5f * 0.707f, spitze(grenze), 0.02f)
        assertEquals(0.5f, spitze(vogel), 0.01f)
    }

    @Test
    fun `Spitze auf 0,95, Stille bleibt`() {
        val s = sinus(1000f).also { ErkennungsVorfilter.aufSpitze(it) }
        assertEquals(0.95f, s.maxOf { abs(it) }, 1e-4f)
        val still = FloatArray(100)
        ErkennungsVorfilter.aufSpitze(still)
        assertTrue(still.all { it == 0f })
    }
}
