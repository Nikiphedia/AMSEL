package ch.etasystems.amsel.ui.uebersicht

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.karte.KartenPunkt
import ch.etasystems.amsel.core.karte.PunktStatus
import ch.etasystems.amsel.core.uebersicht.ArtErkennung
import ch.etasystems.amsel.core.uebersicht.ArtGruppe
import ch.etasystems.amsel.core.uebersicht.ArtStatus
import ch.etasystems.amsel.core.uebersicht.ArtZeile
import ch.etasystems.amsel.core.uebersicht.ArtenUebersicht
import ch.etasystems.amsel.core.uebersicht.UebersichtFilter
import ch.etasystems.amsel.core.uebersicht.UebersichtSortierung
import ch.etasystems.amsel.data.ProjectStore
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.ui.compare.CompareViewModel
import ch.etasystems.amsel.ui.compare.Dateidialog
import ch.etasystems.amsel.ui.karte.KartenFenster
import ch.etasystems.amsel.ui.theme.AmselTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val TAG = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val TAG_KURZ = DateTimeFormatter.ofPattern("dd.MM.")

private val GRUEN = Color(0xFF4CAF50)
private val ROT = Color(0xFFE57373)
private val GELB = Color(0xFFFFC107)

/** Hoechster Wert des Haeufigkeits-Schiebers; ganz rechts heisst "ohne Grenze". */
private const val ANZAHL_SKALA = 50

private enum class Filter(val text: String) { ALLE("Alle"), OFFEN("Mit offenen"), BESTAETIGT("Bestätigt"), VERWORFEN("Verworfen") }

private fun gruppenSchluessel(art: ArtZeile, g: ArtGruppe) = "${art.schluessel}|${g.tag}|${g.geraet}"

/**
 * Artenuebersicht in eigenem Fenster: alle Projekte unter einem Ordner einlesen (z.B. das
 * Ergebnis eines Stapels), je Art die Tage und Geraete zeigen, je Art oder je Tag und Geraet
 * die offenen Erkennungen bestaetigen oder verwerfen. "Anhoeren" zeigt die beste Erkennung im
 * Hauptfenster (Leertaste spielt ab). Am Schluss CSV und Karte der bestaetigten Arten.
 */
@Composable
fun ArtenFenster(
    viewModel: CompareViewModel,
    onSchliessen: () -> Unit,
    /** Diesen Ordner einlesen (aus dem Stapel: dessen Ordner); jede neue Anfrage liest neu */
    startAnfrage: Pair<File, Long>? = null
) {
    Window(
        onCloseRequest = onSchliessen,
        title = "AMSEL — Artenübersicht",
        state = rememberWindowState(size = DpSize(1100.dp, 800.dp)),
        // Leertaste = Abspielen/Pause im Hauptfenster (wie in der Karte)
        onPreviewKeyEvent = { e ->
            if (e.key != Key.Spacebar || e.type != KeyEventType.KeyUp) false
            else { viewModel.togglePlayPause(); true }
        }
    ) {
        AmselTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                ArtenInhalt(viewModel, startAnfrage)
            }
        }
    }
}

@Composable
private fun ArtenInhalt(viewModel: CompareViewModel, startAnfrage: Pair<File, Long>?) {
    val scope = rememberCoroutineScope()
    val einstellungen = remember { SettingsStore.load() }
    val sprache = when (einstellungen.speciesLanguage) {
        "EN" -> "en"
        "SCIENTIFIC" -> "scientific"
        else -> "de"
    }

    var ordner by remember { mutableStateOf<File?>(null) }
    var erkennungen by remember { mutableStateOf<List<ArtErkennung>>(emptyList()) }
    var projektZahl by remember { mutableStateOf(0) }
    var laedt by remember { mutableStateOf(false) }
    var arbeitet by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf("") }

    var filter by remember { mutableStateOf(Filter.ALLE) }
    var geraetFilter by remember { mutableStateOf("") }
    var suche by remember { mutableStateOf("") }
    var uFilter by remember { mutableStateOf(UebersichtFilter()) }
    var offenArten by remember { mutableStateOf(emptySet<String>()) }
    var nurBestaetigtExport by remember { mutableStateOf(true) }
    var karteOffen by remember { mutableStateOf(false) }
    var karteNurBestaetigt by remember { mutableStateOf(true) }
    val liste = rememberLazyListState()

    val arten = remember(erkennungen) { ArtenUebersicht.gruppiere(erkennungen) }
    val geraete = remember(erkennungen) { erkennungen.map { it.geraet }.distinct().sorted() }

    fun einlesen(o: File) {
        ordner = o
        laedt = true
        meldung = ""
        scope.launch {
            viewModel.uebersichtSpeichern()
            val (anzahl, liste, fehler) = withContext(Dispatchers.IO) {
                val dateien = ArtenUebersicht.projekteSuchen(o)
                val alle = ArrayList<ArtErkennung>()
                var kaputt = 0
                for (d in dateien) {
                    try { alle += ArtenUebersicht.lese(d, ProjectStore.load(d), sprache) } catch (_: Exception) { kaputt++ }
                }
                Triple(dateien.size, alle, kaputt)
            }
            projektZahl = anzahl
            erkennungen = liste
            laedt = false
            if (fehler > 0) meldung = "$fehler Projektdatei(en) nicht lesbar"
        }
    }

    /** Status der offenen Erkennungen setzen (oder [auchBearbeitete]: aller) und Projekte speichern. */
    fun setze(ziel: List<ArtErkennung>, neu: ArtStatus, auchBearbeitete: Boolean = false) {
        val betroffen = ziel.filter { auchBearbeitete || it.status == ArtStatus.OFFEN }
        if (betroffen.isEmpty()) return
        arbeitet = true
        scope.launch {
            val wer = SettingsStore.load().operatorName
            val offen = viewModel.uebersichtOffenesProjekt()
            val ok = HashSet<Pair<File, String>>()
            var fehler = 0
            for ((projekt, l) in betroffen.groupBy { it.projekt }) {
                val ziele = l.associate { it.annotationId to it.kandidat }
                try {
                    if (projekt.absoluteFile == offen) {
                        // Im Hauptfenster offen: dort setzen, damit nichts ueberschrieben wird
                        withContext(Dispatchers.Main) { viewModel.uebersichtStatus(ziele, neu) }
                    } else withContext(Dispatchers.IO) {
                        ProjectStore.save(ArtenUebersicht.setzeStatus(ProjectStore.load(projekt), ziele, neu, wer), projekt)
                    }
                    l.forEach { ok += it.projekt to it.annotationId }
                } catch (_: Exception) { fehler++ }
            }
            erkennungen = erkennungen.map { e ->
                if ((e.projekt to e.annotationId) in ok && betroffen.any { it.projekt == e.projekt && it.annotationId == e.annotationId && it.kandidat == e.kandidat })
                    e.copy(status = neu) else e
            }
            meldung = if (fehler > 0) "$fehler Projekt(e) konnten nicht gespeichert werden" else ""
            arbeitet = false
        }
    }

    fun anhoeren(e: ArtErkennung) {
        scope.launch {
            meldung = "lade ${e.dateiName}..."
            meldung = if (viewModel.uebersichtZeige(e.projekt, e.annotationId))
                "${e.artName}, ${e.dateiName}: im Hauptfenster gewählt (Leertaste spielt ab)"
            else "Projekt nicht ladbar: ${e.projekt.name}"
        }
    }

    // Gefilterte Sicht: erst Konfidenz und Haeufigkeit (zaehlt alle Erkennungen der Art), dann Status, Geraet, Suche
    val nachWerten = remember(arten, uFilter) { uFilter.anwenden(arten) }
    // Aus dem Stapel geoeffnet: dessen Ordner gleich einlesen
    LaunchedEffect(startAnfrage) { startAnfrage?.let { einlesen(it.first) } }
    // Anderer Filter oder andere Sortierung: an den Anfang (sonst haelt die Liste die bisher oberste Zeile fest)
    LaunchedEffect(uFilter, filter, geraetFilter, suche) { liste.scrollToItem(0) }
    val sichtbar = nachWerten.mapNotNull { art ->
        if (suche.isNotBlank() && !art.name.contains(suche, ignoreCase = true) && !art.wissName.contains(suche, ignoreCase = true)) return@mapNotNull null
        val gruppen = art.gruppen.filter { g ->
            (geraetFilter.isEmpty() || g.geraet == geraetFilter) && when (filter) {
                Filter.ALLE -> true
                Filter.OFFEN -> g.offen > 0
                Filter.BESTAETIGT -> g.gesamt == ArtStatus.BESTAETIGT
                Filter.VERWORFEN -> g.gesamt == ArtStatus.VERWORFEN
            }
        }
        if (gruppen.isEmpty()) null else art.copy(gruppen = gruppen)
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Ordner
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !laedt, onClick = {
                scope.launch {
                    Dateidialog.oeffnen(titel = "Ordner mit Projekten", startOrdner = ordner, ordnerErlaubt = true)
                        .firstOrNull()?.let { einlesen(if (it.isDirectory) it else it.absoluteFile.parentFile) }
                }
            }) { Text("Ordner...") }
            OutlinedButton(enabled = !laedt && ordner != null, onClick = { ordner?.let { einlesen(it) } }) { Text("Neu einlesen") }
            Text(
                ordner?.path ?: "Ordner mit Projekten wählen (z.B. Ergebnis eines Stapels); Unterordner werden durchsucht",
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        if (laedt || arbeitet) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (ordner != null && !laedt) {
            Text(
                "$projektZahl Projekt(e), ${arten.size} Art(en), ${erkennungen.size} Erkennung(en): " +
                    "${erkennungen.count { it.status == ArtStatus.BESTAETIGT }} bestätigt, " +
                    "${erkennungen.count { it.status == ArtStatus.VERWORFEN }} verworfen, " +
                    "${erkennungen.count { it.status == ArtStatus.OFFEN }} offen",
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Filter
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (f in Filter.entries) FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.text) })
            Spacer(Modifier.width(8.dp))
            GeraetWahl(geraete, geraetFilter) { geraetFilter = it }
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = suche, onValueChange = { suche = it }, singleLine = true,
                placeholder = { Text("Art suchen") }, modifier = Modifier.width(220.dp)
            )
        }
        WerteFilter(uFilter, { uFilter = it }, sichtbar = sichtbar.size, gesamt = arten.size)
        HorizontalDivider()

        // Kopf
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Kopf("Art", Modifier.weight(1f))
            Kopf("Tage", Modifier.width(48.dp))
            Kopf("Geräte", Modifier.width(140.dp))
            Kopf("Erkennungen", Modifier.width(150.dp))
            Kopf("Beste", Modifier.width(52.dp))
            Spacer(Modifier.width(300.dp))
        }

        LazyColumn(state = liste, modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(sichtbar, key = { it.schluessel }) { art ->
                val aufgeklappt = art.schluessel in offenArten
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { offenArten = if (aufgeklappt) offenArten - art.schluessel else offenArten + art.schluessel }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            (if (aufgeklappt) "▾ " else "▸ ") + art.name +
                                (if (art.wissName.isNotBlank() && art.wissName != art.name) "  (${art.wissName})" else ""),
                            style = MaterialTheme.typography.bodyMedium, color = statusFarbe(art.gesamt),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        Text("${art.tage}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(48.dp))
                        Text(art.geraete.joinToString(", ").ifEmpty { "-" }, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(140.dp))
                        Zahlen(art.anzahl, art.zahl(ArtStatus.BESTAETIGT), art.zahl(ArtStatus.VERWORFEN), art.zahl(ArtStatus.OFFEN), Modifier.width(150.dp))
                        Text("${(art.besteKonfidenz * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(52.dp))
                        Aktionen(
                            offen = art.zahl(ArtStatus.OFFEN), aktiv = !arbeitet, breite = 300,
                            onBestaetigen = { setze(art.erkennungen, ArtStatus.BESTAETIGT) },
                            onVerwerfen = { setze(art.erkennungen, ArtStatus.VERWORFEN) },
                            onAnhoeren = { anhoeren(art.gruppen.maxBy { it.besteKonfidenz }.beste) },
                            onZurueck = null
                        )
                    }
                    if (aufgeklappt) for (g in art.gruppen) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (g.tag?.format(TAG) ?: "ohne Datum") +
                                    (if (g.erste != null) "  ${g.erste.toString().take(5)}-${g.letzte.toString().take(5)}" else "") +
                                    (if (g.ortName.isNotBlank()) "  ${g.ortName}" else "") +
                                    (g.ort?.let { "  %.4f / %.4f".format(java.util.Locale.US, it.lat, it.lon) } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = statusFarbe(g.gesamt),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(48.dp))
                            Text(g.geraet.ifEmpty { "-" }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(140.dp))
                            Zahlen(g.anzahl, g.zahl(ArtStatus.BESTAETIGT), g.zahl(ArtStatus.VERWORFEN), g.offen, Modifier.width(150.dp))
                            Text("${(g.besteKonfidenz * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(52.dp))
                            Aktionen(
                                offen = g.offen, aktiv = !arbeitet, breite = 300,
                                onBestaetigen = { setze(g.erkennungen, ArtStatus.BESTAETIGT) },
                                onVerwerfen = { setze(g.erkennungen, ArtStatus.VERWORFEN) },
                                onAnhoeren = { anhoeren(g.beste) },
                                onZurueck = if (g.offen < g.anzahl) ({ setze(g.erkennungen, ArtStatus.OFFEN, auchBearbeitete = true) }) else null
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                }
            }
        }

        if (meldung.isNotEmpty()) Text(meldung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // Ausgabe
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = arten.isNotEmpty(), onClick = {
                scope.launch {
                    val ziel = Dateidialog.speichern(
                        titel = "Artenübersicht als CSV",
                        vorschlag = File(ordner ?: File("."), "artenuebersicht.csv"),
                        filter = listOf(Dateidialog.Filter("CSV (*.csv)", listOf("csv")))
                    ) ?: return@launch
                    var datei = ziel.datei
                    if (!datei.name.endsWith(".csv", ignoreCase = true)) datei = File(datei.path + ".csv")
                    try {
                        withContext(Dispatchers.IO) { ArtenUebersicht.schreibeCsv(datei, sichtbar, nurBestaetigtExport) }
                        meldung = "CSV geschrieben: ${datei.path}"
                    } catch (e: Exception) { meldung = "CSV nicht geschrieben: ${e.message}" }
                }
            }) { Text("CSV exportieren...") }
            Checkbox(checked = nurBestaetigtExport, onCheckedChange = { nurBestaetigtExport = it })
            Text("nur bestätigte (sonst alle mit Status); es gilt der Filter", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            Checkbox(checked = karteNurBestaetigt, onCheckedChange = { karteNurBestaetigt = it })
            Text("Karte: nur bestätigte", style = MaterialTheme.typography.bodySmall)
            FilledTonalButton(enabled = arten.isNotEmpty(), onClick = { karteOffen = !karteOffen }) {
                Text(if (karteOffen) "Karte schliessen" else "Karte")
            }
        }
    }

    if (karteOffen) {
        // Ein Punkt je Art, Tag und Geraet am Standort des Geraets
        val punkte = sichtbar.flatMap { art ->
            art.gruppen.filter { !karteNurBestaetigt || it.gesamt == ArtStatus.BESTAETIGT }.mapNotNull { g ->
                val ort = g.ort ?: return@mapNotNull null
                KartenPunkt(
                    annotationId = gruppenSchluessel(art, g),
                    audioFileId = "",
                    geo = ort,
                    label = "${art.name}  ${g.tag?.format(TAG_KURZ) ?: ""}  ${g.geraet}  (${g.anzahl})",
                    status = when (g.gesamt) {
                        ArtStatus.BESTAETIGT -> PunktStatus.BESTAETIGT
                        ArtStatus.VERWORFEN -> PunktStatus.ABGELEHNT
                        ArtStatus.UNKLAR -> PunktStatus.UNKLAR
                        ArtStatus.OFFEN -> PunktStatus.OFFEN
                    },
                    uhrzeit = g.erste?.toString()?.take(5).orEmpty()
                )
            }
        }
        KartenFenster(
            quelle = CompareViewModel.KartenQuelle(),
            onZeigeAnnotation = { schluessel ->
                // Klick: Art in der Liste aufklappen und hinscrollen
                val artSchluessel = schluessel.substringBefore('|')
                offenArten = offenArten + artSchluessel
                val i = sichtbar.indexOfFirst { it.schluessel == artSchluessel }
                if (i >= 0) scope.launch { liste.animateScrollToItem(i) }
            },
            onAbspielen = { viewModel.togglePlayPause() },
            onSchliessen = { karteOffen = false },
            festePunkte = punkte,
            titel = "AMSEL — Karte der Arten"
        )
    }
}

private fun statusFarbe(s: ArtStatus): Color = when (s) {
    ArtStatus.BESTAETIGT -> GRUEN
    ArtStatus.VERWORFEN -> ROT
    ArtStatus.UNKLAR -> GELB
    ArtStatus.OFFEN -> Color.Unspecified
}

@Composable
private fun Kopf(text: String, modifier: Modifier) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** "12  (3 b, 1 v, 8 o)" mit Farben */
@Composable
private fun Zahlen(gesamt: Int, bestaetigt: Int, verworfen: Int, offen: Int, modifier: Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$gesamt", style = MaterialTheme.typography.bodySmall)
        if (bestaetigt > 0) Text("$bestaetigt ok", style = MaterialTheme.typography.bodySmall, color = GRUEN)
        if (verworfen > 0) Text("$verworfen weg", style = MaterialTheme.typography.bodySmall, color = ROT)
        if (offen > 0) Text("$offen offen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Aktionen(
    offen: Int, aktiv: Boolean, breite: Int,
    onBestaetigen: () -> Unit, onVerwerfen: () -> Unit, onAnhoeren: () -> Unit, onZurueck: (() -> Unit)?
) {
    Row(modifier = Modifier.width(breite.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
        val klein = Modifier.height(26.dp)
        val rand = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
        OutlinedButton(onClick = onAnhoeren, enabled = aktiv, contentPadding = rand, modifier = klein) {
            Text("Anhören", style = MaterialTheme.typography.labelSmall)
        }
        FilledTonalButton(onClick = onBestaetigen, enabled = aktiv && offen > 0, contentPadding = rand, modifier = klein) {
            Text("Bestätigen", style = MaterialTheme.typography.labelSmall, color = if (aktiv && offen > 0) GRUEN else Color.Unspecified)
        }
        FilledTonalButton(onClick = onVerwerfen, enabled = aktiv && offen > 0, contentPadding = rand, modifier = klein) {
            Text("Verwerfen", style = MaterialTheme.typography.labelSmall, color = if (aktiv && offen > 0) ROT else Color.Unspecified)
        }
        if (onZurueck != null) TextButton(onClick = onZurueck, enabled = aktiv, contentPadding = rand, modifier = klein) {
            Text("zurücksetzen", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Konfidenz der Erkennung und Erkennungen je Art von/bis, Sortierung. */
@Composable
private fun WerteFilter(filter: UebersichtFilter, onFilter: (UebersichtFilter) -> Unit, sichtbar: Int, gesamt: Int) {
    val klein = MaterialTheme.typography.labelSmall
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(240.dp)) {
            Text("Konfidenz ${(filter.minKonfidenz * 100).roundToInt()} bis ${(filter.maxKonfidenz * 100).roundToInt()} %", style = klein)
            RangeSlider(
                value = filter.minKonfidenz..filter.maxKonfidenz,
                onValueChange = { r ->
                    onFilter(filter.copy(minKonfidenz = (r.start * 20).roundToInt() / 20f, maxKonfidenz = (r.endInclusive * 20).roundToInt() / 20f))
                },
                valueRange = 0f..1f, steps = 19, modifier = Modifier.height(28.dp)
            )
        }
        Column(Modifier.width(240.dp)) {
            val maxText = if (filter.maxAnzahl == UebersichtFilter.OHNE_GRENZE) "beliebig" else filter.maxAnzahl.toString()
            Text("Erkennungen je Art ${filter.minAnzahl} bis $maxText", style = klein)
            RangeSlider(
                value = filter.minAnzahl.coerceAtMost(ANZAHL_SKALA).toFloat()..filter.maxAnzahl.coerceAtMost(ANZAHL_SKALA).toFloat(),
                onValueChange = { r ->
                    val max = r.endInclusive.roundToInt()
                    onFilter(filter.copy(
                        minAnzahl = r.start.roundToInt().coerceAtLeast(1),
                        maxAnzahl = if (max >= ANZAHL_SKALA) UebersichtFilter.OHNE_GRENZE else max
                    ))
                },
                // stufenlos, gerundet: 48 Rasterpunkte waeren zu dicht
                valueRange = 1f..ANZAHL_SKALA.toFloat(), modifier = Modifier.height(28.dp)
            )
        }
        Text("Sortieren:", style = klein)
        for (s in UebersichtSortierung.entries) {
            FilterChip(selected = filter.sortierung == s, onClick = { onFilter(filter.copy(sortierung = s)) },
                label = { Text(s.text, style = klein) }, modifier = Modifier.height(28.dp))
        }
        if (filter.aktiv) {
            TextButton(onClick = { onFilter(UebersichtFilter(sortierung = filter.sortierung)) }) { Text("Filter aufheben", style = klein) }
            Text("$sichtbar von $gesamt Arten", style = klein, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun GeraetWahl(geraete: List<String>, gewaehlt: String, onWahl: (String) -> Unit) {
    var offen by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { offen = true }) {
            Text("Gerät: " + gewaehlt.ifEmpty { "alle" } + " ▾")
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            DropdownMenuItem(text = { Text("alle") }, onClick = { onWahl(""); offen = false })
            for (g in geraete) DropdownMenuItem(text = { Text(g.ifEmpty { "(ohne Gerät)" }) }, onClick = { onWahl(g); offen = false })
        }
    }
}
