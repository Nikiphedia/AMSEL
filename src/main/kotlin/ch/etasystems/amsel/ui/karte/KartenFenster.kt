package ch.etasystems.amsel.ui.karte

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.classifier.ModellVergleich
import ch.etasystems.amsel.core.karte.DateiOrt
import ch.etasystems.amsel.core.karte.Geo
import ch.etasystems.amsel.core.karte.GeoBereich
import ch.etasystems.amsel.ui.annotation.quellenFarbe
import ch.etasystems.amsel.core.karte.KachelLader
import ch.etasystems.amsel.core.karte.Kartengrundlage
import ch.etasystems.amsel.core.karte.KartenDaten
import ch.etasystems.amsel.core.karte.KartenPunkt
import ch.etasystems.amsel.core.karte.KartenTrack
import ch.etasystems.amsel.core.karte.PunktStatus
import ch.etasystems.amsel.core.karte.WebMercator
import ch.etasystems.amsel.ui.compare.CompareViewModel
import ch.etasystems.amsel.ui.theme.AmselTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ch.etasystems.amsel.ui.annotation.ListenFilter
import androidx.compose.ui.draw.clipToBounds
import ch.etasystems.amsel.ui.annotation.ListenFilterLeiste
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/** Ein Kachel-Lader fuer die ganze App (gemeinsamer Cache, gemeinsame Download-Grenze). */
private val kachelLader by lazy { KachelLader() }

/** Bereits dekodierte Kacheln; wird bei Bedarf geleert. */
private const val MAX_KACHELN_IM_SPEICHER = 300

/** Punkte innerhalb dieses Abstands (Pixel) gelten als ein Ort. */
private const val GRUPPEN_RADIUS_PX = 14f

private fun farbe(status: PunktStatus): Color = when (status) {
    PunktStatus.BESTAETIGT -> Color(0xFF4CAF50)
    PunktStatus.ABGELEHNT -> Color(0xFFE57373)
    PunktStatus.UNKLAR -> Color(0xFFFFC107)
    PunktStatus.OFFEN -> Color(0xFF42A5F5)
}

private val TRACK_FARBEN = listOf(Color(0xFFFF7043), Color(0xFFAB47BC), Color(0xFF26C6DA), Color(0xFFFFEE58))

/** Punkte, die bei der aktuellen Zoomstufe am selben Ort liegen. */
private class Gruppe(val pos: Offset, val punkte: MutableList<KartenPunkt>)

/**
 * Kartenfenster: Weg (track.gpx) und Erkennungen aller geladenen Aufnahmen auf OpenStreetMap
 * oder swisstopo (umschaltbar). Ziehen verschiebt, Mausrad zoomt, Klick auf einen Punkt zeigt
 * die Erkennung im Sonogramm; liegen mehrere am selben Ort, erscheint eine Auswahl.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun KartenFenster(
    quelle: CompareViewModel.KartenQuelle,
    onZeigeAnnotation: (String) -> Unit,
    onAbspielen: () -> Unit,
    onSchliessen: () -> Unit,
    /** Modellvergleich: Punkte nach Modell gefaerbt, je Modell ein- und ausblendbar */
    nachModell: Boolean = false,
    /** Anfang und Position je Datei (fuer Erkennungen ohne eigene Position) */
    ladeDateiOrte: suspend () -> Map<String, DateiOrt> = { emptyMap() },
    /** Fertige Punkte statt der Erkennungen aus [quelle] (z.B. Artenuebersicht); Klick liefert deren annotationId */
    festePunkte: List<KartenPunkt>? = null,
    titel: String = "AMSEL — Karte",
    /** Filter der Erkennungsliste (Konfidenz, Haeufigkeit, Status); null = ohne Filterleiste */
    listenFilter: ListenFilter? = null,
    onListenFilter: (ListenFilter) -> Unit = {}
) {
    Window(
        onCloseRequest = onSchliessen,
        title = titel,
        state = rememberWindowState(size = DpSize(960.dp, 720.dp)),
        // Space = Abspielen/Pause wie im Hauptfenster (gewaehlte Beobachtung mit Vor-/Nachlauf)
        onPreviewKeyEvent = { e ->
            if (e.key != Key.Spacebar) false
            else {
                if (e.type == KeyEventType.KeyUp) onAbspielen()
                true   // auch KeyDown verbrauchen, damit kein Knopf im Fenster ausgeloest wird
            }
        }
    ) {
        AmselTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                KartenInhalt(quelle, onZeigeAnnotation, nachModell, ladeDateiOrte, festePunkte, listenFilter, onListenFilter)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun KartenInhalt(
    quelle: CompareViewModel.KartenQuelle,
    onZeigeAnnotation: (String) -> Unit,
    nachModell: Boolean,
    ladeDateiOrte: suspend () -> Map<String, DateiOrt>,
    festePunkte: List<KartenPunkt>?,
    listenFilter: ListenFilter?,
    onListenFilter: (ListenFilter) -> Unit
) {
    var grundlage by remember { mutableStateOf(Kartengrundlage.SWISSTOPO_KARTE) }
    var zoom by remember { mutableStateOf(8) }
    var mitte by remember { mutableStateOf(Geo(46.8, 8.2)) }   // Schweiz, bis Daten da sind
    var groesse by remember { mutableStateOf(IntSize.Zero) }
    var eingepasst by remember { mutableStateOf(false) }
    var hinweis by remember { mutableStateOf("") }
    var auswahl by remember { mutableStateOf<List<KartenPunkt>>(emptyList()) }
    var auswahlOrt by remember { mutableStateOf(Offset.Zero) }
    val kacheln = remember { mutableStateMapOf<String, ImageBitmap?>() }
    val textMesser = rememberTextMeasurer()
    val dichte = LocalDensity.current

    var tracks by remember { mutableStateOf<List<KartenTrack>>(emptyList()) }
    var dateiOrte by remember { mutableStateOf<Map<String, DateiOrt>>(emptyMap()) }
    LaunchedEffect(quelle.dateien) {
        tracks = withContext(Dispatchers.IO) { KartenDaten.tracks(quelle.dateien) }
        dateiOrte = ladeDateiOrte()
    }
    // Gleicher Filter wie die Erkennungsliste; die Haeufigkeit zaehlt hier ueber alle geladenen Dateien
    val annotationen = remember(quelle.annotationen, listenFilter) {
        listenFilter?.anwenden(quelle.annotationen) ?: quelle.annotationen
    }
    val allePunkte = remember(annotationen, quelle.aktiveDateiId, tracks, dateiOrte, festePunkte) {
        festePunkte ?: KartenDaten.punkte(annotationen, quelle.aktiveDateiId, tracks, dateiOrte, quelle.dateien)
    }
    // Modellvergleich: Quellen in derselben Reihenfolge und Farbe wie Tabelle und Sonogramm
    val quellen = remember(allePunkte) {
        allePunkte.map { it.quelle }.filter { it.isNotEmpty() }.distinct()
            .sortedWith(compareBy<String>({ it in setOf("pirol", "sitta", "import") }, { ModellVergleich.quellenName(it) }))
    }
    var versteckt by remember { mutableStateOf(emptySet<String>()) }
    val punkte = if (nachModell) allePunkte.filter { it.quelle !in versteckt } else allePunkte
    val bereich = remember(punkte, tracks) {
        GeoBereich.um(punkte.map { it.geo } + tracks.flatMap { it.punkte })
    }

    fun einpassen() {
        val b = bereich ?: return
        if (groesse.width <= 0 || groesse.height <= 0) return
        mitte = Geo((b.minLat + b.maxLat) / 2, (b.minLon + b.maxLon) / 2)
        // Groesste Zoomstufe, bei der der Bereich mit Rand ins Fenster passt
        val rand = 60.0
        var z = grundlage.maxZoom
        while (z > 2) {
            val breite = WebMercator.xPixel(b.maxLon, z.toDouble()) - WebMercator.xPixel(b.minLon, z.toDouble())
            val hoehe = WebMercator.yPixel(b.minLat, z.toDouble()) - WebMercator.yPixel(b.maxLat, z.toDouble())
            if (breite <= groesse.width - rand && hoehe <= groesse.height - rand) break
            z--
        }
        zoom = min(z, 17)   // eine stehende Aufnahme nicht bis auf einzelne Haeuser
    }
    // Beim ersten Mal mit Daten und Fenstergroesse: alles zeigen
    LaunchedEffect(bereich, groesse) {
        if (!eingepasst && bereich != null && groesse.width > 0) {
            einpassen()
            eingepasst = true
        }
    }
    LaunchedEffect(grundlage) { zoom = zoom.coerceAtMost(grundlage.maxZoom) }

    // Bildschirm <-> Welt bei der aktuellen Zoomstufe
    val z = zoom.toDouble()
    val mitteX = WebMercator.xPixel(mitte.lon, z)
    val mitteY = WebMercator.yPixel(mitte.lat, z)
    fun aufSchirm(g: Geo) = Offset(
        (WebMercator.xPixel(g.lon, z) - mitteX + groesse.width / 2.0).toFloat(),
        (WebMercator.yPixel(g.lat, z) - mitteY + groesse.height / 2.0).toFloat()
    )
    fun ausSchirm(p: Offset) = Geo(
        WebMercator.lat(mitteY + p.y - groesse.height / 2.0, z),
        WebMercator.lon(mitteX + p.x - groesse.width / 2.0, z)
    )

    // Sichtbare Kacheln laden
    val n = 1 shl zoom
    val links = floor((mitteX - groesse.width / 2.0) / WebMercator.KACHEL).toInt()
    val rechts = floor((mitteX + groesse.width / 2.0) / WebMercator.KACHEL).toInt()
    val oben = floor((mitteY - groesse.height / 2.0) / WebMercator.KACHEL).toInt().coerceAtLeast(0)
    val unten = floor((mitteY + groesse.height / 2.0) / WebMercator.KACHEL).toInt().coerceAtMost(n - 1)
    val sichtbar = buildList {
        for (ty in oben..unten) for (tx in links..rechts) add(tx to ty)
    }
    LaunchedEffect(grundlage, zoom, links, rechts, oben, unten) {
        if (kacheln.size > MAX_KACHELN_IM_SPEICHER) kacheln.clear()
        for ((tx, ty) in sichtbar) {
            val schluessel = "${grundlage.schluessel}/$zoom/${((tx % n) + n) % n}/$ty"
            if (kacheln.containsKey(schluessel)) continue
            kacheln[schluessel] = null   // in Arbeit
            val g = grundlage
            val zz = zoom
            launch {
                try {
                    val bytes = kachelLader.kachel(g, zz, tx, ty)
                    val bild = bytes?.let {
                        try {
                            org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap()
                        } catch (_: Exception) { null }
                    }
                    if (bild != null) kacheln[schluessel] = bild
                } finally {
                    // Fehlgeschlagen oder abgebrochen (Karte verschoben): Eintrag "in Arbeit" entfernen,
                    // sonst wird die Kachel bis zum Leeren des Speichers nie wieder versucht
                    if (kacheln.containsKey(schluessel) && kacheln[schluessel] == null) kacheln.remove(schluessel)
                }
            }
        }
    }

    // Gruppen fuer Zeichnen und Klick. Im Modellvergleich je Quelle eigene Gruppen, seitlich
    // versetzt, damit sie bei stehender Aufnahme (alle am selben Ort) nebeneinander sichtbar sind.
    val gruppen = run {
        val liste = ArrayList<Gruppe>()
        for (p in punkte) {
            val versatz = if (nachModell && quellen.size > 1)
                (quellen.indexOf(p.quelle) - (quellen.size - 1) / 2f) * 2.2f * GRUPPEN_RADIUS_PX else 0f
            val pos = aufSchirm(p.geo) + Offset(versatz, 0f)
            val g = liste.firstOrNull {
                (it.pos - pos).getDistance() < GRUPPEN_RADIUS_PX && (!nachModell || it.punkte[0].quelle == p.quelle)
            }
            if (g != null) g.punkte += p else liste += Gruppe(pos, mutableListOf(p))
        }
        liste
    }
    val aktuelleGruppen by rememberUpdatedState(gruppen)
    val aktuellesZeigen by rememberUpdatedState(onZeigeAnnotation)

    Column(modifier = Modifier.fillMaxSize()) {
        // Kopfzeile: Grundlage, Einpassen, Zahlen, Legende
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (g in Kartengrundlage.entries) {
                FilterChip(selected = grundlage == g, onClick = { grundlage = g }, label = { Text(g.anzeigeName) })
            }
            TextButton(onClick = { einpassen() }, enabled = bereich != null) { Text("Alles zeigen") }
            Spacer(Modifier.weight(1f))
            if (nachModell) {
                // Je Modell ein- und ausblenden
                quellen.forEachIndexed { i, q ->
                    FilterChip(
                        selected = q !in versteckt,
                        onClick = { versteckt = if (q in versteckt) versteckt - q else versteckt + q },
                        label = { Text(ModellVergleich.quellenName(q)) },
                        leadingIcon = { Box(Modifier.size(10.dp).background(quellenFarbe(i), CircleShape)) }
                    )
                }
            } else for (s in PunktStatus.entries) {
                Box(Modifier.size(10.dp).background(farbe(s), CircleShape))
                Text(
                    when (s) {
                        PunktStatus.BESTAETIGT -> "bestätigt"
                        PunktStatus.ABGELEHNT -> "abgelehnt"
                        PunktStatus.UNKLAR -> "unklar"
                        PunktStatus.OFFEN -> "offen"
                    },
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        if (listenFilter != null && festePunkte == null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ListenFilterLeiste(listenFilter, onListenFilter, modifier = Modifier.width(420.dp), mitTasten = false)
                Text(
                    "${punkte.size} Punkt(e)" + if (listenFilter.aktiv) ", Filter wie in der Erkennungsliste" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (listenFilter.aktiv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        // clipToBounds: Kacheln am Rand ragen sonst ueber die Kopfzeilen (Filterleiste war verdeckt)
        Box(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color(0xFF2B2B2B))) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { groesse = it }
                    .pointerInput(Unit) {
                        detectDragGestures { change, ziehen ->
                            change.consume()
                            // Aktuelle Werte lesen (nicht die beim Start der Geste)
                            val zz = zoom.toDouble()
                            val x = WebMercator.xPixel(mitte.lon, zz) - ziehen.x
                            val y = WebMercator.yPixel(mitte.lat, zz) - ziehen.y
                            mitte = Geo(WebMercator.lat(y, zz), WebMercator.lon(x, zz))
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { ort ->
                            val g = aktuelleGruppen.minByOrNull { (it.pos - ort).getDistance() }
                                ?.takeIf { (it.pos - ort).getDistance() < GRUPPEN_RADIUS_PX }
                            when {
                                g == null -> auswahl = emptyList()
                                g.punkte.size == 1 -> aktuellesZeigen(g.punkte[0].annotationId)
                                else -> {
                                    auswahl = g.punkte.sortedBy { it.uhrzeit }
                                    auswahlOrt = ort
                                }
                            }
                        }
                    }
                    .onPointerEvent(PointerEventType.Scroll) { ereignis ->
                        val c = ereignis.changes.firstOrNull() ?: return@onPointerEvent
                        val neu = (zoom + if (c.scrollDelta.y < 0) 1 else -1).coerceIn(2, grundlage.maxZoom)
                        if (neu == zoom) return@onPointerEvent
                        // Ort unter dem Mauszeiger bleibt stehen
                        val unterZeiger = ausSchirm(c.position)
                        val nz = neu.toDouble()
                        val zx = WebMercator.xPixel(unterZeiger.lon, nz) - (c.position.x - groesse.width / 2.0)
                        val zy = WebMercator.yPixel(unterZeiger.lat, nz) - (c.position.y - groesse.height / 2.0)
                        mitte = Geo(WebMercator.lat(zy, nz), WebMercator.lon(zx, nz))
                        zoom = neu
                        c.consume()
                    }
                    .onPointerEvent(PointerEventType.Move) { ereignis ->
                        val ort = ereignis.changes.firstOrNull()?.position ?: return@onPointerEvent
                        val g = gruppen.firstOrNull { (it.pos - ort).getDistance() < GRUPPEN_RADIUS_PX }
                        val vorsatz = if (nachModell && g != null) ModellVergleich.quellenName(g.punkte[0].quelle) + ": " else ""
                        hinweis = vorsatz + when {
                            g == null -> ""
                            g.punkte.size == 1 -> g.punkte[0].let { "${it.uhrzeit}  ${it.label}".trim() + if (it.geschaetzt) "  (Ort vom Weg)" else "" }
                            else -> "${g.punkte.size} Erkennungen: ${g.punkte.map { it.label.substringBefore(" (") }.distinct().take(4).joinToString(", ")}"
                        }
                    }
            ) {
                // Kacheln
                for ((tx, ty) in sichtbar) {
                    val bild = kacheln["${grundlage.schluessel}/$zoom/${((tx % n) + n) % n}/$ty"] ?: continue
                    val x = (tx * WebMercator.KACHEL - mitteX + size.width / 2.0).roundToInt()
                    val y = (ty * WebMercator.KACHEL - mitteY + size.height / 2.0).roundToInt()
                    drawImage(bild, dstOffset = IntOffset(x, y), dstSize = IntSize(WebMercator.KACHEL, WebMercator.KACHEL))
                }
                // Wege
                tracks.forEachIndexed { i, t ->
                    if (t.punkte.size < 2) return@forEachIndexed
                    val pfad = Path()
                    t.punkte.forEachIndexed { j, g ->
                        val p = aufSchirm(g)
                        if (j == 0) pfad.moveTo(p.x, p.y) else pfad.lineTo(p.x, p.y)
                    }
                    drawPath(pfad, Color.Black.copy(alpha = 0.5f), style = Stroke(width = 6f))
                    drawPath(pfad, TRACK_FARBEN[i % TRACK_FARBEN.size], style = Stroke(width = 3.5f))
                    if (t.punkte.size == 1) drawCircle(TRACK_FARBEN[i % TRACK_FARBEN.size], 5f, aufSchirm(t.punkte[0]))
                }
                // Erkennungen: Gruppen mit Anzahl, Farbe nach dem haeufigsten Status
                for (g in gruppen) {
                    val status = g.punkte.groupingBy { it.status }.eachCount().maxByOrNull { it.value }!!.key
                    val aktiv = g.punkte.any { it.annotationId == quelle.aktiveAnnotationId }
                    val r = if (g.punkte.size > 1) 11f else 7f
                    drawCircle(if (aktiv) Color.White else Color.Black, r + 2.5f, g.pos)
                    val fuellung = if (nachModell) quellenFarbe(quellen.indexOf(g.punkte[0].quelle).coerceAtLeast(0)) else farbe(status)
                    drawCircle(fuellung, r, g.pos)
                    if (g.punkte.size > 1) {
                        val text = textMesser.measure(
                            g.punkte.size.toString(),
                            TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                        )
                        drawText(text, topLeft = g.pos - Offset(text.size.width / 2f, text.size.height / 2f))
                    }
                }
            }

            // Hinweis zum Punkt unter dem Mauszeiger, Quellenangabe, leere Karte
            if (hinweis.isNotEmpty()) {
                Text(
                    hinweis,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
            Text(
                grundlage.quellenangabe,
                style = MaterialTheme.typography.labelSmall,
                color = Color.Black,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .background(Color.White.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 1.dp)
            )
            Text(
                "${punkte.size} Erkennungen mit Position, ${tracks.size} Weg(e)" +
                    if (bereich == null) ". Keine Positionen: Erkennungen ohne Lat/Lon und kein track.gpx neben der Aufnahme." else "",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp)
            )

            // Auswahl, wenn mehrere Erkennungen am selben Ort liegen
            DropdownMenu(
                expanded = auswahl.isNotEmpty(),
                onDismissRequest = { auswahl = emptyList() },
                offset = with(dichte) { DpOffset(auswahlOrt.x.toDp(), auswahlOrt.y.toDp() - (groesse.height).toDp()) }
            ) {
                for (p in auswahl) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(farbe(p.status), CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Text("${p.uhrzeit}  ${p.label}".trim(), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        onClick = {
                            auswahl = emptyList()
                            onZeigeAnnotation(p.annotationId)
                        }
                    )
                }
            }
        }
    }
}
