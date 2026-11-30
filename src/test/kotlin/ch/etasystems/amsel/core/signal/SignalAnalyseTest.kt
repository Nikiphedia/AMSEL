package ch.etasystems.amsel.core.signal

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SignalAnalyseTest {

    private fun sinus(f: Double, rate: Int, sek: Double, amp: Double = 1.0) =
        FloatArray((rate * sek).toInt()) { (amp * sin(2 * PI * f * it / rate)).toFloat() }

    private fun rmsDb(x: FloatArray): Double {
        val von = x.size / 10; val bis = x.size - von
        var s = 0.0; for (i in von until bis) s += x[i].toDouble() * x[i]
        return 10 * log10(s / (bis - von))
    }

    @Test
    fun `Spektrum - Spitze, Pegel kalibriert, schmales Band`() {
        val rate = 48_000
        val x = sinus(1_234.0, rate, 1.0, amp = 0.5)
        val hann = SignalAnalyse.welch(x, rate, 4096, SpektrumFenster.HANN)
        val k = assertNotNull(SignalAnalyse.kennwerte(hann))
        assertTrue(abs(k.spitzeHz - 1_234.0) < 2.0, "Spitze ${k.spitzeHz}")
        assertTrue(k.band3Db.second - k.band3Db.first < 4 * hann.aufloesungHz, "Band ${k.band3Db}")
        assertTrue(abs(k.quartileHz.second - 1_234.0) < 3 * hann.aufloesungHz)
        // Flat-Top: Pegel auf 0.1 dB genau (Amplitude 0.5 = -6.02 dB)
        val flat = SignalAnalyse.welch(x, rate, 4096, SpektrumFenster.FLAT_TOP)
        val kf = assertNotNull(SignalAnalyse.kennwerte(flat))
        assertTrue(abs(kf.spitzeDb + 6.02) < 0.1, "Pegel ${kf.spitzeDb}")
        assertTrue(hann.mittelungen > 10)
    }

    @Test
    fun `Spektrum eines kurzen Pulses kuerzer als das Fenster`() {
        val x = sinus(5_000.0, 96_000, 0.004)  // 384 Samples, FFT 4096
        val s = SignalAnalyse.welch(x, 96_000, 4096, SpektrumFenster.HANN)
        assertEquals(1, s.mittelungen)
        val k = assertNotNull(SignalAnalyse.kennwerte(s))
        assertTrue(abs(k.spitzeHz - 5_000.0) < 30.0, "Spitze ${k.spitzeHz}")
    }

    @Test
    fun `Grillenartige Pulsfolge - Anzahl, Periode, Dauer, Rate`() {
        val rate = 44_100
        val periode = 0.025; val dauer = 0.010; val anzahl = 20
        val x = FloatArray((rate * (anzahl * periode + 0.05)).toInt())
        for (p in 0 until anzahl) {
            val a = ((0.02 + p * periode) * rate).toInt(); val n = (dauer * rate).toInt()
            for (i in 0 until n) x[a + i] = (0.8 * sin(2 * PI * 4_000.0 * i / rate)).toFloat()
        }
        val rnd = java.util.Random(5)
        for (i in x.indices) x[i] += (rnd.nextGaussian() * 0.005).toFloat()   // leises Rauschen
        val huelle = SignalAnalyse.huellkurve(x, rate, 1.0)
        val pulse = SignalAnalyse.pulse(huelle, rate, schwelleDb = 20.0)
        val st = assertNotNull(SignalAnalyse.pulsStatistik(pulse))
        assertEquals(anzahl, st.anzahl)
        assertTrue(abs(st.periodeMittelMs - 25.0) < 0.5, "Periode ${st.periodeMittelMs}")
        assertTrue(abs(st.dauerMittelMs - 10.0) < 1.5, "Dauer ${st.dauerMittelMs}")
        assertTrue(abs(st.rateHz - 40.0) < 1.0, "Rate ${st.rateHz}")
        assertTrue(st.tastgrad in 0.35..0.5, "Tastgrad ${st.tastgrad}")
    }

    @Test
    fun `Bandpass ohne Verschiebung, Sperre ausserhalb`() {
        val rate = 48_000
        val tief = sinus(1_000.0, rate, 0.5); val hoch = sinus(8_000.0, rate, 0.5)
        val bp = { x: FloatArray -> SignalAnalyse.bandpass(x, rate, 4_000.0, 16_000.0) }
        assertTrue(rmsDb(tief) - rmsDb(bp(tief)) > 30.0, "1 kHz nicht gesperrt")
        assertTrue(abs(rmsDb(hoch) - rmsDb(bp(hoch))) < 1.0, "8 kHz veraendert")
        // Bandgrenze = -3 dB
        val kante = sinus(4_000.0, rate, 0.5)
        val dKante = rmsDb(kante) - rmsDb(bp(kante))
        assertTrue(abs(dKante - 3.0) < 0.5, "an der Bandgrenze ${"%.2f".format(dKante)} dB statt 3")
        // Impuls bleibt an seinem Ort (vorwaerts und rueckwaerts gefiltert)
        val impuls = FloatArray(4_800).also { it[2_400] = 1f }
        val y = SignalAnalyse.bandpass(impuls, rate, 2_000.0, 10_000.0)
        val spitze = y.indices.maxBy { abs(y[it]) }
        assertTrue(abs(spitze - 2_400) <= 2, "Spitze bei $spitze")
    }

    @Test
    fun `Min-Max-Pyramide stimmt mit direkter Suche ueberein`() {
        val rnd = java.util.Random(9)
        val x = FloatArray(1_000_003) { rnd.nextGaussian().toFloat() }
        val p = MinMaxPyramide(x)
        repeat(200) {
            val a = rnd.nextInt(x.size); val b = (a + rnd.nextInt(200_000)).coerceAtMost(x.size)
            if (b > a) {
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                for (i in a until b) { lo = minOf(lo, x[i]); hi = maxOf(hi, x[i]) }
                assertEquals(lo to hi, p.minMax(a, b))
            }
        }
    }

    @Test
    fun `Huellkurve eines Sinus ist sein Effektivwert`() {
        val x = sinus(2_000.0, 48_000, 0.2, amp = 0.6)
        val h = SignalAnalyse.huellkurve(x, 48_000, 5.0)
        assertTrue(abs(h[h.size / 2] - 0.6 / sqrt(2.0)) < 0.01)
    }
}
