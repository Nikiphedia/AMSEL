package ch.etasystems.amsel.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class AudioResamplerTest {

    private fun sinus(freqHz: Double, rate: Int, sekunden: Double = 1.0): FloatArray =
        FloatArray((rate * sekunden).toInt()) { i -> sin(2.0 * PI * freqHz * i / rate).toFloat() }

    /** RMS-Pegel in dB ueber die mittleren 80 % (Raender mit Ein-/Ausschwingen ausgenommen). */
    private fun pegelDb(samples: FloatArray): Double {
        val von = samples.size / 10
        val bis = samples.size - von
        var summe = 0.0
        for (i in von until bis) summe += samples[i].toDouble() * samples[i]
        return 10.0 * log10(summe / (bis - von) + 1e-30)
    }

    /** Frequenz aus der Zahl der Nulldurchgaenge im mittleren Bereich. */
    private fun frequenzHz(samples: FloatArray, rate: Int): Double {
        val von = samples.size / 10
        val bis = samples.size - von
        var wechsel = 0
        for (i in von + 1 until bis) if ((samples[i - 1] < 0f) != (samples[i] < 0f)) wechsel++
        return wechsel / 2.0 * rate / (bis - von)
    }

    @Test
    fun `20 kHz wird beim Heruntertakten 48 auf 32 kHz um mindestens 60 dB gedaempft`() {
        val eingang = sinus(20_000.0, 48_000)
        val ausgang = AudioResampler.resample(eingang, 48_000, 32_000)
        val daempfung = pegelDb(eingang) - pegelDb(ausgang)
        assertTrue(daempfung >= 60.0, "Daempfung nur ${"%.1f".format(daempfung)} dB")
    }

    @Test
    fun `Uebergang um Nyquist laesst 15 kHz durch und sperrt 20 kHz weiterhin`() {
        val eingang = sinus(15_000.0, 48_000)
        val normal = pegelDb(eingang) - pegelDb(AudioResampler.resample(eingang, 48_000, 32_000))
        val umNyquist = pegelDb(eingang) - pegelDb(AudioResampler.resample(eingang, 48_000, 32_000, uebergangUmNyquist = true))
        assertTrue(normal >= 3.0, "Vorgabe daempft 15 kHz nur um ${"%.1f".format(normal)} dB")
        assertTrue(umNyquist <= 0.5, "um Nyquist: 15 kHz um ${"%.1f".format(umNyquist)} dB gedaempft")
        val hoch = sinus(20_000.0, 48_000)
        val sperre = pegelDb(hoch) - pegelDb(AudioResampler.resample(hoch, 48_000, 32_000, uebergangUmNyquist = true))
        assertTrue(sperre >= 60.0, "Daempfung bei 20 kHz nur ${"%.1f".format(sperre)} dB")
    }

    @Test
    fun `1 kHz bleibt beim Heruntertakten 48 auf 32 kHz in Pegel und Frequenz erhalten`() {
        val eingang = sinus(1_000.0, 48_000)
        val ausgang = AudioResampler.resample(eingang, 48_000, 32_000)
        assertTrue(abs(pegelDb(ausgang) - pegelDb(eingang)) <= 0.5, "Pegelabweichung zu gross")
        assertTrue(abs(frequenzHz(ausgang, 32_000) - 1_000.0) <= 2.0, "Frequenz ${frequenzHz(ausgang, 32_000)} Hz")
    }

    @Test
    fun `12 kHz bleibt beim Heruntertakten 48 auf 32 kHz erhalten`() {
        val eingang = sinus(12_000.0, 48_000)
        val ausgang = AudioResampler.resample(eingang, 48_000, 32_000)
        assertTrue(abs(pegelDb(ausgang) - pegelDb(eingang)) <= 0.5, "Pegelabweichung zu gross")
    }

    @Test
    fun `Ausgabelaenge entspricht dem Ratenverhaeltnis`() {
        for ((von, nach) in listOf(48_000 to 32_000, 44_100 to 32_000, 16_000 to 32_000, 256_000 to 32_000)) {
            val n = 12_345
            val erwartet = (n.toLong() * nach / von).toInt()
            val ist = AudioResampler.resample(FloatArray(n), von, nach).size
            assertTrue(abs(ist - erwartet) <= 1, "$von -> $nach: $ist statt $erwartet")
        }
    }

    @Test
    fun `gleiche Rate gibt die Eingabe unveraendert zurueck`() {
        val eingang = sinus(1_000.0, 32_000, 0.1)
        assertContentEquals(eingang, AudioResampler.resample(eingang, 32_000, 32_000))
    }

    @Test
    fun `1 kHz bleibt beim Hochtakten 16 auf 32 kHz erhalten`() {
        val eingang = sinus(1_000.0, 16_000)
        val ausgang = AudioResampler.resample(eingang, 16_000, 32_000)
        assertTrue(abs(pegelDb(ausgang) - pegelDb(eingang)) <= 0.5, "Pegelabweichung zu gross")
        assertTrue(abs(frequenzHz(ausgang, 32_000) - 1_000.0) <= 2.0, "Frequenz ${frequenzHz(ausgang, 32_000)} Hz")
    }

    @Test
    fun `96 und 384 kHz auf 32 kHz - Vogelband bleibt, Ultraschall faltet nicht herein`() {
        // Ohne Tiefpass wuerde z.B. ein Fledermausruf bei 40 kHz (Rate 96 k) auf 8 kHz gespiegelt
        for (rate in listOf(96_000, 384_000)) {
            val vogel = sinus(12_000.0, rate)
            val v = AudioResampler.resample(vogel, rate, 32_000)
            assertTrue(abs(pegelDb(v) - pegelDb(vogel)) <= 0.5, "$rate: 12 kHz Pegelabweichung zu gross")
            assertTrue(abs(frequenzHz(v, 32_000) - 12_000.0) <= 5.0, "$rate: Frequenz ${frequenzHz(v, 32_000)} Hz")
            val ultraschall = listOf(20_000.0, 40_000.0) + if (rate > 200_000) listOf(100_000.0, 150_000.0) else emptyList()
            for (f in ultraschall) {
                val ein = sinus(f, rate)
                val daempfung = pegelDb(ein) - pegelDb(AudioResampler.resample(ein, rate, 32_000))
                assertTrue(daempfung >= 60.0, "$rate: $f Hz nur ${"%.1f".format(daempfung)} dB gedaempft")
            }
        }
    }

    @Test
    fun `zweistufig bei 384 und 250 kHz - Bandkanten wie einstufig`() {
        for (rate in listOf(384_000, 250_000)) {
            // Durchlass bis ~14 kHz, Sperre ab 16 kHz (Vorgabe); um Nyquist: 15 kHz durch, 18 kHz gesperrt
            val d14 = pegelDb(sinus(14_000.0, rate)) - pegelDb(AudioResampler.resample(sinus(14_000.0, rate), rate, 32_000))
            assertTrue(abs(d14) <= 1.0, "$rate: 14 kHz um ${"%.2f".format(d14)} dB veraendert")
            val d17 = pegelDb(sinus(17_000.0, rate)) - pegelDb(AudioResampler.resample(sinus(17_000.0, rate), rate, 32_000))
            assertTrue(d17 >= 60.0, "$rate: 17 kHz nur ${"%.1f".format(d17)} dB gedaempft")
            val n15 = pegelDb(sinus(15_000.0, rate)) - pegelDb(AudioResampler.resample(sinus(15_000.0, rate), rate, 32_000, uebergangUmNyquist = true))
            assertTrue(abs(n15) <= 0.5, "$rate um Nyquist: 15 kHz um ${"%.2f".format(n15)} dB veraendert")
            val n18 = pegelDb(sinus(18_000.0, rate)) - pegelDb(AudioResampler.resample(sinus(18_000.0, rate), rate, 32_000, uebergangUmNyquist = true))
            assertTrue(n18 >= 60.0, "$rate um Nyquist: 18 kHz nur ${"%.1f".format(n18)} dB gedaempft")
            // Ausgabelaenge wie beim Verhaeltnis
            val n = 123_457
            assertTrue(abs(AudioResampler.resample(FloatArray(n), rate, 32_000).size - (n.toLong() * 32_000 / rate).toInt()) <= 2)
        }
    }

    @Test
    fun `1 kHz bleibt bei krummem Verhaeltnis 44100 auf 32000 erhalten`() {
        val eingang = sinus(1_000.0, 44_100)
        val ausgang = AudioResampler.resample(eingang, 44_100, 32_000)
        assertTrue(abs(pegelDb(ausgang) - pegelDb(eingang)) <= 0.5, "Pegelabweichung zu gross")
        assertTrue(abs(frequenzHz(ausgang, 32_000) - 1_000.0) <= 2.0, "Frequenz ${frequenzHz(ausgang, 32_000)} Hz")
    }
}
