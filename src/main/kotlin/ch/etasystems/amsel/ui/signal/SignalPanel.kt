package ch.etasystems.amsel.ui.signal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.core.signal.MinMaxPyramide
import ch.etasystems.amsel.core.signal.OszilloskopRaster
import ch.etasystems.amsel.core.signal.Puls
import ch.etasystems.amsel.core.signal.PulsStatistik
import ch.etasystems.amsel.core.signal.SignalAnalyse
import ch.etasystems.amsel.core.signal.Spektrum
import ch.etasystems.amsel.core.signal.SpektrumAnzeige
import ch.etasystems.amsel.core.signal.SpektrumFenster
import ch.etasystems.amsel.core.signal.SpektrumKennwerte
import ch.etasystems.amsel.ui.theme.AmselTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Zeitbereich fuer die Signal-Ansicht (Sekunden in der Aufnahme), Frequenzband der Auswahl falls vorhanden.
 * [kennung] aendert sich mit der Aufnahme, dem Kanal oder den Filtern der Bearbeitung: dann wird neu geladen.
 * [rate] Abtastrate der Aufnahme (begrenzt die Laenge des Ausschnitts), 0 = unbekannt.
 */
data class SignalBereich(
    val startSec: Float, val endSec: Float, val vonHz: Float?, val bisHz: Float?, val quelle: String,
    val kennung: String = "", val rate: Int = 0
)

/** Laengster Ausschnitt in Sekunden. */
private const val MAX_SEKUNDEN = 60f

/**
 * Hoechstens so viele Samples (Speicher und Rechenzeit bei hohen Raten: 60 s bei 48 kHz = 2.9 M,
 * bei 384 kHz waeren es 23 M). Bei hohen Raten wird der Ausschnitt deshalb kuerzer als 60 s.
 */
private const val MAX_SAMPLES = 6_000_000

/** Ohne Band: Kennwerte des Spektrums erst ab dieser Frequenz (Brummen und Wind verdecken sonst die Stimme). */
private const val KENNWERTE_AB_HZ = 150.0

private fun f(x: Double, n: Int) = if (x.isNaN()) "-" else String.format(Locale.US, "%.${n}f", x)
private fun hz(x: Double) = if (x >= 1000) "${f(x / 1000, 2)} kHz" else "${f(x, 0)} Hz"
private fun dbfs(x: Double) = if (x <= 0) "-inf" else f(20 * log10(x), 1)

/** Ergebnis der Aufbereitung eines geladenen Ausschnitts. */
private class Aufbereitet(
    val samples: FloatArray, val rate: Int, val pyramide: MinMaxPyramide, val huelle: FloatArray?,
    val spitze: Float, val effektiv: Double
)

/** Woher das Spektrum kommt. */
private enum class SpektrumQuelle(val text: String) {
    AUSSCHNITT("Ausschnitt gemittelt"), POSITION("An Wiedergabe/Cursor")
}

/**
 * Signal-Ansicht in eigenem Fenster: Oszilloskop und Spektrum des Ausschnitts (Auswahl, Markierung
 * oder Ansicht im Hauptfenster).
 *
 * Oszilloskop mit Zeitbasis (10 Teilungen, s/div) und Amplitude (8 Teilungen, FS/div) in 1-2-5-Schritten.
 * Rad = Zeitbasis um den Mauszeiger, Strg+Rad = Amplitude, Umschalt+Rad = eine Teilung verschieben,
 * Ziehen = Teilbereich (Spektrum und Pulse nur dort), Klick = Cursor A, dann B, Doppelklick = Auto.
 *
 * Spektrum: gemittelt ueber den Ausschnitt bzw. Teilbereich (Welch) oder momentan an der
 * Wiedergabe-/Cursorposition mit Spitzenwert halten; Glaettung in Oktavbruchteilen; dBFS-Achse.
 */
@Composable
fun SignalFenster(
    bereich: SignalBereich?,
    laden: suspend (startSec: Float, endSec: Float, mitBearbeitung: Boolean) -> AudioSegment?,
    wiedergabeSec: State<Float>,
    onExport: (vorschlag: String, inhalt: () -> String) -> Unit,
    onAbspielen: () -> Unit,
    onSchliessen: () -> Unit
) {
    var tippt by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = onSchliessen,
        title = "AMSEL — Signal (Oszilloskop und Spektrum)",
        state = rememberWindowState(size = DpSize(1450.dp, 900.dp)),
        // Leertaste = Abspielen/Pause im Hauptfenster, ausser beim Tippen in einem Zahlenfeld
        onPreviewKeyEvent = { e ->
            if (e.key != Key.Spacebar || tippt) false
            else { if (e.type == KeyEventType.KeyUp) onAbspielen(); true }
        }
    ) {
        AmselTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                SignalInhalt(bereich, laden, wiedergabeSec, onExport, onTippt = { tippt = it })
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SignalInhalt(
    bereich: SignalBereich?,
    laden: suspend (startSec: Float, endSec: Float, mitBearbeitung: Boolean) -> AudioSegment?,
    wiedergabeSec: State<Float>,
    onExport: (vorschlag: String, inhalt: () -> String) -> Unit,
    onTippt: (Boolean) -> Unit = {}
) {
    var teilung by remember { mutableFloatStateOf(0.55f) }

    // Einstellungen
    var mitBearbeitung by remember { mutableStateOf(false) }
    // AC-Kopplung: Gleichanteil abziehen (viele Rekorder haben einen kleinen Versatz)
    var acKopplung by remember { mutableStateOf(true) }
    var bandAn by remember { mutableStateOf(true) }
    var bandVonText by remember { mutableStateOf("") }
    var bandBisText by remember { mutableStateOf("") }
    var huelleAn by remember { mutableStateOf(false) }
    var huelleMsText by remember { mutableStateOf("2") }
    var pulseAn by remember { mutableStateOf(false) }
    var schwelleText by remember { mutableStateOf("20") }
    var pauseText by remember { mutableStateOf("2") }
    var fftGroesse by remember { mutableIntStateOf(2048) }
    var fenster by remember { mutableStateOf(SpektrumFenster.HANN) }
    var ueberlappung by remember { mutableDoubleStateOf(0.5) }
    var logFrequenz by remember { mutableStateOf(false) }
    var dbBereich by remember { mutableDoubleStateOf(80.0) }
    var glaettung by remember { mutableIntStateOf(12) }
    var nullBezug by remember { mutableStateOf(false) }
    var quelle by remember { mutableStateOf(SpektrumQuelle.AUSSCHNITT) }
    var halten by remember { mutableStateOf(false) }
    var haltWerte by remember { mutableStateOf<DoubleArray?>(null) }

    // Band aus der Auswahl uebernehmen, wenn sich der Bereich aendert
    LaunchedEffect(bereich?.vonHz, bereich?.bisHz) {
        if (bereich?.vonHz != null && bereich.bisHz != null) {
            bandVonText = f(bereich.vonHz / 1000.0, 2); bandBisText = f(bereich.bisHz / 1000.0, 2)
        } else { bandVonText = ""; bandBisText = "" }
    }

    // Laden (verzoegert, damit Ziehen der Auswahl nicht jedes Mal laedt)
    var segment by remember { mutableStateOf<AudioSegment?>(null) }
    var meldung by remember { mutableStateOf("") }
    var geladenVon by remember { mutableFloatStateOf(0f) }
    // Ansicht behalten, wenn nur die Ansicht im Hauptfenster weiterlaeuft (z.B. beim Abspielen) oder die
    // Bearbeitung umgeschaltet wird; neue Auswahl oder Markierung: Auto
    var behalten by remember { mutableStateOf(false) }
    var altBeginn by remember { mutableDoubleStateOf(0.0) }
    var letzteQuelle by remember { mutableStateOf("") }
    LaunchedEffect(bereich?.startSec, bereich?.endSec, bereich?.kennung, mitBearbeitung) {
        val b = bereich ?: run { segment = null; meldung = "Keine Aufnahme"; return@LaunchedEffect }
        delay(250)
        val hoechstens = if (b.rate > 0) min(MAX_SEKUNDEN, MAX_SAMPLES.toFloat() / b.rate) else MAX_SEKUNDEN
        val ende = min(b.endSec, b.startSec + hoechstens)
        meldung = if (b.endSec - b.startSec > hoechstens) "nur die ersten ${f(hoechstens.toDouble(), 1)} s" else ""
        val neu = try {
            laden(b.startSec, ende, mitBearbeitung).also { if (it == null || it.samples.isEmpty()) meldung = "Kein Audio in diesem Bereich" }
        } catch (e: Exception) { meldung = "Laden: ${e.message}"; null }
        val quelleJetzt = b.kennung + "|" + (if (b.quelle == "Ansicht") "Ansicht" else "${b.quelle}|${b.startSec}|${b.endSec}")
        behalten = segment != null && quelleJetzt == letzteQuelle
        letzteQuelle = quelleJetzt
        altBeginn = geladenVon.toDouble()
        geladenVon = b.startSec
        segment = neu
    }

    val bandVon = bandVonText.replace(',', '.').toDoubleOrNull()?.times(1000)
    val bandBis = bandBisText.replace(',', '.').toDoubleOrNull()?.times(1000)
    val huelleMs = huelleMsText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.05, 200.0) ?: 2.0
    // Band wirkt nur, wenn mindestens eine Grenze gilt und "von" unter "bis" liegt
    val bandVerkehrt = bandVon != null && bandBis != null && bandVon >= bandBis
    val bandAktiv = bandAn && (bandVon != null || bandBis != null) && !bandVerkehrt

    // Aufbereiten: Bandpass, Pyramide, Huellkurve, Spitze und Effektivwert
    var auf by remember { mutableStateOf<Aufbereitet?>(null) }
    LaunchedEffect(segment, bandAktiv, bandVon, bandBis, huelleAn, huelleMs, acKopplung) {
        val s = segment ?: run { auf = null; return@LaunchedEffect }
        auf = withContext(Dispatchers.Default) {
            val roh = if (acKopplung) {
                val mittel = s.samples.fold(0.0) { m, v -> m + v } / max(1, s.samples.size)
                FloatArray(s.samples.size) { (s.samples[it] - mittel).toFloat() }
            } else s.samples
            val x = if (bandAktiv)
                SignalAnalyse.bandpass(roh, s.sampleRate, bandVon ?: 0.0, bandBis ?: Double.MAX_VALUE) else roh
            var spitze = 0f
            var quadrate = 0.0
            for (v in x) { spitze = max(spitze, abs(v)); quadrate += v.toDouble() * v }
            Aufbereitet(x, s.sampleRate, MinMaxPyramide(x),
                if (huelleAn) SignalAnalyse.huellkurve(x, s.sampleRate, huelleMs) else null,
                spitze, kotlin.math.sqrt(quadrate / max(1, x.size)))
        }
    }

    // Oszilloskop: Zeitbasis (s/div), linker Rand (s im Ausschnitt), Amplitude (FS/div)
    val dauer = auf?.let { it.samples.size.toDouble() / it.rate } ?: 0.0
    var zeitbasis by remember { mutableDoubleStateOf(0.1) }
    var zeitVon by remember { mutableDoubleStateOf(0.0) }
    var ampProDiv by remember { mutableDoubleStateOf(0.1) }
    var teil by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var cursorA by remember { mutableStateOf<Double?>(null) }
    var cursorB by remember { mutableStateOf<Double?>(null) }
    val spanne = zeitbasis * OszilloskopRaster.TEILUNGEN_ZEIT
    fun auto() {
        val a = auf ?: return
        zeitbasis = OszilloskopRaster.passendeZeitbasis(dauer); zeitVon = 0.0
        ampProDiv = OszilloskopRaster.passendeAmplitude(OszilloskopRaster.robusteSpitze(a.samples))
    }
    /** Zeitbasis eine Stufe kleiner/groesser, in den Grenzen des Ausschnitts. */
    fun naechsteZeitbasis(richtung: Int): Double = OszilloskopRaster.zeitbasisBegrenzen(
        OszilloskopRaster.schritt(OszilloskopRaster.ZEITBASEN, zeitbasis, richtung), auf?.rate ?: 0, dauer)
    fun setzeZeitVon(v: Double) { zeitVon = v.coerceIn(0.0, max(0.0, dauer - zeitbasis * OszilloskopRaster.TEILUNGEN_ZEIT)) }
    // Neuer Ausschnitt, sobald seine Aufbereitung da ist: gleiche Quelle = Zeitbasis, Amplitude und Lage
    // (in Aufnahmezeit) behalten, sonst Auto. Bandwechsel behaelt ohnehin alles.
    var ansichtFuer by remember { mutableStateOf<AudioSegment?>(null) }
    LaunchedEffect(auf) {
        val a = auf
        if (a != null && ansichtFuer !== segment) {
            ansichtFuer = segment
            if (behalten) {
                val versatz = altBeginn - geladenVon  // alte Zeit im Ausschnitt + versatz = neue
                zeitbasis = OszilloskopRaster.zeitbasisBegrenzen(zeitbasis, a.rate, dauer)
                setzeZeitVon(zeitVon + versatz)
                cursorA = cursorA?.plus(versatz)?.takeIf { it in 0.0..dauer }
                cursorB = cursorB?.plus(versatz)?.takeIf { it in 0.0..dauer }
                teil = teil?.let { (v, b) -> (v + versatz) to (b + versatz) }?.takeIf { it.first >= 0 && it.second <= dauer }
            } else {
                auto(); teil = null; cursorA = null; cursorB = null
            }
            haltWerte = null
        }
    }

    // Wiedergabe: Oszilloskop blaettert mit (Linie verlaesst den Schirm: naechste Seite), im Modus
    // "An Wiedergabe" auch das Spektrum. Gelesen in einer Coroutine bzw. beim Zeichnen, nicht beim
    // Aufbau: sonst baut sich das ganze Fenster in jedem Bild neu auf (Stocken beim Abspielen).
    var folgen by remember { mutableStateOf(true) }
    var wiedergabePos by remember { mutableDoubleStateOf(Double.NaN) }
    // Das Hauptfenster uebergibt beim Start der Wiedergabe ein neues State-Objekt: immer das aktuelle lesen
    val aktuelleWiedergabe by rememberUpdatedState(wiedergabeSec)
    LaunchedEffect(auf, folgen, quelle) {
        val a = auf ?: run { wiedergabePos = Double.NaN; return@LaunchedEffect }
        val d = a.samples.size.toDouble() / a.rate
        snapshotFlow { aktuelleWiedergabe.value }.collect { w ->
            val p = (w - geladenVon).toDouble()
            val drin = p in 0.0..d
            if (folgen && drin) {
                val sp = zeitbasis * OszilloskopRaster.TEILUNGEN_ZEIT
                if (p < zeitVon || p > zeitVon + sp) zeitVon = (p - sp * 0.05).coerceIn(0.0, max(0.0, d - sp))
            }
            // Spektrum an der Wiedergabe: auf 20 ms gerastert, hoechstens 50 neue Spektren je Sekunde
            val gerastert = if (quelle == SpektrumQuelle.POSITION && drin) Math.round(p * 50) / 50.0 else Double.NaN
            if (!(gerastert.isNaN() && wiedergabePos.isNaN()) && gerastert != wiedergabePos) wiedergabePos = gerastert
        }
    }

    // Pulse (nur auf Wunsch: auf Rauschen liefert die Schwelle unter der Spitze Scheinpulse)
    val schwelle = schwelleText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 80.0) ?: 20.0
    val pause = pauseText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1000.0) ?: 2.0
    var pulse by remember { mutableStateOf<List<Puls>>(emptyList()) }
    LaunchedEffect(auf, pulseAn, schwelle, pause) {
        val a = auf
        pulse = if (a == null || !pulseAn) emptyList() else withContext(Dispatchers.Default) {
            val h = a.huelle ?: SignalAnalyse.huellkurve(a.samples, a.rate, huelleMs)
            SignalAnalyse.pulse(h, a.rate, schwelle, minPauseMs = pause)
        }
    }
    val pulseImTeil = teil?.let { (von, bis) -> pulse.filter { it.startSec >= von && it.endSec <= bis } } ?: pulse
    val pulsStat = SignalAnalyse.pulsStatistik(pulseImTeil)

    // Spektrum
    val spielt = !wiedergabePos.isNaN()
    val position = when {
        spielt -> wiedergabePos
        cursorA != null -> cursorA!!
        else -> zeitVon + spanne / 2
    }
    val positionGerastert = Math.round(position * 50)
    var rohSpektrum by remember { mutableStateOf<Spektrum?>(null) }
    LaunchedEffect(auf, teil, fftGroesse, fenster, ueberlappung, quelle, if (quelle == SpektrumQuelle.POSITION) positionGerastert else 0L) {
        val a = auf ?: run { rohSpektrum = null; return@LaunchedEffect }
        if (quelle == SpektrumQuelle.POSITION) {
            rohSpektrum = withContext(Dispatchers.Default) { SpektrumAnzeige.momentan(a.samples, a.rate, position, fftGroesse, fenster) }
            return@LaunchedEffect
        }
        val (von, bis) = teil ?: (0.0 to dauer)
        val i0 = (von * a.rate).toInt().coerceIn(0, a.samples.size); val i1 = (bis * a.rate).toInt().coerceIn(i0, a.samples.size)
        if (i1 - i0 < 16) { rohSpektrum = null; return@LaunchedEffect }
        // Beim Ziehen des Teilbereichs kommt je Mausbewegung ein neuer Wert: erst rechnen, wenn er ruht
        if (teil != null) delay(80)
        rohSpektrum = withContext(Dispatchers.Default) {
            SignalAnalyse.welch(a.samples.copyOfRange(i0, i1), a.rate, fftGroesse, fenster, ueberlappung)
        }
    }
    val spektrum = remember(rohSpektrum, glaettung) { rohSpektrum?.let { SpektrumAnzeige.glaetten(it, glaettung) } }
    LaunchedEffect(spektrum, halten) {
        val s = spektrum
        haltWerte = if (!halten || s == null) null else SpektrumAnzeige.maxHalten(haltWerte, s)
    }
    val kennwerte = remember(rohSpektrum, bandAktiv, bandVon, bandBis) {
        // Aus dem ungeglaetteten Spektrum: die Glaettung verschiebt die Spitze zu tieferen Frequenzen
        val s = rohSpektrum ?: return@remember null
        if (bandAktiv) SignalAnalyse.kennwerte(s, bandVon ?: 0.0, bandBis ?: Double.MAX_VALUE)
        else SignalAnalyse.kennwerte(s, KENNWERTE_AB_HZ)
    }

    // Ansicht des Spektrums (Hz)
    val nyquist = (auf?.rate ?: 48000) / 2.0
    var fVon by remember { mutableDoubleStateOf(0.0) }
    var fBis by remember { mutableDoubleStateOf(24000.0) }
    LaunchedEffect(nyquist) { fVon = 0.0; fBis = nyquist }

    val messer = rememberTextMeasurer()
    val achsenStil = TextStyle(color = Color(0xFFB8B8B8), fontSize = 11.sp)
    val farbeWelle = Color(0xFF7FD4FF)
    val farbeHuelle = Color(0xFFFFB74D)
    val farbePuls = Color(0xFF81C784)
    val farbeCursor = Color(0xFFE57373)
    val farbeHalten = Color(0xFFFFD54F)

    var hoeheGesamt by remember { mutableFloatStateOf(600f) }
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(6.dp)
        .onSizeChanged { hoeheGesamt = it.height.toFloat().coerceAtLeast(1f) }) {
        // --- Kopf: Quelle und gemeinsame Einstellungen ---
        Leiste {
            val b = bereich
            Text(
                if (b == null) "Signal" else "${b.quelle}: ${f(b.startSec.toDouble(), 3)} bis ${f(b.endSec.toDouble(), 3)} s" +
                    (if (meldung.isNotEmpty()) " ($meldung)" else ""),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary
            )
            Haken("Bearbeitung", mitBearbeitung) { mitBearbeitung = it }
            Haken("Band", bandAn) { bandAn = it }
            Zahl(bandVonText, { bandVonText = it }, "von kHz", onTippt)
            Zahl(bandBisText, { bandBisText = it }, "bis kHz", onTippt)
            if (bandAn && bandVerkehrt) Text("von >= bis: Band aus", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFA000))
        }

        // --- Oszilloskop ---
        Leiste {
            Text("Oszilloskop", style = MaterialTheme.typography.titleSmall)
            Stufe("Zeitbasis", OszilloskopRaster.zeitText(zeitbasis),
                onKleiner = { val m = zeitVon + spanne / 2; zeitbasis = naechsteZeitbasis(-1); setzeZeitVon(m - zeitbasis * 5) },
                onGroesser = { val m = zeitVon + spanne / 2; zeitbasis = naechsteZeitbasis(1); setzeZeitVon(m - zeitbasis * 5) })
            Stufe("Amplitude", OszilloskopRaster.amplitudeText(ampProDiv),
                onKleiner = { ampProDiv = OszilloskopRaster.schritt(OszilloskopRaster.AMPLITUDEN, ampProDiv, -1) },
                onGroesser = { ampProDiv = OszilloskopRaster.schritt(OszilloskopRaster.AMPLITUDEN, ampProDiv, 1) })
            TextButton(onClick = { auto(); teil = null }) { Text("Auto") }
            Haken("Wiedergabe folgen", folgen) { folgen = it }
            Haken("AC-Kopplung", acKopplung) { acKopplung = it }
            Haken("Hüllkurve", huelleAn) { huelleAn = it }
            Zahl(huelleMsText, { huelleMsText = it }, "ms", onTippt)
            Haken("Pulse", pulseAn) { pulseAn = it }
            Zahl(schwelleText, { schwelleText = it }, "dB unter Spitze", onTippt)
            Zahl(pauseText, { pauseText = it }, "ms Pause", onTippt)
        }
        Box(modifier = Modifier.weight(teilung).fillMaxWidth()) {
            val a = auf
            Canvas(
                modifier = Modifier.fillMaxSize().background(Color(0xFF0E1110))
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        val ch = e.changes.first()
                        if (a == null || dauer <= 0.0) return@onPointerEvent  // noch nichts geladen
                        val richtung = if (ch.scrollDelta.y > 0) 1 else -1
                        val breite = size.width - OSZI_LINKS
                        when {
                            e.keyboardModifiers.isCtrlPressed ->
                                ampProDiv = OszilloskopRaster.schritt(OszilloskopRaster.AMPLITUDEN, ampProDiv, richtung)
                            e.keyboardModifiers.isShiftPressed -> setzeZeitVon(zeitVon + richtung * zeitbasis)
                            else -> {
                                // Zeit unter dem Mauszeiger bleibt stehen
                                val anteil = ((ch.position.x - OSZI_LINKS) / breite).toDouble().coerceIn(0.0, 1.0)
                                val t = zeitVon + spanne * anteil
                                zeitbasis = naechsteZeitbasis(richtung)
                                setzeZeitVon(t - zeitbasis * OszilloskopRaster.TEILUNGEN_ZEIT * anteil)
                            }
                        }
                        ch.consume()
                    }
                    .pointerInput(dauer, zeitVon, zeitbasis) {
                        detectTapGestures(
                            onTap = { p ->
                                val t = zeitVon + spanne * ((p.x - OSZI_LINKS) / (size.width - OSZI_LINKS)).coerceIn(0f, 1f)
                                if (cursorA == null || cursorB != null) { cursorA = t; cursorB = null } else cursorB = t
                            },
                            onDoubleTap = { auto(); teil = null; cursorA = null; cursorB = null }
                        )
                    }
                    .pointerInput(dauer, zeitVon, zeitbasis) {
                        var start = 0.0
                        fun zeit(x: Float) = zeitVon + spanne * ((x - OSZI_LINKS) / (size.width - OSZI_LINKS)).coerceIn(0f, 1f)
                        detectDragGestures(
                            onDragStart = { p -> start = zeit(p.x) },
                            onDrag = { ch, _ ->
                                val t = zeit(ch.position.x)
                                teil = if (abs(t - start) / spanne * size.width > 3) min(start, t) to max(start, t) else null
                            }
                        )
                    }
            ) {
                zeichneOszilloskop(a, zeitVon, zeitbasis, ampProDiv, teil, pulse, cursorA, cursorB,
                    (wiedergabeSec.value - geladenVon).toDouble(), messer, achsenStil, farbeWelle, farbeHuelle, farbePuls, farbeCursor)
            }
            if (a == null) Text(if (meldung.isNotEmpty()) meldung else "laden...", modifier = Modifier.align(Alignment.Center), color = Color.Gray)
        }
        // Position, wenn der Schirm nicht den ganzen Ausschnitt zeigt
        if (dauer > spanne * 1.0001) {
            Slider(
                value = zeitVon.toFloat(), onValueChange = { setzeZeitVon(it.toDouble()) },
                valueRange = 0f..(dauer - spanne).toFloat(), modifier = Modifier.fillMaxWidth().height(22.dp)
            )
        }

        // Trenner (Hoehe Oszilloskop zu Spektrum ziehen)
        Box(
            modifier = Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.outlineVariant)
                .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.N_RESIZE_CURSOR)))
                .pointerInput(Unit) { detectVerticalDragGestures { _, d -> teilung = (teilung + d / hoeheGesamt).coerceIn(0.2f, 0.8f) } }
        )

        // --- Spektrum ---
        Leiste {
            Text("Spektrum", style = MaterialTheme.typography.titleSmall)
            for (q in SpektrumQuelle.entries) {
                FilterChip(selected = quelle == q, onClick = { quelle = q; haltWerte = null },
                    label = { Text(q.text, style = MaterialTheme.typography.labelMedium) })
            }
            if (quelle == SpektrumQuelle.POSITION) {
                Haken("Spitzen halten", halten) { halten = it; haltWerte = null }
            }
            Auswahl("FFT", fftGroesse.toString(), listOf(256, 512, 1024, 2048, 4096, 8192, 16384, 32768).map { it.toString() to { fftGroesse = it; haltWerte = null } })
            Auswahl("Fenster", fenster.anzeige, SpektrumFenster.entries.map { it.anzeige to { fenster = it } })
            if (quelle == SpektrumQuelle.AUSSCHNITT) {
                Auswahl("Überlappung", "${(ueberlappung * 100).toInt()} %", listOf(0.0, 0.5, 0.75, 0.875).map { "${(it * 100).toInt()} %" to { ueberlappung = it } })
            }
            Auswahl("Glättung", glaettungText(glaettung), listOf(0, 24, 12, 6, 3).map { glaettungText(it) to { glaettung = it; haltWerte = null } })
            Auswahl("Dynamik", "${dbBereich.toInt()} dB", listOf(40.0, 60.0, 80.0, 100.0, 120.0).map { "${it.toInt()} dB" to { dbBereich = it } })
            Haken("Oben 0 dBFS", nullBezug) { nullBezug = it }
            Haken("log f", logFrequenz) { logFrequenz = it }
        }
        Box(modifier = Modifier.weight(1f - teilung).fillMaxWidth()) {
            var maus by remember { mutableStateOf<Offset?>(null) }
            Canvas(
                modifier = Modifier.fillMaxSize().background(Color(0xFF0E1110))
                    .onPointerEvent(PointerEventType.Move) { maus = it.changes.first().position }
                    .onPointerEvent(PointerEventType.Exit) { maus = null }
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        val ch = e.changes.first()
                        // Diagramm beginnt rechts der dB-Achse (SPEKTRUM_LINKS), wie in zeichneSpektrum
                        val x = ((ch.position.x - SPEKTRUM_LINKS) / (size.width - SPEKTRUM_LINKS)).toDouble().coerceIn(0.0, 1.0)
                        val mitte = xZuHz(x, fVon, fBis, logFrequenz)
                        val faktor = if (ch.scrollDelta.y > 0) 1.25 else 0.8
                        if (logFrequenz) {
                            val lv = ln(max(fVon, 10.0)); val lb = ln(fBis); val lm = ln(max(mitte, 10.0))
                            val nv = lm - (lm - lv) * faktor; val nb = lm + (lb - lm) * faktor
                            // Mindestens 10 Hz breit und ganz unter Nyquist
                            fVon = kotlin.math.exp(nv).coerceIn(0.0, max(0.0, nyquist - 10)); fBis = kotlin.math.exp(nb).coerceIn(fVon + 10, max(fVon + 10, nyquist))
                        } else {
                            val neu = ((fBis - fVon) * faktor).coerceIn(50.0, nyquist)
                            var v = mitte - neu * x; v = v.coerceIn(0.0, max(0.0, nyquist - neu)); fVon = v; fBis = v + neu
                        }
                        ch.consume()
                    }
                    .pointerInput(nyquist) { detectTapGestures(onDoubleTap = { fVon = 0.0; fBis = nyquist }) }
            ) {
                zeichneSpektrum(spektrum, haltWerte, kennwerte, fVon, fBis, logFrequenz, dbBereich, nullBezug,
                    if (bandAktiv) bandVon else null, if (bandAktiv) bandBis else null, maus, messer, achsenStil,
                    farbeWelle, farbeHuelle, farbeCursor, farbeHalten,
                    if (quelle == SpektrumQuelle.POSITION) "an ${f(position * 1000, 0)} ms" + (if (spielt) " (Wiedergabe)" else "") else
                        if (teil != null) "Teilbereich" else "ganzer Ausschnitt")
            }
        }

        // --- Messwerte ---
        val zeile = messzeile(auf, dauer, teil, cursorA, cursorB, pulsStat, kennwerte, bandAktiv)
        Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(zeile, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f), maxLines = 3)
            TextButton(onClick = {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(zeile), null)
            }) { Text("Kopieren") }
            TextButton(onClick = { onExport("pulse") { pulsCsv(pulseImTeil, geladenVon.toDouble()) } }, enabled = pulseImTeil.isNotEmpty()) { Text("Pulse CSV") }
            TextButton(onClick = { spektrum?.let { s -> onExport("spektrum") { spektrumCsv(s) } } }, enabled = spektrum != null) { Text("Spektrum CSV") }
        }
        Text(
            "Oszilloskop: Rad = Zeitbasis, Strg+Rad = Amplitude, Umschalt+Rad = verschieben, Ziehen = Teilbereich, Klick = Cursor A/B, " +
                "Doppelklick = Auto. Spektrum: Rad = Frequenzzoom, Doppelklick = ganz. Leertaste = Abspielen im Hauptfenster.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2
        )
    }
}

private fun glaettungText(b: Int) = if (b <= 0) "aus" else "1/$b Oktave"

@Composable
private fun Leiste(inhalt: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = inhalt
    )
}

/** Wert mit Pfeilen fuer die naechste kleinere oder groessere Stufe. */
@Composable
private fun Stufe(titel: String, wert: String, onKleiner: () -> Unit, onGroesser: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$titel ", style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = onKleiner, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(28.dp)) { Text("◀") }
        Text(wert, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        TextButton(onClick = onGroesser, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.height(28.dp)) { Text("▶") }
    }
}

@Composable
private fun Haken(text: String, an: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = an, onCheckedChange = onChange, modifier = Modifier.size(28.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Zahl(wert: String, onChange: (String) -> Unit, einheit: String, onTippt: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = wert, onValueChange = { t -> onChange(t.filter { it.isDigit() || it == '.' || it == ',' }) },
            singleLine = true,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp),
            modifier = Modifier.width(48.dp).onFocusChanged { onTippt(it.isFocused) }
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 3.dp, vertical = 3.dp)
        )
        Text(" $einheit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Auswahl(titel: String, wert: String, eintraege: List<Pair<String, () -> Unit>>) {
    var offen by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { offen = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("$titel: $wert ▾", style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            for ((text, wahl) in eintraege) DropdownMenuItem(text = { Text(text) }, onClick = { wahl(); offen = false })
        }
    }
}

/** Schritt fuer Achsenteilung: 1, 2 oder 5 mal Zehnerpotenz, etwa [ziel] Striche. */
private fun schritt(spanne: Double, ziel: Int): Double {
    if (spanne <= 0) return 1.0
    val roh = spanne / ziel
    val p = 10.0.pow(floor(log10(roh)))
    val m = roh / p
    return p * when { m < 1.5 -> 1.0; m < 3.5 -> 2.0; m < 7.5 -> 5.0; else -> 10.0 }
}

/** Zeit an einer Teilung, in der Einheit der Zeitbasis. */
private fun zeitBeschriftung(sek: Double, zeitbasis: Double): String = when {
    zeitbasis >= 1.0 -> "${f(sek, 0)} s"
    zeitbasis >= 0.1 -> "${f(sek, 1)} s"
    zeitbasis >= 1e-3 -> "${f(sek * 1000, if (zeitbasis >= 0.01) 0 else 1)} ms"
    else -> "${f(sek * 1000, 2)} ms"
}

private fun DrawScope.text(messer: TextMeasurer, s: String, x: Float, y: Float, stil: TextStyle) {
    val l = messer.measure(s, stil)
    drawText(l, topLeft = Offset(x.coerceIn(0f, max(0f, size.width - l.size.width)), y.coerceIn(0f, max(0f, size.height - l.size.height))))
}

/** Breite der Amplitudenachse links im Oszilloskop (Pixel). */
private const val OSZI_LINKS = 58f

private fun DrawScope.zeichneOszilloskop(
    a: Aufbereitet?, von: Double, zeitbasis: Double, ampProDiv: Double, teil: Pair<Double, Double>?, pulse: List<Puls>,
    cursorA: Double?, cursorB: Double?, wiedergabe: Double, messer: TextMeasurer, stil: TextStyle,
    welle: Color, huelleFarbe: Color, pulsFarbe: Color, cursorFarbe: Color
) {
    val links = OSZI_LINKS
    val unten = 18f
    val w = size.width - links
    val hoehe = size.height - unten
    // Fenster so niedrig, dass kein Platz fuer die Kurve bleibt: nichts zeichnen
    if (w <= 0f || hoehe <= 0f) return
    val nx = OszilloskopRaster.TEILUNGEN_ZEIT; val ny = OszilloskopRaster.TEILUNGEN_AMPLITUDE
    val bis = von + zeitbasis * nx
    val mitteY = hoehe / 2
    val divX = w / nx; val divY = hoehe / ny
    fun xVon(t: Double) = (links + (t - von) / (bis - von) * w).toFloat()
    val proFs = (divY / ampProDiv).toFloat()

    // Raster: Teilungen, Mittelachsen mit Feinstrichen (5 je Teilung)
    for (i in 0..nx) {
        val x = links + i * divX
        drawLine(Color(0xFF26302B), Offset(x, 0f), Offset(x, hoehe))
        text(messer, zeitBeschriftung(von + i * zeitbasis, zeitbasis), x + 2, hoehe + 2, stil)
    }
    for (j in 0..ny) {
        val y = j * divY
        drawLine(Color(0xFF26302B), Offset(links, y), Offset(links + w, y))
        val wert = (ny / 2 - j) * ampProDiv
        text(messer, if (j == ny / 2) "0" else (if (wert > 0) "+" else "") + java.math.BigDecimal.valueOf(wert).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString(),
            2f, y - 7, stil)
    }
    drawLine(Color(0xFF3C4A43), Offset(links, mitteY), Offset(links + w, mitteY))
    drawLine(Color(0xFF3C4A43), Offset(links + w / 2, 0f), Offset(links + w / 2, hoehe))
    for (k in 0..nx * 5) { val x = links + k * divX / 5; drawLine(Color(0xFF3C4A43), Offset(x, mitteY - 3), Offset(x, mitteY + 3)) }
    for (k in 0..ny * 5) { val y = k * divY / 5; drawLine(Color(0xFF3C4A43), Offset(links + w / 2 - 3, y), Offset(links + w / 2 + 3, y)) }
    text(messer, "FS", 2f, hoehe + 2, stil)

    if (a == null || a.samples.isEmpty()) return
    clipRect(left = links, top = 0f, right = links + w, bottom = hoehe) {
    // Teilbereich
    teil?.let { (ta, tb) ->
        val x0 = xVon(ta).coerceIn(links, links + w); val x1 = xVon(tb).coerceIn(links, links + w)
        if (x1 > x0) drawRect(Color(0x3364B5F6), Offset(x0, 0f), Size(x1 - x0, hoehe))
    }
    // Pulse als Balken oben
    for (p in pulse) {
        val x0 = xVon(p.startSec); val x1 = xVon(p.endSec)
        if (x1 < links || x0 > links + w) continue
        drawRect(pulsFarbe.copy(alpha = 0.55f), Offset(max(links, x0), 0f), Size(max(1f, min(x1, links + w) - max(links, x0)), 5f))
    }
    // Welle: je Pixelspalte Min/Max; bei wenigen Samples je Pixel als Linie mit Punkten
    val rate = a.rate
    val i0 = von * rate; val i1 = bis * rate
    val jePixel = (i1 - i0) / w
    fun y(v: Float) = (mitteY - v * proFs).coerceIn(0f, hoehe)
    if (jePixel > 1.5) {
        var x = 0
        while (x < w.toInt()) {
            val s0 = (i0 + x * jePixel).toInt(); val s1 = (i0 + (x + 1) * jePixel).toInt().coerceAtLeast(s0 + 1)
            if (s0 >= a.samples.size) break
            if (s1 > 0) {
                val (lo, hi) = a.pyramide.minMax(s0.coerceAtLeast(0), s1.coerceAtMost(a.samples.size))
                drawLine(welle, Offset(links + x, y(hi)), Offset(links + x, y(lo)))
            }
            x++
        }
    } else {
        val pfad = Path()
        var erster = true
        val von0 = floor(i0).toInt().coerceAtLeast(0); val bis0 = kotlin.math.ceil(i1).toInt().coerceAtMost(a.samples.size - 1)
        for (i in von0..bis0) {
            val x = (links + (i - i0) / (i1 - i0) * w).toFloat()
            val yy = y(a.samples[i])
            if (erster) { pfad.moveTo(x, yy); erster = false } else pfad.lineTo(x, yy)
            if (jePixel < 0.15) drawCircle(welle, 2f, Offset(x, yy))
        }
        drawPath(pfad, welle, style = Stroke(1.3f))
    }
    // Huellkurve (Effektivwert mal Wurzel 2 = Spitze eines Sinus), oben und gespiegelt
    a.huelle?.let { hu ->
        val pfadO = Path(); val pfadU = Path()
        var x = 0
        var erster = true
        while (x < w.toInt()) {
            val idx = (i0 + (x + 0.5) * jePixel).toInt()
            if (idx in hu.indices) {
                val v = hu[idx] * 1.414f
                if (erster) { pfadO.moveTo(links + x, y(v)); pfadU.moveTo(links + x, y(-v)); erster = false }
                else { pfadO.lineTo(links + x, y(v)); pfadU.lineTo(links + x, y(-v)) }
            }
            x += 2
        }
        drawPath(pfadO, huelleFarbe, style = Stroke(1.2f)); drawPath(pfadU, huelleFarbe.copy(alpha = 0.5f), style = Stroke(1f))
    }
    // Cursor
    for ((c, name) in listOf(cursorA to "A", cursorB to "B")) {
        c ?: continue
        val x = xVon(c)
        if (x < links || x > links + w) continue  // ausserhalb der Ansicht: nicht am Rand andeuten
        drawLine(cursorFarbe, Offset(x, 0f), Offset(x, hoehe), strokeWidth = 1.5f)
        text(messer, name, x + 3, 4f, stil.copy(color = cursorFarbe))
    }
    // Wiedergabe
    if (wiedergabe in von..bis) {
        val x = xVon(wiedergabe)
        drawLine(Color.White.copy(alpha = 0.85f), Offset(x, 0f), Offset(x, hoehe))
    }
    }
    // Einstellung oben rechts, wie auf dem Schirm eines Oszilloskops
    val info = messer.measure("${OszilloskopRaster.zeitText(zeitbasis)}   ${OszilloskopRaster.amplitudeText(ampProDiv)}", stil)
    drawText(info, topLeft = Offset(size.width - info.size.width - 6, 4f))
}

private fun hzZuX(hz: Double, von: Double, bis: Double, log: Boolean): Double =
    if (log) (ln(max(hz, 10.0)) - ln(max(von, 10.0))) / (ln(bis) - ln(max(von, 10.0))) else (hz - von) / (bis - von)

/** Breite der dB-Achse links im Spektrum (Pixel); das Diagramm beginnt dort. */
private const val SPEKTRUM_LINKS = 58f

private fun xZuHz(x: Double, von: Double, bis: Double, log: Boolean): Double =
    if (log) kotlin.math.exp(ln(max(von, 10.0)) + x * (ln(bis) - ln(max(von, 10.0)))) else von + x * (bis - von)

private fun DrawScope.zeichneSpektrum(
    s: Spektrum?, halt: DoubleArray?, k: SpektrumKennwerte?, fVon: Double, fBis: Double, log: Boolean, dbBereich: Double,
    nullBezug: Boolean, bandVon: Double?, bandBis: Double?, maus: Offset?, messer: TextMeasurer, stil: TextStyle,
    kurve: Color, markeFarbe: Color, cursorFarbe: Color, haltFarbe: Color, herkunft: String
) {
    val links = SPEKTRUM_LINKS; val unten = 18f
    val w = size.width - links; val h = size.height - unten
    if (w <= 0 || h <= 0) return
    fun x(hz: Double) = (links + hzZuX(hz, fVon, fBis, log) * w).toFloat()
    // Oben: 0 dBFS oder die naechste 10er-Stufe ueber dem hoechsten sichtbaren Pegel (inkl. gehaltene Spitzen)
    val oben = if (nullBezug) 0.0 else s?.let { sp ->
        var m = -200.0
        for (i in sp.pegelDb.indices) if (sp.frequenzHz[i] in fVon..fBis) {
            m = max(m, sp.pegelDb[i]); if (halt != null && i < halt.size) m = max(m, halt[i])
        }
        kotlin.math.ceil(m / 10) * 10
    } ?: 0.0
    fun y(db: Double) = (((oben - db) / dbBereich) * h).toFloat().coerceIn(0f, h)
    // Gitter dB
    val dbSchritt = if (dbBereich > 60) 20.0 else 10.0
    var db = oben
    while (db >= oben - dbBereich - 1e-9) {
        drawLine(Color(0xFF26302B), Offset(links, y(db)), Offset(links + w, y(db)))
        text(messer, "${db.toInt()}", 2f, y(db) - 7, stil)
        db -= dbSchritt
    }
    text(messer, "dBFS", 2f, h + 2, stil)
    // Gitter Frequenz
    if (log) {
        for (dek in listOf(10.0, 100.0, 1000.0, 10000.0, 100000.0)) for (m in 1..9) {
            val f0 = dek * m
            if (f0 < fVon || f0 > fBis) continue
            val xx = x(f0)
            drawLine(if (m == 1) Color(0xFF34403A) else Color(0xFF1E2622), Offset(xx, 0f), Offset(xx, h))
            if (m == 1 || m == 2 || m == 5) text(messer, hz(f0), xx + 2, h + 2, stil)
        }
    } else {
        val st = schritt(fBis - fVon, 8)
        var f0 = kotlin.math.ceil(fVon / st) * st
        while (f0 <= fBis) { val xx = x(f0); drawLine(Color(0xFF26302B), Offset(xx, 0f), Offset(xx, h)); text(messer, hz(f0), xx + 2, h + 2, stil); f0 += st }
    }
    // Band
    if (bandVon != null || bandBis != null) {
        val a = x(max(bandVon ?: fVon, fVon)); val b = x(min(bandBis ?: fBis, fBis))
        if (b > a) drawRect(Color(0x2264B5F6), Offset(a, 0f), Size(b - a, h))
    }
    if (s == null) return
    // Gehaltene Spitzen, dann die Kurve als gefuellte Flaeche mit Linie
    fun pfad(werte: DoubleArray, schliessen: Boolean): Path {
        val p = Path(); var erster = true; var letztesX = links
        for (i in s.frequenzHz.indices) {
            val fq = s.frequenzHz[i]
            if (i >= werte.size || fq < fVon || fq > fBis || (log && fq <= 0)) continue
            val xx = x(fq); val yy = y(werte[i])
            if (erster) { if (schliessen) { p.moveTo(xx, h); p.lineTo(xx, yy) } else p.moveTo(xx, yy); erster = false } else p.lineTo(xx, yy)
            letztesX = xx
        }
        if (schliessen && !erster) { p.lineTo(letztesX, h); p.close() }
        return p
    }
    drawPath(pfad(s.pegelDb, true), kurve.copy(alpha = 0.18f))
    drawPath(pfad(s.pegelDb, false), kurve, style = Stroke(1.4f))
    halt?.let { drawPath(pfad(it, false), haltFarbe.copy(alpha = 0.8f), style = Stroke(1f)) }
    // Kennwerte
    k?.let {
        val xs = x(it.spitzeHz); val ys = y(it.spitzeDb)
        drawCircle(markeFarbe, 3.5f, Offset(xs, ys))
        text(messer, "${hz(it.spitzeHz)}  ${f(it.spitzeDb, 1)} dBFS", xs + 6, ys - 14, stil.copy(color = markeFarbe))
        drawLine(markeFarbe, Offset(x(it.band3Db.first), y(it.spitzeDb - 3)), Offset(x(it.band3Db.second), y(it.spitzeDb - 3)), strokeWidth = 2f)
        drawLine(markeFarbe.copy(alpha = 0.6f), Offset(x(it.band10Db.first), y(it.spitzeDb - 10)), Offset(x(it.band10Db.second), y(it.spitzeDb - 10)), strokeWidth = 1.5f)
        for (q in listOf(it.quartileHz.first, it.quartileHz.second, it.quartileHz.third)) {
            val xq = x(q); drawLine(markeFarbe.copy(alpha = 0.5f), Offset(xq, h - 8), Offset(xq, h))
        }
    }
    // Mauszeiger: Frequenz und Pegel
    maus?.let { m ->
        if (m.x < links) return@let
        val fq = xZuHz(((m.x - links) / w).toDouble(), fVon, fBis, log)
        val i = Math.round(fq / s.aufloesungHz.coerceAtLeast(1e-9)).toInt().coerceIn(0, s.pegelDb.size - 1)
        drawLine(cursorFarbe.copy(alpha = 0.7f), Offset(m.x, 0f), Offset(m.x, h))
        text(messer, "${hz(fq)}  ${f(s.pegelDb[i], 1)} dBFS", m.x + 4, 18f, stil.copy(color = cursorFarbe))
    }
    val info = messer.measure("$herkunft, FFT ${s.fftGroesse} (${f(s.aufloesungHz, 1)} Hz)" +
        (if (s.mittelungen > 1) ", ${s.mittelungen}x gemittelt" else ""), stil)
    drawText(info, topLeft = Offset(size.width - info.size.width - 6, 4f))
}

private fun messzeile(
    a: Aufbereitet?, dauer: Double, teil: Pair<Double, Double>?, cursorA: Double?, cursorB: Double?,
    st: PulsStatistik?, k: SpektrumKennwerte?, bandAktiv: Boolean
): String {
    if (a == null) return ""
    val teile = ArrayList<String>()
    val bereich = teil?.let { "Teil ${f(it.first * 1000, 1)} bis ${f(it.second * 1000, 1)} ms (${f((it.second - it.first) * 1000, 1)} ms)" }
        ?: "Ausschnitt ${f(dauer * 1000, 0)} ms"
    teile += "$bereich, ${f(a.rate / 1000.0, 1)} kHz, Spitze ${dbfs(a.spitze.toDouble())} dBFS, Effektivwert ${dbfs(a.effektiv)} dBFS"
    if (cursorA != null) {
        teile += if (cursorB != null) {
            val dt = abs(cursorB - cursorA)
            "A ${f(cursorA * 1000, 2)} ms, B ${f(cursorB * 1000, 2)} ms, dt ${f(dt * 1000, 2)} ms (${f(if (dt > 0) 1 / dt else Double.NaN, 1)} Hz)"
        } else "A ${f(cursorA * 1000, 2)} ms"
    }
    st?.let {
        teile += ("Pulse ${it.anzahl}" + (if (it.anzahl > 1) ", Periode ${f(it.periodeMittelMs, 2)} +- ${f(it.periodeStdMs, 2)} ms (${f(it.rateHz, 1)} Hz)" else "") +
            ", Dauer ${f(it.dauerMittelMs, 2)} +- ${f(it.dauerStdMs, 2)} ms, Tastgrad ${f(it.tastgrad * 100, 0)} %")
    }
    k?.let {
        teile += (if (bandAktiv) "Im Band: " else "Ab ${KENNWERTE_AB_HZ.toInt()} Hz: ") +
            "Spitze ${hz(it.spitzeHz)} (${f(it.spitzeDb, 1)} dBFS), -3 dB ${hz(it.band3Db.first)} bis ${hz(it.band3Db.second)}, " +
            "-10 dB ${hz(it.band10Db.first)} bis ${hz(it.band10Db.second)}, Quartile ${hz(it.quartileHz.first)} / ${hz(it.quartileHz.second)} / ${hz(it.quartileHz.third)}"
    }
    return teile.joinToString("  |  ")
}

/** Pulse als CSV (Semikolon, Punkt als Dezimaltrenner); Zeiten in Sekunden in der Aufnahme. */
private fun pulsCsv(pulse: List<Puls>, ausschnittBeginn: Double): String {
    val sb = StringBuilder("﻿Nr;Beginn_s;Ende_s;Dauer_ms;Periode_ms;Spitze_s;Spitze_dB\n")
    pulse.forEachIndexed { i, p ->
        val periode = if (i > 0) (p.startSec - pulse[i - 1].startSec) * 1000 else Double.NaN
        sb.append(i + 1).append(';')
            .append(String.format(Locale.US, "%.6f;%.6f;%.3f;%s;%.6f;%.2f", ausschnittBeginn + p.startSec, ausschnittBeginn + p.endSec,
                p.dauerSec * 1000, if (periode.isNaN()) "" else String.format(Locale.US, "%.3f", periode), ausschnittBeginn + p.spitzeSec, p.spitzeDb))
            .append('\n')
    }
    return sb.toString()
}

private fun spektrumCsv(s: Spektrum): String {
    val sb = StringBuilder("﻿Frequenz_Hz;Pegel_dBFS\n")
    for (i in s.frequenzHz.indices) sb.append(String.format(Locale.US, "%.3f;%.3f\n", s.frequenzHz[i], s.pegelDb[i]))
    return sb.toString()
}
