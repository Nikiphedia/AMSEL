package ch.etasystems.amsel.core.signal

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Raster wie bei einem Oszilloskop: Zeitbasis in Sekunden je Teilung (10 Teilungen waagrecht) und
 * Amplitude in Vollaussteuerung (FS) je Teilung (8 Teilungen senkrecht, je 4 ueber und unter null),
 * beide in 1-2-5-Schritten.
 */
object OszilloskopRaster {

    const val TEILUNGEN_ZEIT = 10
    const val TEILUNGEN_AMPLITUDE = 8

    /** 1-2-5-Folge von [von] bis [bis] (beide Zehnerpotenzen). */
    private fun folge125(von: Int, bis: Int): DoubleArray =
        (von..bis).flatMap { e -> listOf(1.0, 2.0, 5.0).map { it * 10.0.pow(e) } }.toDoubleArray()

    /** 10 Mikrosekunden bis 5 Sekunden je Teilung. */
    val ZEITBASEN: DoubleArray = folge125(-5, 0)

    /** 0.0001 FS bis 0.5 FS je Teilung (-80 dBFS bis -6 dBFS). */
    val AMPLITUDEN: DoubleArray = folge125(-4, -1) + doubleArrayOf(0.5)

    /** Kleinste Zeitbasis, mit der [dauerSec] ganz auf den Schirm passt (sonst die groesste). */
    fun passendeZeitbasis(dauerSec: Double): Double =
        ZEITBASEN.firstOrNull { it * TEILUNGEN_ZEIT >= dauerSec } ?: ZEITBASEN.last()

    /** Kleinste Amplitude je Teilung, bei der [spitze] (FS) in die oberen 4 Teilungen passt. */
    fun passendeAmplitude(spitze: Double): Double =
        AMPLITUDEN.firstOrNull { it * (TEILUNGEN_AMPLITUDE / 2) >= spitze } ?: AMPLITUDEN.last()

    /**
     * Zeitbasis in sinnvollen Grenzen: mindestens 20 Samples auf dem Schirm, hoechstens die Stufe,
     * die den ganzen Ausschnitt zeigt.
     */
    fun zeitbasisBegrenzen(sProDiv: Double, rate: Int, dauerSec: Double): Double {
        val kleinste = if (rate > 0) ZEITBASEN.firstOrNull { it * TEILUNGEN_ZEIT >= 20.0 / rate } ?: ZEITBASEN.first() else ZEITBASEN.first()
        val groesste = max(kleinste, passendeZeitbasis(dauerSec))
        return sProDiv.coerceIn(kleinste, groesste)
    }

    /**
     * Pegel fuer die automatische Amplitude: das 99.9-%-Quantil des Betrags (hoechstens 200 000
     * Stichproben). Ein einzelner Knacks bestimmt so nicht die Skala; er wird am Rand abgeschnitten.
     */
    fun robusteSpitze(samples: FloatArray): Double {
        if (samples.isEmpty()) return 0.0
        val schritt = max(1, samples.size / 200_000)
        val werte = FloatArray((samples.size + schritt - 1) / schritt) { kotlin.math.abs(samples[it * schritt]) }
        werte.sort()
        return werte[((werte.size - 1) * 0.999).toInt()].toDouble()
    }

    /** Naechster Wert in [stufen] in Richtung [richtung] (+1 groesser, -1 kleiner), am Rand bleibt er. */
    fun schritt(stufen: DoubleArray, wert: Double, richtung: Int): Double {
        val i = stufen.indices.minByOrNull { kotlin.math.abs(log10(stufen[it]) - log10(wert)) } ?: return wert
        return stufen[(i + richtung).coerceIn(0, stufen.size - 1)]
    }

    /** Zeitbasis lesbar: "50 us/div", "2 ms/div", "1 s/div". */
    fun zeitText(sProDiv: Double): String = when {
        sProDiv >= 1.0 -> "${zahl(sProDiv)} s/div"
        sProDiv >= 1e-3 -> "${zahl(sProDiv * 1e3)} ms/div"
        else -> "${zahl(sProDiv * 1e6)} µs/div"
    }

    /** Amplitude je Teilung lesbar, mit dBFS: "0.01 FS/div (-40 dBFS)". */
    fun amplitudeText(fsProDiv: Double): String =
        "${java.math.BigDecimal.valueOf(fsProDiv).stripTrailingZeros().toPlainString()} FS/div (${zahl(20 * log10(fsProDiv))} dBFS)"

    private fun zahl(x: Double): String =
        if (x == Math.rint(x)) x.toLong().toString() else String.format(java.util.Locale.US, "%.1f", x)
}

/** Aufbereitung von Spektren fuer die Anzeige. */
object SpektrumAnzeige {

    /**
     * Glaettung in Bruchteilen einer Oktave ([oktavBruch] = 3 heisst 1/3 Oktave): je Bin der Mittelwert
     * der Leistung ueber f / 2^(1/(2b)) .. f * 2^(1/(2b)). Hohe Frequenzen werden breiter gemittelt als
     * tiefe, wie es das Gehoer und Vogelstimmen-Spektren nahelegen. [oktavBruch] <= 0: unveraendert.
     * Nur fuer die Anzeige: die Spitze eines Tons wandert um bis zu eine halbe Breite nach unten,
     * Kennwerte deshalb aus dem ungeglaetteten Spektrum.
     */
    fun glaetten(s: Spektrum, oktavBruch: Int): Spektrum {
        if (oktavBruch <= 0 || s.pegelDb.size < 3) return s
        val n = s.pegelDb.size
        val leistung = DoubleArray(n) { 10.0.pow(s.pegelDb[it] / 10) }
        val summe = DoubleArray(n + 1)
        for (i in 0 until n) summe[i + 1] = summe[i] + leistung[i]
        val faktor = 2.0.pow(1.0 / (2 * oktavBruch))
        val df = s.aufloesungHz
        val neu = DoubleArray(n) { k ->
            val f = s.frequenzHz[k]
            if (f <= 0 || df <= 0) return@DoubleArray s.pegelDb[k]
            val lo = max(0, kotlin.math.floor(f / faktor / df).toInt())
            val hi = min(n - 1, kotlin.math.ceil(f * faktor / df).toInt())
            val mittel = (summe[hi + 1] - summe[lo]) / (hi - lo + 1)
            10 * log10(mittel + 1e-24)
        }
        return Spektrum(s.frequenzHz, neu, s.fftGroesse, s.mittelungen)
    }

    /**
     * Momentanspektrum um [mitteSec] (ein Fenster der Laenge [fftGroesse], wie ein Spektrumanalysator
     * an der Wiedergabe- oder Cursorposition). null, wenn der Ausschnitt kuerzer als 16 Samples ist.
     */
    fun momentan(samples: FloatArray, rate: Int, mitteSec: Double, fftGroesse: Int, fenster: SpektrumFenster): Spektrum? {
        if (samples.size < 16) return null
        val n = min(fftGroesse, samples.size)
        val mitte = (mitteSec * rate).toInt()
        val a = (mitte - n / 2).coerceIn(0, samples.size - n)
        return SignalAnalyse.welch(samples.copyOfRange(a, a + n), rate, fftGroesse, fenster, 0.0)
    }

    /** Maximum je Bin (Spitzenwert halten); bei anderer Bin-Zahl beginnt es neu. */
    fun maxHalten(bisher: DoubleArray?, neu: Spektrum): DoubleArray =
        if (bisher == null || bisher.size != neu.pegelDb.size) neu.pegelDb.copyOf()
        else DoubleArray(bisher.size) { max(bisher[it], neu.pegelDb[it]) }
}
