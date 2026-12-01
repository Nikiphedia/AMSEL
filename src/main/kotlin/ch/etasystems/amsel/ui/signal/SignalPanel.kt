package ch.etasystems.amsel.ui.signal

import ch.etasystems.amsel.ui.layout.textEingabe
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.core.signal.MinMaxPyramide
import ch.etasystems.amsel.core.signal.Puls
import ch.etasystems.amsel.core.signal.PulsStatistik
import ch.etasystems.amsel.core.signal.SignalAnalyse
import ch.etasystems.amsel.core.signal.Spektrum
import ch.etasystems.amsel.core.signal.SpektrumFenster
import ch.etasystems.amsel.core.signal.SpektrumKennwerte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Zeitbereich fuer den Signal-Tab (Sekunden in der Aufnahme), Frequenzband der Auswahl falls vorhanden.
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

private fun f(x: Double, n: Int) = if (x.isNaN()) "-" else String.format(Locale.US, "%.${n}f", x)
private fun hz(x: Double) = if (x >= 1000) "${f(x / 1000, 2)} kHz" else "${f(x, 0)} Hz"

/** Ergebnis der Aufbereitung eines geladenen Ausschnitts. */
private class Aufbereitet(val samples: FloatArray, val rate: Int, val pyramide: MinMaxPyramide, val huelle: FloatArray?, val spitze: Float)

/**
 * Vierter Tab "Signal": Oszilloskop und Spektrum des Ausschnitts (Auswahl, Markierung oder Ansicht).
 *
 * Oszilloskop: Mausrad zoomt die Zeit (um den Mauszeiger), Umschalt+Rad verschiebt, Strg+Rad
 * vergroessert die Amplitude. Ziehen waehlt einen Teilbereich (Spektrum und Pulse nur dort),
 * Klick setzt Messcursor A, dann B (Abstand und Frequenz 1/dt), Doppelklick setzt alles zurueck.
 * Huellkurve (gleitender Effektivwert) und Pulserkennung mit Schwelle unter der Spitze.
 * Bandpass aus der Auswahl oder von Hand, ohne Phasenverschiebung.
 *
 * Spektrum: gemittelt (Welch), FFT-Groesse, Fenster und Ueberlappung waehlbar, lineare oder
 * logarithmische Frequenzachse, Rad zoomt die Frequenz. Spitze, -3/-10-dB-Band, Energie-Quartile.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SignalPanel(
    bereich: SignalBereich?,
    laden: suspend (startSec: Float, endSec: Float, mitBearbeitung: Boolean) -> AudioSegment?,
    wiedergabeSec: State<Float>,
    onExport: (vorschlag: String, inhalt: () -> String) -> Unit,
    onClose: () -> Unit
) {
    val dichte = LocalDensity.current
    var hoehe by remember { mutableStateOf(340.dp) }
    var teilung by remember { mutableFloatStateOf(0.58f) }

    // Einstellungen
    var mitBearbeitung by remember { mutableStateOf(false) }
    var bandAn by remember { mutableStateOf(true) }
    var bandVonText by remember { mutableStateOf("") }
    var bandBisText by remember { mutableStateOf("") }
    var huelleAn by remember { mutableStateOf(true) }
    var huelleMsText by remember { mutableStateOf("1") }
    var pulseAn by remember { mutableStateOf(true) }
    var schwelleText by remember { mutableStateOf("20") }
    var pauseText by remember { mutableStateOf("2") }
    var fftGroesse by remember { mutableIntStateOf(4096) }
    var fenster by remember { mutableStateOf(SpektrumFenster.HANN) }
    var ueberlappung by remember { mutableDoubleStateOf(0.5) }
    var logFrequenz by remember { mutableStateOf(false) }
    var dbBereich by remember { mutableDoubleStateOf(80.0) }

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
    LaunchedEffect(bereich?.startSec, bereich?.endSec, bereich?.kennung, mitBearbeitung) {
        val b = bereich ?: run { segment = null; meldung = "Keine Aufnahme"; return@LaunchedEffect }
        delay(250)
        val hoechstens = if (b.rate > 0) min(MAX_SEKUNDEN, MAX_SAMPLES.toFloat() / b.rate) else MAX_SEKUNDEN
        val ende = min(b.endSec, b.startSec + hoechstens)
        meldung = if (b.endSec - b.startSec > hoechstens) "nur die ersten ${f(hoechstens.toDouble(), 1)} s" else ""
        segment = try {
            laden(b.startSec, ende, mitBearbeitung).also { if (it == null || it.samples.isEmpty()) meldung = "Kein Audio in diesem Bereich" }
        } catch (e: Exception) { meldung = "Laden: ${e.message}"; null }
        geladenVon = b.startSec
    }

    val bandVon = bandVonText.replace(',', '.').toDoubleOrNull()?.times(1000)
    val bandBis = bandBisText.replace(',', '.').toDoubleOrNull()?.times(1000)
    val huelleMs = huelleMsText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.05, 200.0) ?: 1.0
    // Band wirkt nur, wenn mindestens eine Grenze gilt und "von" unter "bis" liegt
    val bandVerkehrt = bandVon != null && bandBis != null && bandVon >= bandBis
    val bandAktiv = bandAn && (bandVon != null || bandBis != null) && !bandVerkehrt

    // Aufbereiten: Bandpass, Pyramide, Huellkurve
    var auf by remember { mutableStateOf<Aufbereitet?>(null) }
    LaunchedEffect(segment, bandAktiv, bandVon, bandBis, huelleAn, huelleMs) {
        val s = segment ?: run { auf = null; return@LaunchedEffect }
        auf = withContext(Dispatchers.Default) {
            val x = if (bandAktiv)
                SignalAnalyse.bandpass(s.samples, s.sampleRate, bandVon ?: 0.0, bandBis ?: Double.MAX_VALUE) else s.samples
            var spitze = 0f
            for (v in x) spitze = max(spitze, abs(v))
            Aufbereitet(x, s.sampleRate, MinMaxPyramide(x), if (huelleAn) SignalAnalyse.huellkurve(x, s.sampleRate, huelleMs) else null, spitze)
        }
    }

    // Ansicht des Oszilloskops (Sekunden relativ zum Ausschnitt)
    val dauer = auf?.let { it.samples.size.toDouble() / it.rate } ?: 0.0
    var zeitVon by remember { mutableDoubleStateOf(0.0) }
    var zeitBis by remember { mutableDoubleStateOf(1.0) }
    var ampZoom by remember { mutableFloatStateOf(1f) }
    var teil by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var cursorA by remember { mutableStateOf<Double?>(null) }
    var cursorB by remember { mutableStateOf<Double?>(null) }
    // Neuer Ausschnitt: Ansicht zuruecksetzen, sobald seine Aufbereitung da ist (Bandwechsel behaelt den Zoom)
    var ansichtFuer by remember { mutableStateOf<AudioSegment?>(null) }
    LaunchedEffect(auf) {
        if (auf != null && ansichtFuer !== segment) {
            ansichtFuer = segment
            zeitVon = 0.0; zeitBis = max(dauer, 1e-3); teil = null; cursorA = null; cursorB = null; ampZoom = 1f
        }
    }

    // Pulse im ganzen Ausschnitt (Schwelle relativ zur Spitze des Ausschnitts); im Teilbereich zaehlen
    // nur die Pulse, die ganz darin liegen (angeschnittene wuerden Dauer und Periode verfaelschen)
    val schwelle = schwelleText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 80.0) ?: 20.0
    val pause = pauseText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1000.0) ?: 2.0
    var pulse by remember { mutableStateOf<List<Puls>>(emptyList()) }
    LaunchedEffect(auf, pulseAn, schwelle, pause) {
        val a = auf; val h = a?.huelle
        pulse = if (a == null || h == null || !pulseAn) emptyList()
            else withContext(Dispatchers.Default) { SignalAnalyse.pulse(h, a.rate, schwelle, minPauseMs = pause) }
    }
    val pulseImTeil = teil?.let { (von, bis) -> pulse.filter { it.startSec >= von && it.endSec <= bis } } ?: pulse
    val pulsStat = SignalAnalyse.pulsStatistik(pulseImTeil)

    // Spektrum des Teilbereichs (sonst des ganzen Ausschnitts)
    var spektrum by remember { mutableStateOf<Spektrum?>(null) }
    var kennwerte by remember { mutableStateOf<SpektrumKennwerte?>(null) }
    LaunchedEffect(auf, teil, fftGroesse, fenster, ueberlappung, bandAktiv, bandVon, bandBis) {
        val a = auf ?: run { spektrum = null; kennwerte = null; return@LaunchedEffect }
        val (von, bis) = teil ?: (0.0 to dauer)
        val i0 = (von * a.rate).toInt().coerceIn(0, a.samples.size); val i1 = (bis * a.rate).toInt().coerceIn(i0, a.samples.size)
        if (i1 - i0 < 16) { spektrum = null; kennwerte = null; return@LaunchedEffect }
        // Beim Ziehen des Teilbereichs kommt je Mausbewegung ein neuer Wert: erst rechnen, wenn er ruht
        if (teil != null) delay(80)
        val s = withContext(Dispatchers.Default) {
            SignalAnalyse.welch(a.samples.copyOfRange(i0, i1), a.rate, fftGroesse, fenster, ueberlappung)
        }
        spektrum = s
        kennwerte = if (bandAktiv)
            SignalAnalyse.kennwerte(s, bandVon ?: 0.0, bandBis ?: Double.MAX_VALUE) else SignalAnalyse.kennwerte(s)
    }

    // Ansicht des Spektrums (Hz)
    val nyquist = (auf?.rate ?: 48000) / 2.0
    var fVon by remember { mutableDoubleStateOf(0.0) }
    var fBis by remember { mutableDoubleStateOf(24000.0) }
    LaunchedEffect(nyquist) { fVon = 0.0; fBis = nyquist }

    Column(modifier = Modifier.fillMaxWidth().height(hoehe).background(MaterialTheme.colorScheme.surface)) {
        // --- Einstellungen ---
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val b = bereich
            Text(
                if (b == null) "Signal" else "${b.quelle}: ${f(b.startSec.toDouble(), 3)}-${f(b.endSec.toDouble(), 3)} s" +
                    (if (meldung.isNotEmpty()) " ($meldung)" else ""),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
            )
            Haken("Bearbeitung", mitBearbeitung) { mitBearbeitung = it }
            Haken("Band", bandAn) { bandAn = it }
            Zahl(bandVonText, { bandVonText = it }, "von kHz")
            Zahl(bandBisText, { bandBisText = it }, "bis kHz")
            if (bandAn && bandVerkehrt) Text("von >= bis: Band aus", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFA000))
            Haken("Hüllkurve", huelleAn) { huelleAn = it }
            Zahl(huelleMsText, { huelleMsText = it }, "ms")
            Haken("Pulse", pulseAn) { pulseAn = it }
            Zahl(schwelleText, { schwelleText = it }, "dB")
            Zahl(pauseText, { pauseText = it }, "ms Pause")
            VerticalDivider(modifier = Modifier.height(18.dp))
            Auswahl("FFT", fftGroesse.toString(), listOf(256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536).map { it.toString() to { fftGroesse = it } })
            Auswahl("Fenster", fenster.anzeige, SpektrumFenster.entries.map { it.anzeige to { fenster = it } })
            Auswahl("Überlappung", "${(ueberlappung * 100).toInt()} %", listOf(0.0, 0.5, 0.75, 0.875).map { "${(it * 100).toInt()} %" to { ueberlappung = it } })
            Auswahl("Dynamik", "${dbBereich.toInt()} dB", listOf(40.0, 60.0, 80.0, 100.0, 120.0).map { "${it.toInt()} dB" to { dbBereich = it } })
            Haken("log f", logFrequenz) { logFrequenz = it }
            TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Schliessen") }
        }

        // --- Oszilloskop | Spektrum ---
        val messer = rememberTextMeasurer()
        val achsenStil = TextStyle(color = Color(0xFFB0B0B0), fontSize = 10.sp)
        val farbeWelle = MaterialTheme.colorScheme.primary
        val farbeHuelle = Color(0xFFFFB74D)
        val farbePuls = Color(0xFF81C784)
        val farbeCursor = Color(0xFFE57373)
        var breitePx by remember { mutableFloatStateOf(1f) }
        Row(modifier = Modifier.weight(1f).fillMaxWidth().onSizeChangedPx { breitePx = it }) {
            // Oszilloskop
            Box(modifier = Modifier.weight(teilung).fillMaxHeight()) {
                val a = auf
                Canvas(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF121212))
                        .onPointerEvent(PointerEventType.Scroll) { e ->
                            val ch = e.changes.first()
                            if (a == null || dauer <= 0.0) return@onPointerEvent  // noch nichts geladen
                            val dy = ch.scrollDelta.y
                            val w = size.width.toFloat()
                            val spanne = zeitBis - zeitVon
                            when {
                                e.keyboardModifiers.isCtrlPressed -> ampZoom = (ampZoom * if (dy > 0) 0.8f else 1.25f).coerceIn(0.25f, 1000f)
                                e.keyboardModifiers.isShiftPressed -> {
                                    val d = spanne * 0.15 * (if (dy > 0) 1 else -1)
                                    val v = (zeitVon + d).coerceIn(0.0, max(0.0, dauer - spanne)); zeitVon = v; zeitBis = v + spanne
                                }
                                else -> {
                                    val mitte = zeitVon + spanne * (ch.position.x / w)
                                    // Kleinste Spanne 20 Samples, groesste der ganze Ausschnitt (kuerzer als 20 Samples: ganz)
                                    val groesste = max(dauer, 1e-6)
                                    val neu = (spanne * if (dy > 0) 1.25 else 0.8).coerceIn(min(20.0 / a.rate, groesste), groesste)
                                    var v = mitte - neu * (ch.position.x / w)
                                    v = v.coerceIn(0.0, max(0.0, dauer - neu)); zeitVon = v; zeitBis = v + neu
                                }
                            }
                            ch.consume()
                        }
                        .pointerInput(dauer) {
                            detectTapGestures(
                                onTap = { p ->
                                    val t = zeitVon + (zeitBis - zeitVon) * (p.x / size.width)
                                    if (cursorA == null || cursorB != null) { cursorA = t; cursorB = null } else cursorB = t
                                },
                                onDoubleTap = { zeitVon = 0.0; zeitBis = max(dauer, 1e-3); teil = null; cursorA = null; cursorB = null; ampZoom = 1f }
                            )
                        }
                        .pointerInput(dauer) {
                            var start = 0.0
                            detectDragGestures(
                                onDragStart = { p -> start = zeitVon + (zeitBis - zeitVon) * (p.x / size.width) },
                                onDrag = { ch, _ ->
                                    val t = zeitVon + (zeitBis - zeitVon) * (ch.position.x / size.width).coerceIn(0f, 1f)
                                    teil = if (abs(t - start) * size.width / (zeitBis - zeitVon) > 3) min(start, t) to max(start, t) else null
                                }
                            )
                        }
                ) {
                    zeichneOszilloskop(a, zeitVon, zeitBis, ampZoom, teil, pulse, cursorA, cursorB,
                        wiedergabeSec.value - geladenVon, messer, achsenStil, farbeWelle, farbeHuelle, farbePuls, farbeCursor)
                }
                if (a == null) Text(if (meldung.isNotEmpty()) meldung else "laden...", modifier = Modifier.align(Alignment.Center), color = Color.Gray)
            }
            // Trenner (ziehen)
            Box(
                modifier = Modifier.width(5.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant)
                    .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))
                    .pointerInput(Unit) { detectHorizontalDragGestures { _, d -> teilung = (teilung + d / breitePx).coerceIn(0.2f, 0.85f) } }
            )
            // Spektrum
            Box(modifier = Modifier.weight(1f - teilung).fillMaxHeight()) {
                var maus by remember { mutableStateOf<Offset?>(null) }
                Canvas(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF121212))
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
                    zeichneSpektrum(spektrum, kennwerte, fVon, fBis, logFrequenz, dbBereich,
                        if (bandAktiv) bandVon else null, if (bandAktiv) bandBis else null, maus, messer, achsenStil, farbeWelle, farbeHuelle, farbeCursor)
                }
            }
        }

        // --- Messwerte ---
        val zeile = messzeile(auf, dauer, teil, cursorA, cursorB, pulsStat, kennwerte, spektrum)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(zeile, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f), maxLines = 2)
            TextButton(onClick = {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(zeile), null)
            }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Kopieren") }
            TextButton(onClick = { onExport("pulse") { pulsCsv(pulseImTeil, geladenVon.toDouble()) } }, enabled = pulseImTeil.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Pulse CSV") }
            TextButton(onClick = { spektrum?.let { s -> onExport("spektrum") { spektrumCsv(s) } } }, enabled = spektrum != null,
                contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Spektrum CSV") }
        }
        Text(
            "Oszilloskop: Rad = Zeitzoom, Umschalt+Rad = verschieben, Strg+Rad = Amplitude, Ziehen = Teilbereich, Klick = Cursor A/B, Doppelklick = zurücksetzen. Spektrum: Rad = Frequenzzoom, Doppelklick = ganz.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp), maxLines = 1
        )
        // Hoehe ziehen
        Box(
            modifier = Modifier.fillMaxWidth().height(5.dp).background(MaterialTheme.colorScheme.outlineVariant)
                .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.N_RESIZE_CURSOR)))
                .pointerInput(Unit) { detectVerticalDragGestures { _, d -> hoehe = (hoehe + with(dichte) { d.toDp() }).coerceIn(180.dp, 900.dp) } }
        )
    }
}

private fun Modifier.onSizeChangedPx(onBreite: (Float) -> Unit): Modifier =
    this.onSizeChanged { onBreite(it.width.toFloat().coerceAtLeast(1f)) }

@Composable
private fun Haken(text: String, an: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = an, onCheckedChange = onChange, modifier = Modifier.size(28.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Zahl(wert: String, onChange: (String) -> Unit, einheit: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = wert, onValueChange = { t -> onChange(t.filter { it.isDigit() || it == '.' || it == ',' }) },
            singleLine = true,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp),
            modifier = Modifier.width(44.dp).textEingabe().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 3.dp, vertical = 2.dp)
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

private fun zeitText(sek: Double, schritt: Double): String = when {
    schritt >= 1.0 -> "${f(sek, 0)} s"
    schritt >= 0.1 -> "${f(sek, 1)} s"
    schritt >= 0.001 -> "${f(sek * 1000, if (schritt >= 0.01) 0 else 1)} ms"
    else -> "${f(sek * 1000, 2)} ms"
}

private fun DrawScope.text(messer: TextMeasurer, s: String, x: Float, y: Float, stil: TextStyle) {
    val l = messer.measure(s, stil)
    drawText(l, topLeft = Offset(x.coerceIn(0f, max(0f, size.width - l.size.width)), y.coerceIn(0f, max(0f, size.height - l.size.height))))
}

private fun DrawScope.zeichneOszilloskop(
    a: Aufbereitet?, von: Double, bis: Double, ampZoom: Float, teil: Pair<Double, Double>?, pulse: List<Puls>,
    cursorA: Double?, cursorB: Double?, wiedergabe: Float, messer: TextMeasurer, stil: TextStyle,
    welle: Color, huelleFarbe: Color, pulsFarbe: Color, cursorFarbe: Color
) {
    val w = size.width; val h = size.height
    val unten = 14f  // Platz fuer Zeitachse
    val hoehe = h - unten
    // Fenster so niedrig, dass kein Platz fuer die Kurve bleibt: nichts zeichnen (coerceIn(0f, hoehe) warf)
    if (w <= 0f || hoehe <= 0f || bis <= von) return
    val mitteY = hoehe / 2
    fun xVon(t: Double) = ((t - von) / (bis - von) * w).toFloat()
    // Gitter
    val st = schritt(bis - von, 8)
    var t = floor(von / st) * st
    while (t <= bis) {
        val x = xVon(t)
        if (x >= 0) {
            drawLine(Color(0xFF2A2A2A), Offset(x, 0f), Offset(x, hoehe))
            text(messer, zeitText(t, st), x + 2, hoehe + 1, stil)
        }
        t += st
    }
    drawLine(Color(0xFF3A3A3A), Offset(0f, mitteY), Offset(w, mitteY))
    if (a == null || a.samples.isEmpty()) return
    val skala = if (a.spitze > 0) (hoehe / 2 * 0.95f) / a.spitze * ampZoom else 1f
    for (stufe in listOf(0.5f, 1f)) {
        val dy = a.spitze * stufe * skala
        if (dy < hoehe / 2) {
            drawLine(Color(0xFF242424), Offset(0f, mitteY - dy), Offset(w, mitteY - dy))
            drawLine(Color(0xFF242424), Offset(0f, mitteY + dy), Offset(w, mitteY + dy))
        }
    }
    // Teilbereich
    teil?.let { (ta, tb) ->
        drawRect(Color(0x3364B5F6), Offset(xVon(ta), 0f), Size(xVon(tb) - xVon(ta), hoehe))
    }
    // Pulse als Balken oben
    for (p in pulse) {
        val x0 = xVon(p.startSec); val x1 = xVon(p.endSec)
        if (x1 < 0 || x0 > w) continue
        drawRect(pulsFarbe.copy(alpha = 0.55f), Offset(x0, 0f), Size(max(1f, x1 - x0), 5f))
        drawLine(pulsFarbe.copy(alpha = 0.35f), Offset(x0, 0f), Offset(x0, hoehe))
    }
    // Welle: je Pixelspalte Min/Max; bei wenigen Samples je Pixel als Linie
    val rate = a.rate
    val i0 = (von * rate); val i1 = (bis * rate)
    val jePixel = (i1 - i0) / w
    if (jePixel > 1.5) {
        var x = 0
        while (x < w.toInt()) {
            val s0 = (i0 + x * jePixel).toInt(); val s1 = (i0 + (x + 1) * jePixel).toInt().coerceAtLeast(s0 + 1)
            val (lo, hi) = a.pyramide.minMax(s0, s1)
            drawLine(welle, Offset(x.toFloat(), (mitteY - hi * skala).coerceIn(0f, hoehe)), Offset(x.toFloat(), (mitteY - lo * skala).coerceIn(0f, hoehe)))
            x++
        }
    } else {
        val pfad = Path()
        var erster = true
        val von0 = floor(i0).toInt().coerceAtLeast(0); val bis0 = kotlin.math.ceil(i1).toInt().coerceAtMost(a.samples.size - 1)
        for (i in von0..bis0) {
            val x = ((i - i0) / (i1 - i0) * w).toFloat()
            val y = (mitteY - a.samples[i] * skala).coerceIn(0f, hoehe)
            if (erster) { pfad.moveTo(x, y); erster = false } else pfad.lineTo(x, y)
            if (jePixel < 0.15) drawCircle(welle, 2f, Offset(x, y))
        }
        drawPath(pfad, welle, style = Stroke(1.2f))
    }
    // Huellkurve (positiv und gespiegelt)
    a.huelle?.let { hu ->
        val pfadO = Path(); val pfadU = Path()
        var x = 0
        while (x < w.toInt()) {
            val idx = (i0 + (x + 0.5) * jePixel).toInt().coerceIn(0, hu.size - 1)
            val y = hu[idx] * skala * 1.414f  // RMS -> Spitze eines Sinus
            if (x == 0) { pfadO.moveTo(0f, (mitteY - y).coerceIn(0f, hoehe)); pfadU.moveTo(0f, (mitteY + y).coerceIn(0f, hoehe)) }
            else { pfadO.lineTo(x.toFloat(), (mitteY - y).coerceIn(0f, hoehe)); pfadU.lineTo(x.toFloat(), (mitteY + y).coerceIn(0f, hoehe)) }
            x += 2
        }
        drawPath(pfadO, huelleFarbe, style = Stroke(1.2f)); drawPath(pfadU, huelleFarbe.copy(alpha = 0.5f), style = Stroke(1f))
    }
    // Cursor
    for ((c, name) in listOf(cursorA to "A", cursorB to "B")) {
        c ?: continue
        val x = xVon(c)
        if (x < 0 || x > w) continue  // ausserhalb der Ansicht: nicht am Rand andeuten
        drawLine(cursorFarbe, Offset(x, 0f), Offset(x, hoehe), strokeWidth = 1.5f)
        text(messer, name, x + 3, 8f, stil.copy(color = cursorFarbe))
    }
    // Wiedergabe
    if (wiedergabe in von..bis) {
        val x = xVon(wiedergabe.toDouble())
        drawLine(Color.White.copy(alpha = 0.8f), Offset(x, 0f), Offset(x, hoehe))
    }
    text(messer, "x${f(ampZoom.toDouble(), if (ampZoom < 10) 1 else 0)}", w - 40, 2f, stil)
}

private fun hzZuX(hz: Double, von: Double, bis: Double, log: Boolean): Double =
    if (log) (ln(max(hz, 10.0)) - ln(max(von, 10.0))) / (ln(bis) - ln(max(von, 10.0))) else (hz - von) / (bis - von)

/** Breite der dB-Achse links im Spektrum (Pixel); das Diagramm beginnt dort. */
private const val SPEKTRUM_LINKS = 34f

private fun xZuHz(x: Double, von: Double, bis: Double, log: Boolean): Double =
    if (log) kotlin.math.exp(ln(max(von, 10.0)) + x * (ln(bis) - ln(max(von, 10.0)))) else von + x * (bis - von)

private fun DrawScope.zeichneSpektrum(
    s: Spektrum?, k: SpektrumKennwerte?, fVon: Double, fBis: Double, log: Boolean, dbBereich: Double,
    bandVon: Double?, bandBis: Double?, maus: Offset?, messer: TextMeasurer, stil: TextStyle,
    kurve: Color, markeFarbe: Color, cursorFarbe: Color
) {
    val links = SPEKTRUM_LINKS; val unten = 14f
    val w = size.width - links; val h = size.height - unten
    if (w <= 0 || h <= 0) return
    fun x(hz: Double) = (links + hzZuX(hz, fVon, fBis, log) * w).toFloat()
    val oben = s?.let { sp -> var m = -200.0; for (i in sp.pegelDb.indices) if (sp.frequenzHz[i] in fVon..fBis) m = max(m, sp.pegelDb[i]); m } ?: 0.0
    val dbOben = kotlin.math.ceil(oben / 10) * 10
    fun y(db: Double) = (((dbOben - db) / dbBereich) * h).toFloat().coerceIn(0f, h)
    // Gitter dB
    var db = dbOben
    while (db >= dbOben - dbBereich) {
        drawLine(Color(0xFF2A2A2A), Offset(links, y(db)), Offset(links + w, y(db)))
        text(messer, "${db.toInt()}", 0f, y(db) - 6, stil)
        db -= if (dbBereich > 60) 20 else 10
    }
    // Gitter Frequenz
    if (log) {
        for (dek in listOf(10.0, 100.0, 1000.0, 10000.0, 100000.0)) for (m in 1..9) {
            val f0 = dek * m
            if (f0 < fVon || f0 > fBis) continue
            val xx = x(f0)
            drawLine(if (m == 1) Color(0xFF333333) else Color(0xFF222222), Offset(xx, 0f), Offset(xx, h))
            if (m == 1 || m == 2 || m == 5) text(messer, hz(f0), xx + 2, h + 1, stil)
        }
    } else {
        val st = schritt(fBis - fVon, 6)
        var f0 = kotlin.math.ceil(fVon / st) * st
        while (f0 <= fBis) { val xx = x(f0); drawLine(Color(0xFF2A2A2A), Offset(xx, 0f), Offset(xx, h)); text(messer, hz(f0), xx + 2, h + 1, stil); f0 += st }
    }
    // Band
    if (bandVon != null || bandBis != null) {
        val a = x(max(bandVon ?: fVon, fVon)); val b = x(min(bandBis ?: fBis, fBis))
        if (b > a) drawRect(Color(0x2264B5F6), Offset(a, 0f), Size(b - a, h))
    }
    if (s == null) return
    // Kurve
    val pfad = Path(); var erster = true
    for (i in s.frequenzHz.indices) {
        val fq = s.frequenzHz[i]
        if (fq < fVon || fq > fBis || (log && fq <= 0)) continue
        val xx = x(fq); val yy = y(s.pegelDb[i])
        if (erster) { pfad.moveTo(xx, yy); erster = false } else pfad.lineTo(xx, yy)
    }
    drawPath(pfad, kurve, style = Stroke(1.3f))
    // Kennwerte
    k?.let {
        val xs = x(it.spitzeHz); val ys = y(it.spitzeDb)
        drawCircle(markeFarbe, 3.5f, Offset(xs, ys))
        text(messer, hz(it.spitzeHz), xs + 5, ys - 12, stil.copy(color = markeFarbe))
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
        val i = Math.round(fq / (s.frequenzHz.last() / (s.frequenzHz.size - 1))).toInt().coerceIn(0, s.pegelDb.size - 1)
        drawLine(cursorFarbe.copy(alpha = 0.7f), Offset(m.x, 0f), Offset(m.x, h))
        text(messer, "${hz(fq)}  ${f(s.pegelDb[i], 1)} dB", m.x + 4, 16f, stil.copy(color = cursorFarbe))
    }
    val info = messer.measure("FFT ${s.fftGroesse}, ${s.mittelungen}x gemittelt, ${f(s.aufloesungHz, 1)} Hz", stil)
    drawText(info, topLeft = Offset(size.width - info.size.width - 4, 2f))
}

private fun messzeile(
    a: Aufbereitet?, dauer: Double, teil: Pair<Double, Double>?, cursorA: Double?, cursorB: Double?,
    st: PulsStatistik?, k: SpektrumKennwerte?, s: Spektrum?
): String {
    if (a == null) return ""
    val teile = ArrayList<String>()
    val bereich = teil?.let { "Teil ${f(it.first * 1000, 1)}-${f(it.second * 1000, 1)} ms (${f((it.second - it.first) * 1000, 1)} ms)" }
        ?: "Ausschnitt ${f(dauer * 1000, 0)} ms"
    teile += "$bereich, ${f(a.rate / 1000.0, 1)} kHz"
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
        teile += "Spitze ${hz(it.spitzeHz)} (${f(it.spitzeDb, 1)} dB), -3 dB ${hz(it.band3Db.first)}-${hz(it.band3Db.second)}, " +
            "-10 dB ${hz(it.band10Db.first)}-${hz(it.band10Db.second)}, Quartile ${hz(it.quartileHz.first)} / ${hz(it.quartileHz.second)} / ${hz(it.quartileHz.third)}"
    }
    return teile.joinToString("  |  ")
}

/** Pulse als CSV (Semikolon, Punkt als Dezimaltrenner); Zeiten in Sekunden in der Aufnahme. */
private fun pulsCsv(pulse: List<Puls>, ausschnittBeginn: Double): String {
    val sb = StringBuilder("\uFEFFNr;Beginn_s;Ende_s;Dauer_ms;Periode_ms;Spitze_s;Spitze_dB\n")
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
    val sb = StringBuilder("\uFEFFFrequenz_Hz;Pegel_dB\n")
    for (i in s.frequenzHz.indices) sb.append(String.format(Locale.US, "%.3f;%.3f\n", s.frequenzHz[i], s.pegelDb[i]))
    return sb.toString()
}
