package ch.etasystems.amsel.core.signal

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Raster des Oszilloskops und Aufbereitung des Spektrums im Signal-Fenster. */
class OszilloskopTest {

    @Test
    fun `Zeitbasis und Amplitude in 1-2-5-Schritten`() {
        // 3 s Ausschnitt: 500 ms/div zeigt 5 s, 200 ms/div nur 2 s
        assertEquals(0.5, OszilloskopRaster.passendeZeitbasis(3.0), 1e-12)
        assertEquals(0.01, OszilloskopRaster.passendeZeitbasis(0.1), 1e-12)
        assertEquals(0.2, OszilloskopRaster.schritt(OszilloskopRaster.ZEITBASEN, 0.5, -1), 1e-12)
        assertEquals(1.0, OszilloskopRaster.schritt(OszilloskopRaster.ZEITBASEN, 0.5, 1), 1e-12)
        // Spitze 0.7 FS: 0.2 FS/div (4 Teilungen = 0.8)
        assertEquals(0.2, OszilloskopRaster.passendeAmplitude(0.7), 1e-12)
        assertEquals(0.005, OszilloskopRaster.passendeAmplitude(0.018), 1e-12)
        assertEquals("0.005 FS/div (-46 dBFS)", OszilloskopRaster.amplitudeText(0.005).replace("-46.0", "-46"))
        assertEquals("2 ms/div", OszilloskopRaster.zeitText(0.002))
        assertEquals("50 µs/div", OszilloskopRaster.zeitText(5e-5))
    }

    @Test
    fun `Zeitbasis bleibt in den Grenzen des Ausschnitts`() {
        // 22.05 kHz: mindestens 20 Samples auf 10 Teilungen -> 100 us/div
        assertEquals(1e-4, OszilloskopRaster.zeitbasisBegrenzen(1e-5, 22_050, 3.0), 1e-12)
        // nicht weiter heraus als der ganze Ausschnitt
        assertEquals(0.5, OszilloskopRaster.zeitbasisBegrenzen(5.0, 22_050, 3.0), 1e-12)
        assertEquals(0.01, OszilloskopRaster.zeitbasisBegrenzen(0.01, 22_050, 3.0), 1e-12)
    }

    @Test
    fun `robuste Spitze uebersieht einen einzelnen Knacks`() {
        val x = FloatArray(100_000) { (0.01 * sin(2 * PI * 500.0 * it / 48_000)).toFloat() }
        x[5000] = 0.9f
        val s = OszilloskopRaster.robusteSpitze(x)
        assertTrue(s in 0.009..0.0101, "robuste Spitze $s")
    }

    @Test
    fun `Glaettung behaelt einen Ton und daempft Rauschspitzen`() {
        val rate = 48_000
        val x = FloatArray(rate) { (0.5 * sin(2 * PI * 4000.0 * it / rate)).toFloat() }
        val roh = SignalAnalyse.welch(x, rate, 4096, SpektrumFenster.HANN, 0.5)
        val glatt = SpektrumAnzeige.glaetten(roh, 3)
        val k = assertNotNull(SignalAnalyse.kennwerte(glatt, 150.0))
        // Spitze bleibt innerhalb einer Glaettungsbreite unter dem Ton (Kennwerte deshalb aus dem rohen)
        assertTrue(k.spitzeHz in 4000.0 / Math.pow(2.0, 1.0 / 6) - 50..4050.0, "geglaettet ${k.spitzeHz}")
        assertEquals(4000.0, SignalAnalyse.kennwerte(roh, 150.0)!!.spitzeHz, 15.0)
        // Leistung bleibt erhalten, verteilt sich nur: geglaettete Spitze tiefer als die rohe
        assertTrue(glatt.pegelDb.max() < roh.pegelDb.max())
        assertEquals(roh.pegelDb.size, glatt.pegelDb.size)
        // ohne Glaettung unveraendert
        assertTrue(SpektrumAnzeige.glaetten(roh, 0) === roh)
    }

    @Test
    fun `Momentanspektrum an der Position und Spitzen halten`() {
        val rate = 48_000
        // erste Sekunde 2 kHz, zweite 6 kHz
        val x = FloatArray(2 * rate) { i ->
            val f = if (i < rate) 2000.0 else 6000.0
            (0.5 * sin(2 * PI * f * i / rate)).toFloat()
        }
        val a = assertNotNull(SpektrumAnzeige.momentan(x, rate, 0.5, 2048, SpektrumFenster.HANN))
        val b = assertNotNull(SpektrumAnzeige.momentan(x, rate, 1.5, 2048, SpektrumFenster.HANN))
        assertEquals(2000.0, SignalAnalyse.kennwerte(a)!!.spitzeHz, 50.0)
        assertEquals(6000.0, SignalAnalyse.kennwerte(b)!!.spitzeHz, 50.0)
        // Rand: Fenster wird in den Ausschnitt geschoben
        assertNotNull(SpektrumAnzeige.momentan(x, rate, 0.0, 2048, SpektrumFenster.HANN))
        val halt = SpektrumAnzeige.maxHalten(SpektrumAnzeige.maxHalten(null, a), b)
        val i2 = (2000.0 / a.aufloesungHz).toInt(); val i6 = (6000.0 / a.aufloesungHz).toInt()
        assertTrue(halt[i2] > -20 && halt[i6] > -20, "beide Toene gehalten")
    }
}
