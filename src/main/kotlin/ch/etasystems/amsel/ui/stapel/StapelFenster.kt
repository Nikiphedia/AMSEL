package ch.etasystems.amsel.ui.stapel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import ch.etasystems.amsel.core.classifier.ScanHerkunft
import ch.etasystems.amsel.core.importer.ImportRegister
import ch.etasystems.amsel.core.importer.StapelArt
import ch.etasystems.amsel.core.importer.StapelEintrag
import ch.etasystems.amsel.core.importer.StapelSuche
import ch.etasystems.amsel.core.importer.Vorauslesen
import ch.etasystems.amsel.data.ModelEntry
import ch.etasystems.amsel.data.ModelRegistry
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.ui.compare.CompareViewModel
import ch.etasystems.amsel.ui.compare.Dateidialog
import ch.etasystems.amsel.ui.compare.ScanNachfrageDialog
import ch.etasystems.amsel.ui.theme.AmselTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Was mit Sitta-Aufnahmen geschieht (wird vor dem Start gefragt). */
private enum class SittaVorgehen(val text: String) {
    SCANNEN("Mit AMSEL scannen"),
    TABELLEN("Sitta-Tabellen einlesen (Ortung, BirdNET von Sitta)"),
    BEIDES("Beides"),
    AUSLASSEN("Auslassen")
}

/** Antwort auf die Nachfrage bei schon vorhandenen Erkennungen. null-Modell = ueberspringen. */
private data class ScanAntwort(val modellDatei: String?, val auchAeltere: Boolean)

/** Offene Nachfrage waehrend des Laufs. */
private class Nachfrage(
    val dateiName: String,
    val vorhanden: List<ScanHerkunft.Vorhanden>,
    val antwort: CompletableDeferred<ScanAntwort?>   // null = Stapel abbrechen
)

private enum class Stand { WARTET, LAEUFT, FERTIG, UEBERSPRUNGEN, FEHLER }

private val DATUM = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")

private class Zeile(val eintrag: StapelEintrag) {
    var stand by mutableStateOf(Stand.WARTET)
    var meldung by mutableStateOf("")
}

/**
 * Stapelverarbeitung in eigenem Fenster: Ordner waehlen, AMSEL zeigt, was es gefunden hat
 * (PIROL-Sessions, Sitta-Aufnahmen, Aufnahmen), dann laeuft alles der Reihe nach im Hauptfenster:
 * laden, scannen, Projekt neben der Aufnahme speichern, Raven-Tabelle daneben.
 * Hat eine Datei schon Erkennungen, fragt der Stapel nach (Modell, ueberspringen, fuer alle).
 * Fenster schliessen oder "Abbrechen" haelt nach der laufenden Datei an.
 */
@Composable
fun StapelFenster(viewModel: CompareViewModel, onSchliessen: () -> Unit) {
    Window(
        onCloseRequest = onSchliessen,
        title = "AMSEL — Stapelverarbeitung",
        state = rememberWindowState(size = DpSize(760.dp, 720.dp))
    ) {
        AmselTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                StapelInhalt(viewModel)
            }
        }
    }
}

@Composable
private fun StapelInhalt(viewModel: CompareViewModel) {
    val scope = rememberCoroutineScope()
    val einstellungen = remember { SettingsStore.load() }
    val modelle: List<ModelEntry> = remember {
        val registry = ModelRegistry()
        registry.load().models.filter { registry.isModelAvailable(it.filename) }
    }

    var ordner by remember { mutableStateOf<File?>(null) }
    var unterordner by remember { mutableStateOf(true) }
    var suche by remember { mutableStateOf(false) }
    val zeilen = remember { mutableStateListOf<Zeile>() }

    var pirolImportieren by remember { mutableStateOf(true) }
    var pirolScannen by remember { mutableStateOf(false) }
    var aufnahmenScannen by remember { mutableStateOf(true) }
    var ravenDaneben by remember { mutableStateOf(true) }
    var sitta by remember { mutableStateOf<SittaVorgehen?>(null) }   // muss gewaehlt werden, wenn Sitta da ist
    var modell by remember {
        mutableStateOf(einstellungen.activeModelFilename.takeIf { a -> modelle.any { it.filename == a } } ?: modelle.firstOrNull()?.filename.orEmpty())
    }
    var fehler by remember { mutableStateOf("") }

    var lauf by remember { mutableStateOf<Job?>(null) }
    var abbrechen by remember { mutableStateOf(false) }
    var nachfrage by remember { mutableStateOf<Nachfrage?>(null) }
    var fuerAlle by remember { mutableStateOf(false) }
    var antwortFuerAlle by remember { mutableStateOf<ScanAntwort?>(null) }

    val laeuft = lauf?.isActive == true
    val anzahl = zeilen.groupingBy { it.eintrag.art }.eachCount()
    val hatSitta = (anzahl[StapelArt.SITTA_AUFNAHME] ?: 0) > 0

    fun durchsuchen(o: File) {
        ordner = o
        suche = true
        scope.launch {
            val gefunden = withContext(Dispatchers.IO) { StapelSuche.suche(o, unterordner) }
            zeilen.clear()
            zeilen.addAll(gefunden.map { Zeile(it) })
            sitta = null
            suche = false
        }
    }

    /** Nachfrage, wenn die geladene Datei schon Erkennungen hat; null = Stapel abbrechen. */
    suspend fun entscheide(dateiName: String): ScanAntwort? {
        val vorhanden = viewModel.vorhandeneScans()
        if (vorhanden.isEmpty()) return ScanAntwort(modell, true)
        antwortFuerAlle?.let { return it }
        val frage = Nachfrage(dateiName, vorhanden, CompletableDeferred())
        nachfrage = frage
        val antwort = frage.antwort.await()
        nachfrage = null
        if (antwort != null && fuerAlle) antwortFuerAlle = antwort
        return antwort
    }

    fun starten() {
        abbrechen = false
        antwortFuerAlle = null
        fuerAlle = false
        zeilen.forEach { it.stand = Stand.WARTET; it.meldung = "" }
        // Der Scan stellt das gewaehlte Modell als aktives ein; nach dem Lauf wieder das vorherige
        val vorherigesModell = SettingsStore.load().activeModelFilename
        fun scannenFuer(e: StapelEintrag) = when (e.art) {
            StapelArt.PIROL_SESSION -> pirolScannen
            StapelArt.AUFNAHME -> aufnahmenScannen
            StapelArt.SITTA_AUFNAHME -> sitta == SittaVorgehen.SCANNEN || sitta == SittaVorgehen.BEIDES
        }
        fun tabellenFuer(e: StapelEintrag) = e.art == StapelArt.SITTA_AUFNAHME &&
            (sitta == SittaVorgehen.TABELLEN || sitta == SittaVorgehen.BEIDES)
        fun ladenFuer(e: StapelEintrag) = when (e.art) {
            StapelArt.PIROL_SESSION -> pirolImportieren || pirolScannen
            StapelArt.AUFNAHME -> aufnahmenScannen
            StapelArt.SITTA_AUFNAHME -> scannenFuer(e) || tabellenFuer(e)
        }
        lauf = scope.launch {
          // Liest den naechsten Eintrag von der Platte, waehrend der aktuelle gescannt wird
          var vorauslesen: kotlinx.coroutines.Job? = null
          try {
            for ((i, z) in zeilen.withIndex()) {
                if (abbrechen) break
                val e = z.eintrag
                val scannen = scannenFuer(e)
                val tabellen = tabellenFuer(e)
                val laden = ladenFuer(e)
                if (!laden) {
                    z.stand = Stand.UEBERSPRUNGEN
                    z.meldung = "nicht gewählt"
                    continue
                }
                z.stand = Stand.LAEUFT
                val beginn = System.nanoTime()
                try {
                    val plan = withContext(Dispatchers.IO) { ImportRegister.plane(e.pfad) }
                    if (plan == null) {
                        z.stand = Stand.FEHLER; z.meldung = "AMSEL kann das nicht laden"; continue
                    }
                    z.meldung = "laden..."
                    // Ein noch laufendes Vorauslesen (dieser Eintrag) beenden: der Import liest jetzt selbst
                    vorauslesen?.cancel()
                    val geladen = viewModel.stapelLaden(plan)
                    // Erst nach dem Laden starten, damit es nicht mit dem Import um die Platte konkurriert
                    zeilen.drop(i + 1).firstOrNull { ladenFuer(it.eintrag) }?.let { naechste ->
                        vorauslesen = launch { Vorauslesen.lese(Vorauslesen.dateien(naechste.eintrag)) }
                    }
                    if (!geladen) {
                        z.stand = Stand.FEHLER; z.meldung = "Laden fehlgeschlagen (siehe Statuszeile)"; continue
                    }
                    val name = viewModel.stapelDateiName() ?: e.pfad.name
                    val teile = ArrayList<String>()
                    if (tabellen) {
                        var gelesen = 0
                        for (t in e.sittaTabellen) if (viewModel.stapelTabelle(t)) gelesen++
                        teile += "$gelesen Sitta-Tabelle(n)"
                    }
                    var gescannt = false
                    if (scannen) {
                        z.meldung = "prüfe vorhandene Erkennungen..."
                        val antwort = entscheide(name)
                        when {
                            antwort == null -> { abbrechen = true; z.stand = Stand.UEBERSPRUNGEN; z.meldung = "Stapel abgebrochen"; break }
                            antwort.modellDatei == null -> teile += "Scan übersprungen"
                            else -> {
                                z.meldung = "scannen (${ScanHerkunft.artFuerDatei(antwort.modellDatei)})..."
                                val ausgelassen = viewModel.stapelScan(antwort.modellDatei, antwort.auchAeltere)
                                if (ausgelassen.isNotEmpty()) teile += "nicht gescannt: ${ausgelassen.joinToString(", ")}"
                                gescannt = true
                                teile += "gescannt mit ${modelle.firstOrNull { it.filename == antwort.modellDatei }?.let { ch.etasystems.amsel.ui.compare.modellBezeichnung(it, modelle) } ?: antwort.modellDatei}"
                            }
                        }
                    }
                    z.meldung = "speichern..."
                    val tabelle = viewModel.stapelSpeichern(ravenDaneben && (gescannt || tabellen))
                    if (tabelle != null) teile += tabelle.name
                    teile += "Projekt gespeichert"
                    teile += String.format(java.util.Locale.US, "%.1f s", (System.nanoTime() - beginn) / 1e9)
                    z.stand = Stand.FERTIG
                    z.meldung = teile.joinToString(", ")
                } catch (ex: kotlinx.coroutines.CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    z.stand = Stand.FEHLER
                    z.meldung = ex.message ?: ex.toString()
                }
            }
          } finally {
            vorauslesen?.cancel()
            val s = SettingsStore.load()
            if (s.activeModelFilename != vorherigesModell) SettingsStore.save(s.copy(activeModelFilename = vorherigesModell))
          }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Ordner
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !laeuft, onClick = {
                scope.launch {
                    Dateidialog.oeffnen(
                        titel = "Ordner für den Stapel",
                        startOrdner = ordner,
                        ordnerErlaubt = true
                    ).firstOrNull()?.let { gewaehlt -> durchsuchen(if (gewaehlt.isDirectory) gewaehlt else gewaehlt.absoluteFile.parentFile) }
                }
            }) { Text("Ordner...") }
            Text(
                ordner?.path ?: "Ordner wählen (Pfad in der Adresszeile eingeben, dann Öffnen)",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = unterordner, enabled = !laeuft, onCheckedChange = { unterordner = it; ordner?.let { o -> durchsuchen(o) } })
            Text("Unterordner einbeziehen", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(16.dp))
            if (suche) Text("suche...", style = MaterialTheme.typography.bodySmall)
            else if (ordner != null) Text(
                "Gefunden: ${anzahl[StapelArt.PIROL_SESSION] ?: 0} PIROL-Session(s), " +
                    "${anzahl[StapelArt.AUFNAHME] ?: 0} Aufnahme(n), ${anzahl[StapelArt.SITTA_AUFNAHME] ?: 0} Sitta-Aufnahme(n)",
                style = MaterialTheme.typography.bodySmall
            )
        }
        // Zeitraum der gefundenen Aufnahmen (ohne reine Dateidaten)
        val zeiten = zeilen.mapNotNull { z -> z.eintrag.zeitpunkt?.takeIf { !z.eintrag.zeitAusDateidatum } }
        if (!suche && zeiten.isNotEmpty()) {
            val von = zeiten.min().toLocalDate()
            val bis = zeiten.max().toLocalDate()
            Text(
                "Zeitraum: " + (if (von == bis) von.format(DATUM) else "${von.format(DATUM)} bis ${bis.format(DATUM)}") +
                    (if (zeilen.any { it.eintrag.zeitAusDateidatum }) "  (grau = nur Dateidatum)" else ""),
                style = MaterialTheme.typography.bodySmall
            )
        }
        HorizontalDivider()

        // Aufgaben
        if ((anzahl[StapelArt.PIROL_SESSION] ?: 0) > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = pirolImportieren, enabled = !laeuft, onCheckedChange = { pirolImportieren = it })
                Text("PIROL-Sessions importieren (je Session ein Projekt)", style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = pirolScannen, enabled = !laeuft, onCheckedChange = { pirolScannen = it })
                Text("PIROL-Sessions zusätzlich mit AMSEL scannen (Modellvergleich)", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if ((anzahl[StapelArt.AUFNAHME] ?: 0) > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = aufnahmenScannen, enabled = !laeuft, onCheckedChange = { aufnahmenScannen = it })
                Text("Aufnahmen scannen (Projekt neben der Aufnahme)", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (hatSitta) {
            Text("Sitta-Aufnahmen: was soll geschehen?", style = MaterialTheme.typography.labelLarge,
                color = if (sitta == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            for (v in SittaVorgehen.entries) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.selectable(selected = sitta == v, enabled = !laeuft, onClick = { sitta = v })) {
                    RadioButton(selected = sitta == v, enabled = !laeuft, onClick = { sitta = v })
                    Text(v.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = ravenDaneben, enabled = !laeuft, onCheckedChange = { ravenDaneben = it })
            Text("Raven-Tabelle neben jede gescannte Aufnahme (<Name>.amsel.selections.txt)", style = MaterialTheme.typography.bodyMedium)
        }
        if (modelle.isNotEmpty()) {
            Text("Modell für die Scans:", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (m in modelle) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.selectable(selected = modell == m.filename, enabled = !laeuft, onClick = { modell = m.filename })) {
                        RadioButton(selected = modell == m.filename, enabled = !laeuft, onClick = { modell = m.filename })
                        Text(ch.etasystems.amsel.ui.compare.modellBezeichnung(m, modelle), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(
                "Hat eine Datei schon Erkennungen, fragt der Stapel nach: Modell wählen, ersetzen oder dazu, überspringen.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (fehler.isNotEmpty()) Text(fehler, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

        // Start / Abbrechen
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !laeuft && zeilen.isNotEmpty() && !suche,
                onClick = {
                    val scanGewuenscht = pirolScannen || aufnahmenScannen ||
                        sitta == SittaVorgehen.SCANNEN || sitta == SittaVorgehen.BEIDES
                    fehler = when {
                        hatSitta && sitta == null -> "Bitte wählen, was mit den Sitta-Aufnahmen geschehen soll."
                        scanGewuenscht && modelle.isEmpty() -> "Kein Modell vorhanden (Einstellungen > Modelle)."
                        scanGewuenscht -> OnnxBirdNetV3.pruefeAuswahl(modell) ?: ""
                        else -> ""
                    }
                    if (fehler.isEmpty()) starten()
                }
            ) { Text("Starten") }
            TextButton(enabled = laeuft && !abbrechen, onClick = { abbrechen = true }) {
                Text(if (abbrechen && laeuft) "hält nach der laufenden Datei an..." else "Abbrechen")
            }
            Spacer(Modifier.weight(1f))
            val fertig = zeilen.count { it.stand != Stand.WARTET && it.stand != Stand.LAEUFT }
            if (zeilen.isNotEmpty()) Text("$fertig / ${zeilen.size}", style = MaterialTheme.typography.labelMedium)
        }
        if (laeuft && zeilen.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { zeilen.count { it.stand != Stand.WARTET && it.stand != Stand.LAEUFT }.toFloat() / zeilen.size },
                modifier = Modifier.fillMaxWidth()
            )
        }
        HorizontalDivider()

        // Liste
        val liste = rememberLazyListState()
        val aktuell = zeilen.indexOfFirst { it.stand == Stand.LAEUFT }
        LaunchedEffect(aktuell) { if (aktuell >= 0) liste.animateScrollToItem(aktuell) }
        LazyColumn(state = liste, modifier = Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(zeilen) { _, z ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (z.stand) {
                            Stand.WARTET -> "  "
                            Stand.LAEUFT -> ">"
                            Stand.FERTIG -> "ok"
                            Stand.UEBERSPRUNGEN -> "-"
                            Stand.FEHLER -> "!"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (z.stand == Stand.FEHLER) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(24.dp)
                    )
                    // Datum und Uhrzeit der Aufnahme; grau, wenn nur das Dateidatum bekannt ist.
                    // In der doppelten Stunde der Zeitumstellung mit UTC-Versatz.
                    Text(
                        StapelSuche.zeitText(z.eintrag),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (z.eintrag.zeitAusDateidatum) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(170.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            (ordner?.let { o -> z.eintrag.pfad.relativeToOrNull(o)?.path } ?: z.eintrag.pfad.name) +
                                when (z.eintrag.art) {
                                    StapelArt.PIROL_SESSION -> "  (PIROL)"
                                    StapelArt.SITTA_AUFNAHME -> "  (Sitta)"
                                    StapelArt.AUFNAHME -> ""
                                },
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (z.meldung.isNotEmpty()) Text(
                            z.meldung, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
    }

    // Nachfrage waehrend des Laufs
    nachfrage?.let { f ->
        ScanNachfrageDialog(
            dateiName = f.dateiName,
            vorhanden = f.vorhanden,
            modelle = modelle,
            aktivesModell = modell,
            onScannen = { datei, aeltere -> f.antwort.complete(ScanAntwort(datei, aeltere)) },
            onAbbrechen = { f.antwort.complete(null) },
            onUeberspringen = { f.antwort.complete(ScanAntwort(null, false)) },
            fuerAlle = fuerAlle,
            onFuerAlle = { fuerAlle = it },
            abbrechenText = "Stapel abbrechen"
        )
    }
}
