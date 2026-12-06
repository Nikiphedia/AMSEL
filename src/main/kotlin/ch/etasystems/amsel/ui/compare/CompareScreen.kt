package ch.etasystems.amsel.ui.compare

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.ui.annotation.AnnotationPanel
import ch.etasystems.amsel.ui.annotation.CandidatePanel
import ch.etasystems.amsel.ui.annotation.AudiofilesPanel
import ch.etasystems.amsel.ui.reference.ReferenceEditorScreen
import ch.etasystems.amsel.ui.results.SonogramGallery
import ch.etasystems.amsel.ui.settings.AudioMetadataDialog
import ch.etasystems.amsel.ui.settings.NewProjectDialog
import ch.etasystems.amsel.ui.settings.UnifiedSettingsDialog
import ch.etasystems.amsel.core.spectrogram.Colormap
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Sync
import ch.etasystems.amsel.ui.layout.UndockPanelState
import ch.etasystems.amsel.ui.layout.UndockablePanel
import ch.etasystems.amsel.ui.layout.VerticalSplitter
import ch.etasystems.amsel.ui.sonogram.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.*
import java.io.File
import kotlinx.coroutines.launch
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import ch.etasystems.amsel.core.export.AudioExporter
import ch.etasystems.amsel.core.export.SpeciesCsvExporter
import ch.etasystems.amsel.core.classifier.ClassifierResult
import ch.etasystems.amsel.data.resolvedExportDir
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity

/**
 * Haupt-Composable der Anwendung.
 * Layout: Toolbar → FilterPanel → StatusBar → Row(AnnotationPanel | Column(Overview → Timeline → Zoom → Results))
 *
 * PERFORMANCE-DESIGN:
 * - OverviewStrip + TimelineBar → viewModel.updateViewRange() (billig, nur Koordinaten)
 * - Zoom-Buttons → viewModel.zoomToRange() (sofortige Berechnung)
 * - Spektrogramm wird 400ms nach letzter Drag-Bewegung automatisch nachgeladen
 */
@Composable
fun CompareScreen(
    viewModel: CompareViewModel = remember { CompareViewModel() },
    awtWindow: java.awt.Window? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    val listenFilter by viewModel.listenFilter.collectAsState()
    // Bewusst ohne `by`: .value wird nur in Lambdas gelesen (Zeichnen / Zeit-Label),
    // damit Positions-Updates (~30/s) nicht den ganzen Screen rekomponieren.
    val playbackPosition = viewModel.playbackPositionSec.collectAsState()
    var showReferenceEditor by remember { mutableStateOf(false) }
    var showUnifiedSettings by remember { mutableStateOf(false) }
    var showCompareDialog by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    // Startordner fuer "Datei..." im Dialog: bei "Oeffnen" der Projektordner, sonst der Import-Ordner
    var importAusProjektOrdner by remember { mutableStateOf(false) }
    // Pfad, den der Dateidialog geliefert hat und den AMSEL nicht laden kann (fuer die Meldung)
    var importEingabe by remember { mutableStateOf("") }
    // Modellvergleich: Tabelle statt Annotationsliste, Sonogramm und Karte nach Modell
    var modellVergleich by remember { mutableStateOf(false) }
    // Artnamen in der Sprache aus den Einstellungen; beim Einschalten des Vergleichs neu gelesen
    val vergleichSprache = remember(modellVergleich) {
        when (ch.etasystems.amsel.data.SettingsStore.load().speciesLanguage) {
            "EN" -> "en"
            "SCIENTIFIC" -> "scientific"
            else -> "de"
        }
    }
    val vergleich = remember(uiState.annotations, modellVergleich, vergleichSprache) {
        if (modellVergleich) ch.etasystems.amsel.core.classifier.ModellVergleich.vergleiche(uiState.annotations, vergleichSprache) else null
    }
    // Im Vergleich: Markierungen im Sonogramm nach Quelle gefaerbt und mit Kurzname beschriftet
    val sonogrammAnnotationen = remember(uiState.annotations, vergleich) {
        if (vergleich == null) uiState.annotations
        else uiState.annotations.map { a ->
            if (!a.isBirdNetDetection) a
            else {
                val q = ch.etasystems.amsel.core.classifier.ModellVergleich.quelle(a)
                val i = vergleich.quellen.indexOf(q).coerceAtLeast(0)
                a.copy(
                    colorIndex = (i * 3 + 1) % ch.etasystems.amsel.core.annotation.ANNOTATION_COLORS.size,
                    label = "${ch.etasystems.amsel.ui.annotation.quellenKurz(q)}: " +
                        ch.etasystems.amsel.core.classifier.ModellVergleich.artName(a, vergleichSprache) +
                        (Regex("\\s*\\(\\d+%\\)\\s*$").find(a.label)?.value ?: "")
                )
            }
        }
    }
    // Nachfrage vor dem Scan: vorhandene Erkennungen und Modellwahl
    var scanNachfrage by remember { mutableStateOf(false) }
    if (scanNachfrage) {
        if (uiState.audioFile == null) {
            LaunchedEffect(Unit) { scanNachfrage = false }
        } else {
            val modelle = remember {
                val registry = ch.etasystems.amsel.data.ModelRegistry()
                registry.load().models.filter { registry.isModelAvailable(it.filename) }
            }
            if (modelle.isEmpty()) {
                // Kein Modell: wie bisher (lokale Event-Erkennung oder Meldung)
                LaunchedEffect(Unit) {
                    scanNachfrage = false
                    viewModel.analyseStarten()
                }
            } else {
                ScanNachfrageDialog(
                    dateiName = uiState.audioFile?.name.orEmpty(),
                    // Neu zaehlen, wenn Erkennungen oder aktive Datei wechseln (z.B. Projekt laedt noch)
                    vorhanden = remember(uiState.annotations, uiState.activeAudioFileId) { viewModel.vorhandeneScans() },
                    modelle = modelle,
                    aktivesModell = ch.etasystems.amsel.data.SettingsStore.load().activeModelFilename,
                    onScannen = { datei, aeltere ->
                        scanNachfrage = false
                        viewModel.scanMitModell(datei, aeltere)
                    },
                    onAbbrechen = { scanNachfrage = false }
                )
            }
        }
    }
    // Nachfrage vor dem Scan aller geladenen Dateien: dieselbe wie beim Scan einer Datei, ueber alle gezaehlt
    var alleScanNachfrage by remember { mutableStateOf(false) }
    if (alleScanNachfrage) {
        val modelle = remember {
            val registry = ch.etasystems.amsel.data.ModelRegistry()
            registry.load().models.filter { registry.isModelAvailable(it.filename) }
        }
        val anzahl = viewModel.geladeneDateien()
        if (modelle.isEmpty() || anzahl < 2) {
            LaunchedEffect(Unit) {
                alleScanNachfrage = false
                if (modelle.isEmpty()) viewModel.analyseStarten()   // meldet, dass kein Modell da ist
            }
        } else {
            ScanNachfrageDialog(
                dateiName = "alle $anzahl geladenen Dateien (nacheinander, im Hintergrund)",
                vorhanden = remember(uiState.annotations, uiState.activeAudioFileId) { viewModel.vorhandeneScansAlle() },
                modelle = modelle,
                aktivesModell = ch.etasystems.amsel.data.SettingsStore.load().activeModelFilename,
                onScannen = { datei, aeltere ->
                    alleScanNachfrage = false
                    viewModel.alleDateienScannen(datei, aeltere)
                },
                onAbbrechen = { alleScanNachfrage = false },
                leerText = "Die Dateien haben noch keine Erkennungen.",
                vorhandenText = "Vorhandene Erkennungen (alle Dateien zusammen):"
            )
        }
    }
    // Artenuebersicht ueber viele Projekte in eigenem Fenster (auch aus dem Stapel geoeffnet)
    var artenOffen by remember { mutableStateOf(false) }
    // Aus dem Stapel: diesen Ordner einlesen (die Zeit macht jede Anfrage neu, auch fuer denselben Ordner)
    var artenAnfrage by remember { mutableStateOf<Pair<File, Long>?>(null) }
    // Stapelverarbeitung in eigenem Fenster
    var stapelOffen by remember { mutableStateOf(false) }
    // Aus dem Vorschlag beim Laden: der Stapel beginnt mit diesen Aufnahmen
    var stapelStart by remember { mutableStateOf<ch.etasystems.amsel.core.importer.StapelVorschlag.Befund?>(null) }
    if (stapelOffen) {
        // Kein key(): ein neuer Vorschlag darf ein offenes Stapelfenster (und einen laufenden Stapel) nicht neu bauen
        ch.etasystems.amsel.ui.stapel.StapelFenster(
            viewModel = viewModel,
            start = stapelStart,
            onSchliessen = { stapelOffen = false; stapelStart = null },
            onArtenuebersicht = { o -> artenAnfrage = o?.let { it to System.nanoTime() }; artenOffen = true }
        )
    }
    if (artenOffen) {
        ch.etasystems.amsel.ui.uebersicht.ArtenFenster(
            viewModel = viewModel, startAnfrage = artenAnfrage,
            onSchliessen = { artenOffen = false; artenAnfrage = null }
        )
    }
    // Signal-Fenster (Reiter "Signal")
    var signalOffen by remember { mutableStateOf(false) }
    // Listeneditor (Artenlisten, Abgleich gegen Aufnahme) in eigenem Fenster
    var listenOffen by remember { mutableStateOf(false) }
    // Hilfe (Bedienungsanleitung, Tasten, Neuerungen) in eigenem Fenster, "Ueber AMSEL" als Dialog
    var hilfeSeite by remember { mutableStateOf<ch.etasystems.amsel.ui.hilfe.HilfeSeite?>(null) }
    var ueberOffen by remember { mutableStateOf(false) }
    hilfeSeite?.let { s ->
        // key: andere Seite aus dem Menue = Fenster neu mit dieser Seite
        key(s) { ch.etasystems.amsel.ui.hilfe.HilfeFenster(start = s, onSchliessen = { hilfeSeite = null }) }
    }
    if (ueberOffen) ch.etasystems.amsel.ui.hilfe.UeberDialog(onSchliessen = { ueberOffen = false })
    if (listenOffen) {
        ch.etasystems.amsel.ui.artenliste.ListenEditorFenster(viewModel = viewModel, onSchliessen = { listenOffen = false })
    }
    // Karte in eigenem Fenster
    var karteOffen by remember { mutableStateOf(false) }
    if (karteOffen) {
        val kartenQuelle by viewModel.kartenQuelle.collectAsState()
        val kartenFilter by viewModel.listenFilter.collectAsState()
        ch.etasystems.amsel.ui.karte.KartenFenster(
            quelle = kartenQuelle,
            onZeigeAnnotation = viewModel::zeigeAnnotation,
            onAbspielen = viewModel::togglePlayPause,
            nachModell = modellVergleich,
            ladeDateiOrte = viewModel::kartenDateiOrte,
            onSchliessen = { karteOffen = false },
            listenFilter = kartenFilter,
            onListenFilter = viewModel::setzeListenFilter
        )
    }
    // Windows-Dateidialog laeuft im Hintergrund; solange er offen ist, oeffnet ein weiterer Klick keinen zweiten
    val dialogScope = rememberCoroutineScope()
    var dateidialogOffen by remember { mutableStateOf(false) }
    fun mitDateidialog(block: suspend () -> Unit) {
        if (dateidialogOffen) return
        dateidialogOffen = true
        dialogScope.launch {
            try { block() } finally { dateidialogOffen = false }
        }
    }
    // Signal (Oszilloskop und Spektrum) in eigenem Fenster
    if (signalOffen) {
        val roh = viewModel.playbackPositionSec.collectAsState()
        // Linie nur, wenn die Aufnahme selbst spielt (nicht ein Memo oder eine Referenz)
        val aufnahmeSpielt = (uiState.isPlaying || uiState.isPaused) &&
            uiState.playbackMode == PlaybackMode.MAIN && !uiState.playingReferenceId.startsWith(MEMO_PRAEFIX)
        val wiedergabe = remember(aufnahmeSpielt) { derivedStateOf { if (aufnahmeSpielt) roh.value else -1e9f } }
        ch.etasystems.amsel.ui.signal.SignalFenster(
            bereich = viewModel.signalBereich(uiState),
            laden = viewModel::signalSamples,
            wiedergabeSec = wiedergabe,
            onExport = { art, inhalt ->
                val audio = uiState.audioFile
                val start = lastExportDir ?: ch.etasystems.amsel.data.SettingsStore.load().resolvedExportDir() ?: audio?.absoluteFile?.parentFile
                mitDateidialog {
                    val ziel = Dateidialog.speichern(
                        titel = if (art == "pulse") "Pulse exportieren" else "Spektrum exportieren",
                        vorschlag = File(start, (audio?.nameWithoutExtension ?: "signal") + "_$art.csv"),
                        filter = listOf(Dateidialog.Filter("CSV (*.csv)", listOf("csv")))
                    )
                    if (ziel != null) {
                        var datei = ziel.datei
                        if (!datei.name.endsWith(".csv", ignoreCase = true)) datei = File(datei.absolutePath + ".csv")
                        lastExportDir = datei.parentFile
                        // Datei offen in Excel, Ordner schreibgeschuetzt: Meldung statt Absturz
                        try {
                            val text = inhalt()
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { datei.writeText(text, Charsets.UTF_8) }
                            viewModel.meldeStatus("Exportiert: ${datei.name}")
                        } catch (e: Exception) {
                            viewModel.meldeStatus("Export fehlgeschlagen: ${e.message}")
                        }
                    }
                }
            },
            onAbspielen = viewModel::togglePlayPause,
            onSchliessen = { signalOffen = false }
        )
    }

    fun waehleDateien(
        titel: String,
        startOrdner: File? = null,
        filter: List<Dateidialog.Filter> = emptyList(),
        mehrere: Boolean = false,
        ordnerErlaubt: Boolean = false,
        weiter: (List<File>) -> Unit
    ) {
        if (dateidialogOffen) return
        dateidialogOffen = true
        dialogScope.launch {
            try {
                val auswahl = Dateidialog.oeffnen(titel, startOrdner, filter, mehrere, ordnerErlaubt)
                if (auswahl.isNotEmpty()) weiter(auswahl)
            } finally {
                dateidialogOffen = false
            }
        }
    }

    var pendingMetadataFileId by remember { mutableStateOf<String?>(null) }
    var pendingMetadataFileName by remember { mutableStateOf("") }
    var showZeitstempelDialog by remember { mutableStateOf(false) }
    val candidatePanelState = remember { UndockPanelState("Kandidaten", initialWidth = 400, initialHeight = 600) }
    val audiofilesPanelState = remember { UndockPanelState("Audiofiles", initialWidth = 350, initialHeight = 400) }

    /** 0 = kein Panel fokussiert, 1 = Annotations, 2 = Kandidaten, 3 = Files/Slices */
    var activePanelIndex by remember { mutableIntStateOf(0) }

    /** Space-gehalten State fuer Space+Klick im Sonogramm (AP-52) */
    var isSpaceHeld by remember { mutableStateOf(false) }
    var spaceClickUsed by remember { mutableStateOf(false) }

    // Volume-Gains werden jetzt in der FilterPipeline angewendet (Schritt 0),
    // nicht mehr separat in der Colormap.

    // Draggable Splitter States — persistent aus Settings laden
    val savedSettings = remember { ch.etasystems.amsel.data.SettingsStore.load() }
    var sidebarWidth by remember { mutableStateOf(savedSettings.sidebarWidth) }
    var galleryHeight by remember { mutableStateOf(savedSettings.galleryHeight) }
    val speciesLocale = when (savedSettings.speciesLanguage) {
        "EN" -> "en"
        "SCIENTIFIC" -> "scientific"
        else -> "de"
    }

    // Sidebar + Gallery Groesse persistent speichern (debounced)
    LaunchedEffect(sidebarWidth, galleryHeight) {
        kotlinx.coroutines.delay(1000)
        val current = ch.etasystems.amsel.data.SettingsStore.load()
        if (current.sidebarWidth != sidebarWidth || current.galleryHeight != galleryHeight) {
            ch.etasystems.amsel.data.SettingsStore.save(current.copy(
                sidebarWidth = sidebarWidth,
                galleryHeight = galleryHeight
            ))
        }
    }

    DisposableEffect(viewModel) {
        onDispose { viewModel.dispose() }
    }

    // PIROL-Session mit Rescan-Varianten: erst die Tabelle waehlen lassen
    var tabellenWahl by remember { mutableStateOf<ch.etasystems.amsel.core.importer.ImportPlan?>(null) }

    // Viele oder lange Aufnahmen auf einmal: Stapelverarbeitung vorschlagen (sonst wird das Hauptfenster zaeh)
    var stapelVorschlag by remember { mutableStateOf<Pair<ch.etasystems.amsel.core.importer.StapelVorschlag.Befund, () -> Unit>?>(null) }
    fun mitStapelPruefung(aufnahmen: List<File>, laden: () -> Unit) {
        if (aufnahmen.size < 2) { laden(); return }
        dialogScope.launch {
            // Dateikoepfe lesen: im Hintergrund
            val befund = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ch.etasystems.amsel.core.importer.StapelVorschlag.pruefe(aufnahmen)
            }
            if (befund == null) laden() else stapelVorschlag = befund to laden
        }
    }
    stapelVorschlag?.let { (befund, laden) ->
        ch.etasystems.amsel.ui.stapel.StapelVorschlagDialog(
            befund = befund,
            onStapel = {
                stapelVorschlag = null
                stapelStart = befund
                stapelOffen = true
            },
            onTrotzdem = { stapelVorschlag = null; laden() },
            onAbbrechen = { stapelVorschlag = null }
        )
    }

    fun importiereMitWahl(plan: ch.etasystems.amsel.core.importer.ImportPlan) {
        // Ist die Wahl fuer einen anderen Import noch offen, nicht ueberschreiben
        if (tabellenWahl != null) { viewModel.meldeStatus("Zuerst die Tabelle der offenen PIROL-Session wählen"); return }
        mitStapelPruefung(ch.etasystems.amsel.core.importer.StapelVorschlag.aufnahmenIn(plan)) {
            if (plan.varianten.size > 1) tabellenWahl = plan else viewModel.importiere(plan)
        }
    }
    tabellenWahl?.let { plan ->
        TabellenWahlDialog(
            plan = plan,
            onImport = { gewaehlt -> tabellenWahl = null; viewModel.importiere(gewaehlt) },
            onAbbrechen = { tabellenWahl = null }
        )
    }

    // Drag & Drop via AWT DropTarget (ausgelagert nach DragDropHandler.kt)
    DragDropHandler(
        awtWindow = awtWindow,
        onImportAudioFiles = { files ->
            if (files.size == 1) viewModel.importAudio(files.first())
            else mitStapelPruefung(files) { viewModel.importMultipleAudioFiles(files) }
        },
        onImportCompare = viewModel::importCompareFile,
        onImportImage = viewModel::importSonogramImage,
        // Ordner, PIROL-Session (Ordner oder ZIP), Tabelle, Projekt, GPX
        onImportAndere = { datei ->
            ch.etasystems.amsel.core.importer.ImportRegister.plane(datei)?.let { importiereMitWahl(it) }
        }
    )

    // Metadaten-Dialog nach Audio-Import oeffnen
    // Beobachte activeAudioFileId: wenn sich die ID aendert und ein Dateiname pending ist, Dialog zeigen
    LaunchedEffect(uiState.activeAudioFileId) {
        if (pendingMetadataFileName.isNotEmpty() && uiState.activeAudioFileId != null) {
            pendingMetadataFileId = uiState.activeAudioFileId
        }
    }

    if (pendingMetadataFileId != null) {
        AudioMetadataDialog(
            fileName = pendingMetadataFileName,
            audioDurationSec = uiState.loadedAudioFiles[pendingMetadataFileId]?.durationSec ?: 0f,
            onDismiss = {
                pendingMetadataFileId = null
                pendingMetadataFileName = ""
            },
            onConfirm = { meta ->
                viewModel.setAudioMetadata(pendingMetadataFileId!!, meta)
                pendingMetadataFileId = null
                pendingMetadataFileName = ""
            }
        )
    }

    // Zeitstempel-Kette Dialog
    if (showZeitstempelDialog) {
        // Bestehende Metadaten aus Projektdatei laden
        val audioRefMap = remember {
            try {
                viewModel.loadAudioReferencesMap()
            } catch (_: Exception) { emptyMap() }
        }
        // Eintraege zusammenstellen: alle geladenen Files, sortiert nach Dateiname
        val eintraege = uiState.loadedAudioFiles.entries
            .sortedBy { it.value.audioFile.name }
            .map { (id, fileState) ->
                ch.etasystems.amsel.ui.settings.ZeitstempelEintrag(
                    fileId = id,
                    fileName = fileState.audioFile.name,
                    durationSec = fileState.durationSec,
                    bestehendesMeta = audioRefMap[id]?.recordingMeta
                )
            }
        if (eintraege.isNotEmpty()) {
            ch.etasystems.amsel.ui.settings.ZeitstempelDialog(
                eintraege = eintraege,
                onDismiss = { showZeitstempelDialog = false },
                onConfirm = { metadatenMap ->
                    viewModel.setMultiFileTimestamps(metadatenMap)
                    showZeitstempelDialog = false
                }
            )
        }
    }

    // Referenz-Editor (Fullscreen-Overlay)
    if (showReferenceEditor) {
        ReferenceEditorScreen(
            onClose = { showReferenceEditor = false }
        )
        return
    }

    fun fuehreImportAus(plan: ch.etasystems.amsel.core.importer.ImportPlan) {
        // Einzelne Audiodatei: danach wie bisher nach Datum und Uhrzeit fragen
        val einzeln = plan.schritte.singleOrNull() as? ch.etasystems.amsel.core.importer.ImportSchritt.AudioLaden
        if (einzeln != null) pendingMetadataFileName = einzeln.datei.name
        importiereMitWahl(plan)
    }

    /** Gewaehlte Dateien laden; kann AMSEL eine nicht laden, erscheint der Dialog mit der Meldung. */
    fun uebernehmePlaene(
        plaene: List<Pair<File, ch.etasystems.amsel.core.importer.ImportPlan?>>,
        projektOrdner: Boolean
    ) {
        val unbekannt = plaene.firstOrNull { it.second == null }
        if (unbekannt != null) {
            importAusProjektOrdner = projektOrdner
            importEingabe = unbekannt.first.path
            showImportDialog = true
            return
        }
        val alle = plaene.mapNotNull { it.second }
        fuehreImportAus(
            if (alle.size == 1) alle[0]
            else ch.etasystems.amsel.core.importer.ImportPlan(
                modul = "Mehrere Dateien",
                beschreibung = "${alle.size} Dateien",
                schritte = alle.flatMap { it.schritte },
                hinweise = alle.flatMap { it.hinweise },
                // Eine PIROL-Session mit Varianten darunter: ihre Wahl bleibt (mitTabelle ersetzt nur deren Tabelle)
                varianten = alle.filter { it.varianten.size > 1 }.singleOrNull()?.varianten.orEmpty()
            )
        )
    }

    /**
     * Oeffnen und Importieren: der Dateidialog von Windows (mit Adresszeile), mehrere Dateien
     * waehlbar, auch ein Ordner. Was gewaehlt wurde, erkennt das Import-Register.
     */
    fun oeffneDateidialog(projektOrdner: Boolean) = waehleDateien(
        titel = "Öffnen / Importieren",
        startOrdner = (if (projektOrdner) savedSettings.projectDir else savedSettings.audioImportDir)
            .takeIf { it.isNotBlank() }?.let { File(it) },
        mehrere = true,
        ordnerErlaubt = true
    ) { auswahl ->
        dialogScope.launch {
            val dateien = auswahl.sortedBy { it.name.lowercase() }
            // Erkennen liest Kopfdaten (ein ZIP wird geoeffnet): im Hintergrund
            val plaene = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dateien.map { it to ch.etasystems.amsel.core.importer.ImportRegister.plane(it) }
            }
            uebernehmePlaene(plaene, projektOrdner)
        }
    }

    // Dialog: Importieren (Datei, Ordner, PIROL-Session, Tabelle, Projekt) mit Pfadeingabe
    if (showImportDialog) {
        ImportPfadDialog(
            startOrdner = (if (importAusProjektOrdner) savedSettings.projectDir else savedSettings.audioImportDir)
                .takeIf { it.isNotBlank() }?.let { File(it) },
            onImport = { plan ->
                showImportDialog = false
                fuehreImportAus(plan)
            },
            onDismiss = { showImportDialog = false },
            startEingabe = importEingabe
        )
    }

    // Einheitlicher Settings-Dialog (ersetzt ApiKey, Download, Comparison, Export)
    // Dialog: Vergleichsdatei / Referenz-Sonogramm importieren
    if (showCompareDialog) {
        CompareImportDialog(
            availableSpecies = viewModel.getReferenceSpeciesList(),
            onImportFile = { file ->
                showCompareDialog = false
                viewModel.importCompareFile(file)
            },
            onSearchSpecies = { species ->
                showCompareDialog = false
                viewModel.searchSimilar(species)
            },
            onDismiss = { showCompareDialog = false }
        )
    }

    if (showUnifiedSettings) {
        UnifiedSettingsDialog(
            referenceSpeciesCount = uiState.referenceSpeciesCount,
            referenceRecordingCount = uiState.referenceRecordingCount,
            downloadProgress = uiState.downloadProgress,
            onStartDownload = { species, max -> viewModel.startDownload(species, max) },
            onCancelDownload = viewModel::cancelDownload,
            onApiKeySaved = { key -> viewModel.saveApiKey(key) },
            onSettingsChanged = { viewModel.reloadSettings() },
            onRescanReferences = { viewModel.rescanReferences() },
            onStartAudioBatchDownload = { onProgress, onComplete, onCancel ->
                viewModel.startAudioBatchDownload(onProgress, onComplete, onCancel)
            },
            onCancelAudioBatchDownload = { viewModel.cancelAudioBatchDownload() },
            onGetAudioStats = { regionSetId -> viewModel.getAudioStats(regionSetId) },
            onDismiss = { showUnifiedSettings = false }
        )
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            settings = savedSettings,
            onDismiss = { showNewProjectDialog = false },
            onProjectCreated = { dir, name, meta ->
                showNewProjectDialog = false
                viewModel.createNewProject(dir, name, meta)
            }
        )
    }

    val isBusy = uiState.isProcessing || uiState.isComputingZoom
    val scanFortschritt by viewModel.scanFortschritt.collectAsState()

    // Gehaltene Modifier-Taste fuer Navigation (S = 5s Sprung)
    // Kein mutableStateOf — Recomposition waere zu langsam zwischen S-KeyDown und Arrow-KeyDown
    val heldSRef = remember { booleanArrayOf(false) }
    val heldRRef = remember { booleanArrayOf(false) }

    // U1: Globale Tastaturkuerzel — Focus auf Root-Container
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)  // Frame abwarten
        focusRequester.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                // Textfeld mit Fokus: Tasten gehoeren dem Feld (nur Strg-Kuerzel bleiben aktiv)
                val tippt = ch.etasystems.amsel.ui.layout.TextEingabeFokus.tipptGerade
                if (tippt) {
                    heldSRef[0] = false; heldRRef[0] = false; isSpaceHeld = false
                    return@onPreviewKeyEvent false
                }

                // CapsLock-Erkennung: Toggle bei CapsLock-Taste (KeyUp = kein Repeat-Problem)
                if (event.key == Key.CapsLock) {
                    if (event.type == KeyEventType.KeyUp) {
                        val neuerModus = if (uiState.playbackMode == PlaybackMode.REFERENCE) PlaybackMode.MAIN else PlaybackMode.REFERENCE
                        viewModel.switchPlaybackMode(neuerModus)
                    }
                    return@onPreviewKeyEvent true
                }

                val isEditing = uiState.editingLabelId != null

                // Space gehalten tracken fuer Space+Klick (AP-52)
                if (event.key == Key.Spacebar) {
                    isSpaceHeld = event.type == KeyEventType.KeyDown
                }

                // S als Navigation-Modifier tracken (S + Pfeil = 5s Seek)
                if (event.key == Key.S && !event.isCtrlPressed && !isEditing) {
                    heldSRef[0] = event.type == KeyEventType.KeyDown
                }

                // R als Modifier fuer Solo-Modus tracken (R + Tab = vorheriger Chunk)
                if (event.key == Key.R && !isEditing && uiState.isSoloMode) {
                    heldRRef[0] = event.type == KeyEventType.KeyDown
                }

                // Solo-Modus: Tab = naechster Chunk, R gehalten + Tab = vorheriger Chunk
                if (uiState.isSoloMode && event.type == KeyEventType.KeyDown && !isEditing) {
                    when (event.key) {
                        Key.Tab -> {
                            if (heldRRef[0]) {
                                viewModel.soloPreviousAnnotation()
                            } else {
                                viewModel.soloNextAnnotation()
                            }
                            return@onPreviewKeyEvent true
                        }
                        else -> {}
                    }
                }

                // S + Pfeiltasten = 5s Seek im Playback (auf Preview-Ebene abfangen)
                if (heldSRef[0] && event.type == KeyEventType.KeyDown && !event.isCtrlPressed) {
                    when (event.key) {
                        Key.DirectionRight -> {
                            viewModel.seekPlayback(5f)
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionLeft -> {
                            viewModel.seekPlayback(-5f)
                            return@onPreviewKeyEvent true
                        }
                        else -> {}
                    }
                }

                // CapsLock ON: Pfeiltasten links/rechts = Referenz-Navigation (ohne abspielen)
                if (uiState.playbackMode == PlaybackMode.REFERENCE && event.type == KeyEventType.KeyDown && !event.isCtrlPressed && !isEditing) {
                    when (event.key) {
                        Key.DirectionRight -> {
                            viewModel.selectNextReference()
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionLeft -> {
                            viewModel.selectPreviousReference()
                            return@onPreviewKeyEvent true
                        }
                        else -> {}
                    }
                }

                // Panel-Fokus mit Zifferntasten (1/2/3)
                if (event.type == KeyEventType.KeyDown && !isEditing && !event.isCtrlPressed) {
                    when (event.key) {
                        Key.One -> { activePanelIndex = if (activePanelIndex == 1) 0 else 1; return@onPreviewKeyEvent true }
                        Key.Two -> { activePanelIndex = if (activePanelIndex == 2) 0 else 2; return@onPreviewKeyEvent true }
                        Key.Three -> { activePanelIndex = if (activePanelIndex == 3) 0 else 3; return@onPreviewKeyEvent true }
                        else -> {}
                    }
                }

                // Panel-Navigation mit Pfeiltasten hoch/runter (onPreviewKeyEvent damit LazyColumn/TextField sie nicht konsumiert)
                if (event.type == KeyEventType.KeyDown && !isEditing && !event.isCtrlPressed && activePanelIndex > 0) {
                    when (event.key) {
                        Key.DirectionUp -> {
                            when (activePanelIndex) {
                                1 -> viewModel.previousAnnotation()
                                2 -> viewModel.previousCandidate()
                                3 -> viewModel.navigateFilesPanelUp()
                            }
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionDown -> {
                            when (activePanelIndex) {
                                1 -> viewModel.nextAnnotation()
                                2 -> viewModel.nextCandidate()
                                3 -> viewModel.navigateFilesPanelDown()
                            }
                            return@onPreviewKeyEvent true
                        }
                        else -> {}
                    }
                }

                // Escape setzt Panel-Fokus zurueck
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && activePanelIndex > 0) {
                    activePanelIndex = 0
                    return@onPreviewKeyEvent true
                }

                // Space = Play/Pause (AP-29), aber nur wenn kein Textfeld editiert wird
                when {
                    event.key == Key.Spacebar && event.type == KeyEventType.KeyUp -> {
                        isSpaceHeld = false
                        if (spaceClickUsed) {
                            // Space+Klick wurde benutzt — kein Play/Pause (AP-52)
                            spaceClickUsed = false
                            true
                        } else if (!isEditing) {
                            if (uiState.playbackMode == PlaybackMode.REFERENCE) {
                                // CapsLock ON: Play/Pause aktuelle Referenz
                                if (uiState.isPlaying) {
                                    viewModel.stopPlayback()
                                } else {
                                    val results = uiState.activeAnnotation?.matchResults ?: emptyList()
                                    val idx = uiState.activeReferenceIndex
                                    if (idx >= 0 && idx < results.size) {
                                        viewModel.playReferenceAudio(results[idx])
                                    } else if (results.isNotEmpty()) {
                                        viewModel.playReferenceAudio(results[0])
                                    }
                                }
                            } else {
                                viewModel.togglePlayPause()
                            }
                            true
                        } else false
                    }
                    event.key == Key.Spacebar -> !isEditing
                    else -> false
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                // Im Textfeld bleibt nur Strg+S (Speichern) global; Strg+Z/Strg+A gehoeren dem Feld
                if (ch.etasystems.amsel.ui.layout.TextEingabeFokus.tipptGerade && !(event.isCtrlPressed && event.key == Key.S)) return@onKeyEvent false
                handleGlobalShortcut(event, viewModel, uiState, onScan = { scanNachfrage = true },
                    onHilfe = { hilfeSeite = ch.etasystems.amsel.ui.hilfe.HilfeSeite.ANLEITUNG })
            }
    ) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Tab-State (fuer Toolbar + Panel)
        var selectedTab by remember { mutableIntStateOf(-1) }

        // Toolbar
        SonogramToolbar(
            hasAudio = uiState.overviewSpectrogramData != null,
            selectionMode = uiState.selectionMode,
            hasSelection = uiState.selection != null,
            hasActiveAnnotation = uiState.activeAnnotation != null,
            annotationCount = uiState.annotations.size,
            isPlaying = uiState.isPlaying,
            isPaused = uiState.isPaused,
            playbackPositionText = {
                if (uiState.isPlaying || uiState.isPaused) formatPlaybackPosition(playbackPosition.value) else ""
            },
            filterPanelVisible = uiState.showFilterPanel,
            onImport = { oeffneDateidialog(projektOrdner = false) },
            onClose = { viewModel.closeFile() },
            onToggleSelection = viewModel::toggleSelectionMode,
            onCreateAnnotation = viewModel::createAnnotationFromSelection,
            onToggleFilter = { selectedTab = if (selectedTab == 0) -1 else 0 },
            onSearch = { viewModel.searchSimilar() },
            onSync = { viewModel.toggleSyncMode() },
            isSyncMode = uiState.isSyncMode,
            hasSelectedReference = uiState.selectedMatchResult != null,
            editMode = uiState.editMode,
            onToggleEditMode = { viewModel.toggleEditMode() },
            isSoloMode = uiState.isSoloMode,
            onToggleSoloMode = { viewModel.toggleSoloMode() },
            onExport = {
                val ann = uiState.activeAnnotation
                val bwSuffix = if (uiState.exportBlackAndWhite) "_sw" else ""
                val suggestedName = if (ann != null && ann.label.isNotBlank()) {
                    ann.label.replace(Regex("[^a-zA-Z0-9_\\-äöüÄÖÜ ]"), "_") + bwSuffix + ".png"
                } else "sonogramm_export${bwSuffix}.png"
                val isBat = uiState.detectedMode == "bat"
                mitDateidialog {
                    val result = showExportDialog(suggestedName, isBatMode = isBat)
                    if (result != null) {
                        val (file, type) = result
                        when (type) {
                            "wav" -> viewModel.exportAudio(file, format = "wav")
                            "mp3" -> viewModel.exportAudio(file, format = "mp3")
                            "flac" -> viewModel.exportAudio(file, format = "flac")
                            "m4a" -> viewModel.exportAudio(file, format = "m4a")
                            "wav10x" -> viewModel.exportAudio(file, format = "wav", timeStretch = 10)
                            else -> viewModel.exportAnnotation(file)
                        }
                    }
                }
            },
            exportBlackAndWhite = uiState.exportBlackAndWhite,
            onToggleExportBW = viewModel::toggleExportBlackAndWhite,
            onZoomIn = viewModel::zoomIn,
            onZoomOut = viewModel::zoomOut,
            onZoomReset = viewModel::zoomReset,
            onFreqZoomIn = viewModel::freqZoomIn,
            onFreqZoomOut = viewModel::freqZoomOut,
            freqZoom = uiState.displayFreqZoom,
            onToggleFullView = viewModel::toggleFullView,
            isFullView = uiState.fullView,
            onPlayPause = viewModel::togglePlayPause,
            onStop = viewModel::stopPlayback,
            isLooping = uiState.isLooping,
            isReferenceLooping = uiState.isReferenceLooping,
            playbackMode = uiState.playbackMode,
            onToggleLoop = { viewModel.toggleLoop() },
            // BirdNET-Scan wenn verfuegbar, sonst lokale Event-Erkennung (Entscheid im Manager,
            // die Pruefung blockiert sonst das Fenster)
            onDetectEvents = { scanNachfrage = true },
            onAlleScannen = { alleScanNachfrage = true },
            geladeneDateien = uiState.loadedAudioFiles.size,
            onNormalize = { viewModel.toggleNormalization() },
            onImportCompare = { showCompareDialog = true },
            hasCompareFile = uiState.compareFile != null,
            hasApiKey = uiState.hasApiKey,
            cachedCount = uiState.referenceRecordingCount,
            onApiKeySettings = { showUnifiedSettings = true },
            onDownloadSettings = { showUnifiedSettings = true },
            onReferenceEditor = { showReferenceEditor = true },
            onExportSettings = { showUnifiedSettings = true },
            onComparisonSettings = { showUnifiedSettings = true },
            onSettings = { showUnifiedSettings = true },
            // Tabs in der Toolbar
            selectedTab = selectedTab,
            onTabSelected = { tab ->
                if (tab == 3) {
                    // Signal ist ein eigenes Fenster, kein Panel
                    signalOffen = !signalOffen
                } else if (tab == 2 || tab == -1 && selectedTab == 2) {
                    // Tab 2 (Lautstaerke) togglet nur den Modus, kein Panel
                    viewModel.toggleVolumeEnvelope()
                } else {
                    selectedTab = tab
                }
            },
            filterActive = uiState.filterConfig.isActive,
            ansichtActive = uiState.displayDbRange != 10f || uiState.displayGamma != 1.0f || uiState.useLogFreqAxis,
            volumeActive = uiState.volumeEnvelopeActive,
            onBypassBearbeitung = { viewModel.toggleFilterBypass() },
            onBypassAnsicht = { viewModel.resetDisplaySettings() },
            onBypassVolume = { viewModel.toggleVolumeEnvelope() },
            // Projekt
            onNewProject = { showNewProjectDialog = true },
            // Oeffnen und Importieren sind derselbe Dialog: AMSEL erkennt selbst, was gewaehlt wurde
            onOpenProject = { oeffneDateidialog(projektOrdner = true) },
            onLoadProject = { oeffneDateidialog(projektOrdner = true) },
            onSaveProject = {
                if (uiState.projectFile != null) {
                    // Vorhandenes Projekt direkt speichern
                    viewModel.saveProjectManual()
                } else {
                    // Neues Projekt: Speicherort waehlen
                    val audioName = uiState.audioFile?.nameWithoutExtension ?: "projekt"
                    val vorschlag = java.io.File(uiState.audioFile?.parentFile ?: java.io.File("."), "$audioName.amsel.json")
                    mitDateidialog {
                        val ziel = Dateidialog.speichern(
                            titel = "AMSEL-Projekt speichern",
                            vorschlag = vorschlag,
                            filter = listOf(Dateidialog.Filter("AMSEL Projekt (*.amsel.json)", listOf("amsel.json")))
                        )
                        if (ziel != null) {
                            var file = ziel.datei
                            if (!file.name.endsWith(".amsel.json")) {
                                file = java.io.File(file.parentFile, file.nameWithoutExtension + ".amsel.json")
                            }
                            viewModel.saveProjectManual(file)
                        }
                    }
                }
            },
            hasProject = uiState.projectFile != null,
            projectDirty = uiState.projectDirty,
            onExportReport = viewModel::exportReport,
            onKarte = { karteOffen = !karteOffen },
            karteOffen = karteOffen,
            onModellVergleich = { modellVergleich = !modellVergleich },
            modellVergleichAktiv = modellVergleich,
            onStapel = { stapelOffen = true },
            stapelOffen = stapelOffen,
            onArten = { artenOffen = true },
            artenOffen = artenOffen,
            onListen = { listenOffen = true },
            listenOffen = listenOffen,
            onHilfe = { hilfeSeite = it },
            onUeber = { ueberOffen = true },
            signalOffen = signalOffen,
            // AP-89: Raven-Import
            onImportRaven = {
                waehleDateien(
                    titel = "Raven Selection Table importieren",
                    filter = listOf(Dateidialog.Filter("Raven Selection Table (*.txt)", listOf("txt")))
                ) { viewModel.importRavenSelections(it.first()) }
            },
            // AP-88: GPX-Import
            onImportGpx = {
                waehleDateien(
                    titel = "GPX-Tracklog importieren",
                    filter = listOf(Dateidialog.Filter("GPX-Tracklog (*.gpx)", listOf("gpx")))
                ) { viewModel.importGpxTrack(it.first()) }
            },
            speciesCsvEnabled = uiState.annotations.any { it.isBirdNetDetection },
            onExportSpeciesCsv = {
                val annotations = uiState.annotations.filter { it.isBirdNetDetection }
                if (annotations.isNotEmpty()) {
                    val results = annotations.mapNotNull { ann ->
                        val best = ann.candidates.maxByOrNull { it.confidence } ?: return@mapNotNull null
                        ClassifierResult(
                            species = ann.label,
                            scientificName = best.scientificName,
                            confidence = best.confidence,
                            startTime = ann.startTimeSec,
                            endTime = ann.endTimeSec
                        )
                    }
                    val audioName = uiState.audioFile?.name ?: "unbekannt"
                    val csvSettings = ch.etasystems.amsel.data.SettingsStore.load()
                    val csvStartDir = lastExportDir
                        ?: csvSettings.resolvedExportDir()
                        ?: javax.swing.filechooser.FileSystemView.getFileSystemView().defaultDirectory
                    mitDateidialog {
                        val ziel = Dateidialog.speichern(
                            titel = "Arten-CSV exportieren",
                            vorschlag = File(csvStartDir, audioName.substringBeforeLast('.') + "_arten.csv"),
                            filter = listOf(Dateidialog.Filter("CSV (*.csv)", listOf("csv")))
                        )
                        if (ziel != null) {
                            var file = ziel.datei
                            if (!file.name.endsWith(".csv")) file = File(file.absolutePath + ".csv")
                            lastExportDir = file.parentFile
                            SpeciesCsvExporter.export(file, results, audioName)
                        }
                    }
                }
            }
        )

        // Edit-Modus ist jetzt in der Toolbar (Edit-Icon)

        // Panel-Inhalt (klappt auf/zu je nach Tab-Auswahl)
        AnimatedVisibility(visible = selectedTab >= 0 && uiState.overviewSpectrogramData != null) {
            Column {
                when (selectedTab) {
                    0 -> FilterPanel(
                        config = uiState.filterConfig,
                        isBatMode = uiState.detectedMode == "bat",
                        onConfigChanged = viewModel::applyFilterDebounced,
                        onClose = { selectedTab = -1 },
                        onNormalize = { viewModel.toggleNormalization() },
                        hasAudio = uiState.audioFile != null,
                        isNormalized = uiState.isNormalized,
                        normGainDb = uiState.normGainDb
                    )
                    1 -> DisplaySettingsPanel(
                        dbRange = uiState.displayDbRange,
                        gamma = uiState.displayGamma,
                        onDbRangeChanged = viewModel::setDisplayDbRange,
                        onGammaChanged = viewModel::setDisplayGamma,
                        currentPalette = Colormap.getActivePalette(),
                        onPaletteChanged = { palette ->
                            Colormap.setActivePalette(palette)
                            viewModel.refreshAfterPaletteChange()
                        },
                        exportBlackAndWhite = uiState.exportBlackAndWhite,
                        onToggleExportBW = viewModel::toggleExportBlackAndWhite,
                        useLogFreqAxis = uiState.useLogFreqAxis,
                        onToggleLogFreqAxis = viewModel::toggleLogFreqAxis,
                        onClose = { selectedTab = -1 }
                    )
                    // Tab 2 = Lautstaerke → kein separates Panel, Editing direkt in den Canvases
                }
            }
        }

        // Lautstaerke-Modus: Leiste mit Stand, Bedienung und Zuruecksetzen (wie die Panels der anderen Tabs)
        // Sichtbar auch bei ausgeschalteter Kurve, solange beim Abspielen verstaerkt wird
        if (uiState.volumeEnvelopeActive || uiState.playbackGainDb != 0f) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val anzahl = uiState.volumeEnvelope.size
                val grundDb = uiState.playbackGainDb
                // Nur Ausgang beim Abhoeren: kein Einfluss auf Sonogramm und Export
                Text("Abhörlautstärke", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = grundDb,
                    onValueChange = { viewModel.setPlaybackGain(it) },
                    valueRange = 0f..ch.etasystems.amsel.core.model.WIEDERGABE_MAX_DB,
                    modifier = Modifier.width(260.dp).padding(horizontal = 8.dp)
                )
                Text(
                    "+${grundDb.toInt()} dB",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(48.dp)
                )
                Spacer(Modifier.width(12.dp))
                if (uiState.volumeEnvelopeActive) {
                Text(
                    "Fades (Sonogramm, Abhören, Export): " + when (anzahl) {
                        0 -> "kein Punkt"
                        1 -> "1 Punkt (ganze Aufnahme)"
                        else -> "$anzahl Punkte"
                    } + ". Klick ins Sonogramm setzt einen Punkt, Ziehen verschiebt, Entf löscht.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { viewModel.clearVolumeEnvelope() },
                    enabled = anzahl > 0
                ) { Text("Kurve löschen") }
                TextButton(onClick = { viewModel.toggleVolumeEnvelope() }) { Text("Kurve aus") }
                } else {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { viewModel.setPlaybackGain(0f) }) { Text("0 dB") }
                }
            }
        }

        // Status-Zeile
        // Keine obere Statusleiste mehr — alles in der Seitenleiste

        // Hauptbereich: Seitenleiste | VerticalSplitter | Sonogramm+Galerie
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Annotation-Seitenleiste mit draggable Breite (immer sichtbar, nicht im Full View)
            if (!uiState.fullView) {
                // Fokus-Indikator links an der Seitenleiste
                if (activePanelIndex > 0) {
                    Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
                Column(modifier = Modifier.width(sidebarWidth.dp).fillMaxHeight()) {
                    if (vergleich != null) ch.etasystems.amsel.ui.annotation.ModellVergleichPanel(
                        ergebnis = vergleich,
                        aktiveAnnotationId = uiState.activeAnnotationId,
                        onZeige = viewModel::zeigeAnnotation,
                        onExport = {
                            val audio = uiState.audioFile
                            val start = lastExportDir ?: savedSettings.resolvedExportDir() ?: audio?.absoluteFile?.parentFile
                            mitDateidialog {
                                val ziel = Dateidialog.speichern(
                                    titel = "Modellvergleich exportieren",
                                    vorschlag = File(start, (audio?.nameWithoutExtension ?: "vergleich") + "_modellvergleich.csv"),
                                    filter = listOf(Dateidialog.Filter("CSV (*.csv)", listOf("csv")))
                                )
                                if (ziel != null) {
                                    var datei = ziel.datei
                                    if (!datei.name.endsWith(".csv", ignoreCase = true)) datei = File(datei.absolutePath + ".csv")
                                    lastExportDir = datei.parentFile
                                    try {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            ch.etasystems.amsel.core.classifier.ModellVergleich.schreibeCsv(datei, vergleich, audio?.name.orEmpty())
                                        }
                                        viewModel.meldeStatus("Exportiert: ${datei.name}")
                                    } catch (e: Exception) {
                                        viewModel.meldeStatus("Export fehlgeschlagen: ${e.message}")
                                    }
                                }
                            }
                        },
                        modifier = if (activePanelIndex == 0 || activePanelIndex == 1)
                            Modifier.weight(1f)
                        else
                            Modifier.heightIn(min = 60.dp, max = 120.dp)
                    ) else AnnotationPanel(
                        annotations = uiState.annotations,
                        activeAnnotationId = uiState.activeAnnotationId,
                        editingLabelId = uiState.editingLabelId,
                        onSelect = viewModel::selectAnnotation,
                        onDelete = viewModel::deleteAnnotation,
                        onUpdateLabel = viewModel::updateAnnotationLabel,
                        onStartEdit = viewModel::startEditingLabel,
                        onStopEdit = viewModel::stopEditingLabel,
                        onZoomToEvent = { ann ->
                            val pre = savedSettings.eventPrerollSec
                            val post = savedSettings.eventPostrollSec
                            viewModel.selectAnnotation(ann.id)
                            viewModel.zoomToRange(
                                (ann.startTimeSec - pre).coerceAtLeast(0f),
                                ann.endTimeSec + post
                            )
                        },
                        // Unbekannter Wert (von Hand geaendert, neuere Version): Deutsch statt Absturz
                        speciesLanguage = ch.etasystems.amsel.core.i18n.SpeciesTranslations.Language.entries
                            .firstOrNull { it.name == savedSettings.speciesLanguage }
                            ?: ch.etasystems.amsel.core.i18n.SpeciesTranslations.Language.DE,
                        showScientificNames = savedSettings.showScientificNames,
                        // Multi-Select (U3)
                        selectedAnnotationIds = uiState.selectedAnnotationIds,
                        onToggleSelection = viewModel::toggleMultiSelection,
                        onSelectAll = viewModel::selectAllAnnotations,
                        onClearSelection = viewModel::clearMultiSelection,
                        onDeleteSelected = viewModel::deleteSelectedAnnotations,
                        onExportReport = viewModel::exportReport,
                        onMesswerteNeu = viewModel::messwerteNeuBerechnen,
                        onShiftClick = viewModel::selectRange,
                        isSoloMode = uiState.isSoloMode,
                        viewStartSec = uiState.viewStartSec,
                        viewEndSec = uiState.viewEndSec,
                        onMemo = viewModel::playMemo,
                        filter = listenFilter,
                        onFilter = viewModel::setzeListenFilter,
                        memoSpielt = { ann ->
                            uiState.playingReferenceId.startsWith(MEMO_PRAEFIX) &&
                                (uiState.isPlaying || uiState.isPaused) &&
                                uiState.playingReferenceId == MEMO_PRAEFIX + viewModel.memoDatei(ann)?.absolutePath
                        },
                        modifier = if (activePanelIndex == 0 || activePanelIndex == 1)
                            Modifier.weight(1f)
                        else
                            Modifier.heightIn(min = 60.dp, max = 120.dp)
                    )
                    // Kandidatenliste fuer aktive BirdNET-Annotation (undockbar)
                    val activeAnn = uiState.activeAnnotation
                    if (activeAnn != null) {
                        HorizontalDivider()
                        val candidateModifier = if (activePanelIndex == 2)
                            Modifier.weight(1f)
                        else
                            Modifier
                        Box(modifier = candidateModifier) {
                            UndockablePanel(state = candidatePanelState) {
                                CandidatePanel(
                                    annotation = activeAnn,
                                    onAdoptCandidate = { candidate ->
                                        viewModel.adoptCandidate(activeAnn.id, candidate)
                                    },
                                    onVerifyCandidate = { candidate ->
                                        viewModel.verifyCandidateAndSearch(activeAnn.id, candidate)
                                    },
                                    onRejectCandidate = { candidate ->
                                        viewModel.rejectCandidateInAnnotation(activeAnn.id, candidate)
                                    },
                                    onResetCandidate = { candidate ->
                                        viewModel.resetCandidateInAnnotation(activeAnn.id, candidate)
                                    },
                                    onUncertainCandidate = { candidate ->
                                        viewModel.uncertainCandidateInAnnotation(activeAnn.id, candidate)
                                    },
                                    onAddCandidate = { sciName, displayLabel ->
                                        viewModel.addManualCandidate(activeAnn.id, sciName, displayLabel)
                                    },
                                    onUpdateNotes = { notes -> viewModel.updateAnnotationNotes(activeAnn.id, notes) },
                                    onUpdateLabel = { label -> viewModel.updateAnnotationLabel(activeAnn.id, label) }
                                )
                            }
                        }
                    } else if (candidatePanelState.isUndocked) {
                        // Wenn abgedockt aber keine Annotation aktiv: Platzhalter zeigen
                        HorizontalDivider()
                        UndockablePanel(state = candidatePanelState) {
                            Box(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "Keine Annotation ausgewählt",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }

                    // Audiofiles-Panel (sichtbar sobald Dateien geladen, mit integrierten Slices)
                    if (uiState.loadedAudioFiles.isNotEmpty()) {
                        HorizontalDivider()
                        val audiofilesModifier = if (activePanelIndex == 3)
                            Modifier.weight(1f)
                        else
                            Modifier
                        Box(modifier = audiofilesModifier) {
                            UndockablePanel(state = audiofilesPanelState) {
                                AudiofilesPanel(
                                    loadedFiles = uiState.loadedAudioFiles,
                                    activeFileId = uiState.activeAudioFileId,
                                    activeSliceIndex = uiState.activeSliceIndex,
                                    onSelectFile = { fileId -> viewModel.switchAudioFile(fileId) },
                                    onSelectSlice = { index -> viewModel.selectSlice(index) },
                                    onRemoveFile = { fileId -> viewModel.removeAudioFile(fileId) },
                                    annotationCount = uiState.annotations.size,
                                    annotationStatsPerFile = uiState.annotationStatsPerFile,
                                    onAddFile = {
                                        waehleDateien(
                                            titel = "Audiodatei öffnen",
                                            startOrdner = savedSettings.audioImportDir.takeIf { it.isNotBlank() }?.let { File(it) },
                                            filter = listOf(Dateidialog.Filter("Audio", listOf("wav", "mp3", "flac", "ogg", "m4a")))
                                        ) { viewModel.importAudio(it.first()) }
                                    },
                                    onShowZeitstempel = { showZeitstempelDialog = true },
                                    isFocused = activePanelIndex == 3
                                )
                            }
                        }
                    }

                    // Preset-Name + Dateiname + Status unten in der Seitenleiste
                    Column(modifier = Modifier.padding(8.dp)) {
                        // Preset-Name (Vogel/Fledermaus/Insekt)
                        if (uiState.detectedMode.isNotEmpty()) {
                            val presetName = savedSettings.let { s ->
                                if (s.maxFrequencyHz > 20000) "Fledermaus"
                                else if (s.maxFrequencyHz > 16000) "Insekt"
                                else "Vogel"
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (uiState.detectedMode == "bat")
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f)
                                else
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                            ) {
                                Text(
                                    presetName,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        // Dateiname
                        if (uiState.audioFile != null) {
                            Text(
                                uiState.audioFile?.name ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                softWrap = true
                            )
                        }
                        if (uiState.sidebarStatus.isNotEmpty()) {
                            Text(
                                uiState.sidebarStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF4CAF50),
                                softWrap = true
                            )
                        }
                        // Laufender Scan: Balken, Anteil, Restzeit, Abbrechen
                        val f = scanFortschritt
                        if (f != null) {
                            ScanFortschrittAnzeige(f, Modifier.fillMaxWidth().padding(top = 4.dp), mitDatei = true,
                                onAbbrechen = viewModel::scanAbbrechen)
                        } else if (uiState.isBackgroundScanning) {
                            Text(
                                "Scan: ${uiState.scanDetectionCount} Events",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Vertikaler Splitter zwischen Seitenleiste und Hauptbereich
                VerticalSplitter(
                    onDrag = { delta ->
                        sidebarWidth = (sidebarWidth + delta).coerceIn(180f, 400f)
                    }
                )
            }

            // Sonogramm + Ergebnisse (rechte Seite)
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (uiState.overviewSpectrogramData != null && !uiState.fullView) {
                    // Overview → Viewport-Drag (frei, Bild eingefroren) + Gummiband
                    OverviewStrip(
                        spectrogramData = uiState.overviewSpectrogramData,
                        viewStartSec = uiState.viewStartSec,
                        viewEndSec = uiState.viewEndSec,
                        totalDurationSec = uiState.totalDurationSec,
                        annotations = sonogrammAnnotationen,
                        playbackPositionSec = {
                            if ((uiState.isPlaying || uiState.isPaused) && !uiState.playingReferenceId.startsWith(MEMO_PRAEFIX)) playbackPosition.value else null
                        },
                        paletteVersion = uiState.paletteVersion,
                        onViewRangeChanged = { start, end -> viewModel.updateViewRange(start, end) },
                        onViewRangeDrag = { start, end -> viewModel.updateViewRangeLive(start, end) },
                        onViewRangeDragEnd = { viewModel.commitViewRange() },
                        onRubberBandSelect = { start, end -> viewModel.rubberBandSelect(start, end) },
                        displayDbRange = uiState.displayDbRange,
                        displayGamma = uiState.displayGamma,
                        volumeGainsLog10 = null,  // Gains in Pipeline
                        volumePoints = if (uiState.volumeEnvelopeActive) uiState.volumeEnvelope else emptyList()
                    )

                    // Timeline → freies Drag (Bild eingefroren), Recompute bei DragEnd
                    TimelineBar(
                        viewStartSec = uiState.viewStartSec,
                        viewEndSec = uiState.viewEndSec,
                        totalDurationSec = uiState.totalDurationSec,
                        onRangeChanged = { start, end -> viewModel.updateViewRange(start, end) },
                        onRangeDrag = { start, end -> viewModel.updateViewRangeLive(start, end) },
                        onRangeDragEnd = { viewModel.commitViewRange() }
                    )
                }

                // Zoom-Canvas mit Navigations-Pfeilen (nimmt verfuegbaren Platz)
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Links: Startpunkt verschieben
                    Column(
                        modifier = Modifier.width(28.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val step = 0.5f
                        IconButton(
                            onClick = {
                                val newStart = (uiState.viewStartSec - step).coerceAtLeast(0f)
                                viewModel.zoomToRange(newStart, uiState.viewEndSec)
                            },
                            enabled = uiState.overviewSpectrogramData != null && uiState.viewStartSec > 0f,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                val newStart = (uiState.viewStartSec + step).coerceAtMost(uiState.viewEndSec - 0.5f)
                                viewModel.zoomToRange(newStart, uiState.viewEndSec)
                            },
                            enabled = uiState.overviewSpectrogramData != null && uiState.viewEndSec - uiState.viewStartSec > 0.5f,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(20.dp))
                        }
                    }

                    Surface(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                    if (uiState.zoomedSpectrogramData != null) {
                        // Kontextmenu-State fuer Rechtsklick auf Annotation
                        var contextMenuAnnotationId by remember { mutableStateOf<String?>(null) }
                        var contextMenuOffset by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
                        val density = androidx.compose.ui.platform.LocalDensity.current

                        // U2b: Kontextmenu-State fuer Rechtsklick auf leere Canvas-Stelle
                        var showCanvasContextMenu by remember { mutableStateOf(false) }
                        var canvasContextMenuOffset by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
                        var canvasContextMenuTimeSec by remember { mutableStateOf(0f) }

                        Box {
                        ZoomedCanvas(
                            spectrogramData = uiState.zoomedSpectrogramData,
                            selection = uiState.selection,
                            onSelectionChanged = viewModel::updateSelection,
                            selectionMode = uiState.selectionMode,
                            viewStartSec = uiState.viewStartSec,
                            viewEndSec = uiState.viewEndSec,
                            annotations = sonogrammAnnotationen,
                            activeAnnotationId = uiState.activeAnnotationId,
                            onAnnotationClicked = viewModel::selectAnnotation,
                            onAnnotationRightClicked = { annId, px, py ->
                                contextMenuAnnotationId = annId
                                contextMenuOffset = with(density) {
                                    androidx.compose.ui.unit.DpOffset(px.toDp(), py.toDp())
                                }
                                viewModel.selectAnnotation(annId)
                            },
                            onCanvasRightClicked = { timeSec, _, px, py ->
                                canvasContextMenuTimeSec = timeSec
                                canvasContextMenuOffset = with(density) {
                                    androidx.compose.ui.unit.DpOffset(px.toDp(), py.toDp())
                                }
                                showCanvasContextMenu = true
                            },
                            playbackPositionSec = {
                                if ((uiState.isPlaying || uiState.isPaused) && !uiState.playingReferenceId.startsWith(MEMO_PRAEFIX)) playbackPosition.value else null
                            },
                            isComputing = uiState.isComputingZoom,
                            paletteVersion = uiState.paletteVersion,
                            displayDbRange = uiState.displayDbRange,
                            displayGamma = uiState.displayGamma,
                            volumeGainsLog10 = null,  // Gains in Pipeline
                            volumePoints = if (uiState.volumeEnvelopeActive) uiState.volumeEnvelope else emptyList(),
                            volumeEditMode = uiState.volumeEnvelopeActive,
                            onVolumeAddPoint = { t, g -> viewModel.addVolumePoint(t, g) },
                            onVolumeMovePoint = { i, t, g -> viewModel.moveVolumePoint(i, t, g) },
                            onVolumeRemovePoint = { i -> viewModel.removeVolumePoint(i) },
                            selectedVolumeIndex = uiState.selectedVolumeIndex,
                            onVolumeSelectPoint = { i -> viewModel.selectVolumePoint(i) },
                            freqZoom = uiState.displayFreqZoom,
                            useLogFreqAxis = uiState.useLogFreqAxis,
                            editMode = uiState.editMode,
                            onAnnotationBoundsChanged = { id, s, e, lo, hi ->
                                viewModel.updateAnnotationBounds(id, s, e, lo, hi)
                            },
                            normReferenceMaxDb = uiState.normReferenceMaxDb,
                            // Space+Klick: Play ab Position (AP-52)
                            isSpaceHeld = isSpaceHeld,
                            onClickToSeek = { timeSec ->
                                spaceClickUsed = true
                                viewModel.seekToPositionAndPlay(timeSec)
                            },
                            // Klick in die Zeitachse: Wiedergabe ab dort
                            onZeitachseKlick = { timeSec -> viewModel.seekToPositionAndPlay(timeSec) }
                        )

                        // U2a: Erweitertes Kontextmenu bei Rechtsklick auf Annotation
                        DropdownMenu(
                            expanded = contextMenuAnnotationId != null,
                            onDismissRequest = { contextMenuAnnotationId = null },
                            offset = contextMenuOffset
                        ) {
                            val annId = contextMenuAnnotationId
                            val ann = annId?.let { id -> uiState.annotations.find { it.id == id } }

                            DropdownMenuItem(
                                text = { Text("BirdNET analysieren") },
                                onClick = {
                                    contextMenuAnnotationId = null
                                    if (annId != null) viewModel.scanBirdNetRegion(annId)
                                },
                                leadingIcon = { Icon(Icons.Default.Search, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Umbenennen (F2)") },
                                onClick = {
                                    contextMenuAnnotationId = null
                                    if (annId != null) viewModel.startEditingLabel(annId)
                                },
                                leadingIcon = { Icon(Icons.Default.Edit, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Löschen (Del)") },
                                onClick = {
                                    contextMenuAnnotationId = null
                                    if (annId != null) viewModel.deleteAnnotation(annId)
                                },
                                leadingIcon = { Icon(Icons.Default.Delete, null) }
                            )

                            HorizontalDivider()

                            if (ann != null) {
                                DropdownMenuItem(
                                    text = { Text("Hierhin zoomen") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        val zoomSettings = ch.etasystems.amsel.data.SettingsStore.load()
                                        val pre = zoomSettings.eventPrerollSec
                                        val post = zoomSettings.eventPostrollSec
                                        viewModel.zoomToRange(
                                            (ann.startTimeSec - pre).coerceAtLeast(0f),
                                            ann.endTimeSec + post
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Default.ZoomIn, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Abspielen") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        viewModel.playRange(ann.startTimeSec, ann.endTimeSec)
                                    },
                                    leadingIcon = { Icon(Icons.Default.Search, null) }
                                )

                                HorizontalDivider()

                                DropdownMenuItem(
                                    text = { Text("Region als WAV exportieren") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        viewModel.exportRegionWav(ann.startTimeSec, ann.endTimeSec)
                                    },
                                    leadingIcon = { Icon(Icons.Default.AudioFile, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Region als PNG exportieren") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        viewModel.exportRegionPng(ann.startTimeSec, ann.endTimeSec)
                                    },
                                    leadingIcon = { Icon(Icons.Default.Image, null) }
                                )

                                HorizontalDivider()

                                DropdownMenuItem(
                                    text = { Text("Vergleichen — Sonogramm laden") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        viewModel.zoomToRange(ann.startTimeSec, ann.endTimeSec)
                                        waehleDateien(
                                            titel = "Sonogramm-Bild zum Vergleichen",
                                            filter = listOf(Dateidialog.Filter("Bilder (PNG, JPG)", listOf("png", "jpg", "jpeg")))
                                        ) { viewModel.importSonogramImage(it.first()) }
                                    },
                                    leadingIcon = { Icon(Icons.Default.Image, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Vergleichen — Audio laden") },
                                    onClick = {
                                        contextMenuAnnotationId = null
                                        viewModel.zoomToRange(ann.startTimeSec, ann.endTimeSec)
                                        waehleDateien(
                                            titel = "Audio zum Vergleichen",
                                            filter = listOf(Dateidialog.Filter("Audio (WAV, MP3, FLAC, M4A)", listOf("wav", "mp3", "flac", "m4a", "m4p")))
                                        ) { viewModel.importCompareFile(it.first()) }
                                    },
                                    leadingIcon = { Icon(Icons.Default.AudioFile, null) }
                                )
                            }
                        }

                        // U2b: Canvas-Kontextmenue (Rechtsklick auf leere Stelle)
                        DropdownMenu(
                            expanded = showCanvasContextMenu,
                            onDismissRequest = { showCanvasContextMenu = false },
                            offset = canvasContextMenuOffset
                        ) {
                            DropdownMenuItem(
                                text = { Text("Neue Annotation hier") },
                                onClick = {
                                    viewModel.createAnnotationAt(canvasContextMenuTimeSec)
                                    showCanvasContextMenu = false
                                },
                                leadingIcon = { Icon(Icons.Default.Edit, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Hierhin zoomen") },
                                onClick = {
                                    viewModel.zoomToTime(canvasContextMenuTimeSec)
                                    showCanvasContextMenu = false
                                },
                                leadingIcon = { Icon(Icons.Default.ZoomIn, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("Ab hier abspielen") },
                                onClick = {
                                    viewModel.playFromTime(canvasContextMenuTimeSec)
                                    showCanvasContextMenu = false
                                },
                                leadingIcon = { Icon(Icons.Default.Search, null) }
                            )
                            DropdownMenuItem(
                                text = { Text("BirdNET: Sichtbaren Bereich scannen") },
                                onClick = {
                                    viewModel.scanBirdNetVisible()
                                    showCanvasContextMenu = false
                                },
                                leadingIcon = { Icon(Icons.Default.Search, null) }
                            )
                        }
                        } // Box
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "Audio importieren um Sonogramm anzuzeigen\n(WAV, MP3, FLAC)",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                            )
                        }
                    }
                    }  // Surface

                    // Rechts: Endpunkt verschieben
                    Column(
                        modifier = Modifier.width(28.dp).fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val step = 0.5f
                        val total = uiState.overviewSpectrogramData?.durationSec ?: 0f
                        IconButton(
                            onClick = {
                                val newEnd = (uiState.viewEndSec - step).coerceAtLeast(uiState.viewStartSec + 0.5f)
                                viewModel.zoomToRange(uiState.viewStartSec, newEnd)
                            },
                            enabled = uiState.overviewSpectrogramData != null && uiState.viewEndSec - uiState.viewStartSec > 0.5f,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                val newEnd = (uiState.viewEndSec + step).coerceAtMost(total)
                                viewModel.zoomToRange(uiState.viewStartSec, newEnd)
                            },
                            enabled = uiState.overviewSpectrogramData != null && uiState.viewEndSec < total,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(20.dp))
                        }
                    }
                }  // Row Zoom-Canvas

                // Vergleichsdatei-Sonogramm (unterhalb des Hauptsonogramms)
                if (uiState.compareSpectrogramData != null) {
                    HorizontalDivider(thickness = 2.dp, color = Color(0xFF4CAF50).copy(alpha = 0.5f))
                    Surface(
                        modifier = Modifier.weight(0.6f).fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Vergleich: ${uiState.compareFile?.name ?: ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF4CAF50)
                                )
                                IconButton(
                                    onClick = { viewModel.clearCompareFile() },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Schliessen",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            ZoomedCanvas(
                                spectrogramData = uiState.compareSpectrogramData,
                                selection = null,
                                onSelectionChanged = {},
                                selectionMode = false,
                                viewStartSec = uiState.viewStartSec,
                                viewEndSec = uiState.viewEndSec,
                                annotations = emptyList(),
                                activeAnnotationId = null,
                                onAnnotationClicked = {},
                                paletteVersion = uiState.paletteVersion,
                                displayDbRange = uiState.displayDbRange,
                                displayGamma = uiState.displayGamma,
                                useLogFreqAxis = uiState.useLogFreqAxis
                            )
                        }
                    }
                }

                // Referenz-Sonogramm-Galerie (Thumbnails + grosses Bild)
                val activeResults = uiState.activeAnnotation?.matchResults ?: emptyList()
                if (activeResults.isNotEmpty() || uiState.selectedMatchResult != null) {
                    // Draggable Splitter mit detectVerticalDragGestures fuer korrekte Pointer-Capture
                    // (HorizontalSplitter nutzt raw awaitPointerEvent, das keine Pointer-Capture macht —
                    //  bei 4dp Hoehe verliert der Handler sofort die Events)
                    val splitterInteraction = remember { MutableInteractionSource() }
                    val splitterHovered by splitterInteraction.collectIsHoveredAsState()
                    val density = LocalDensity.current
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .hoverable(splitterInteraction)
                            .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.N_RESIZE_CURSOR)))
                            .pointerInput(Unit) {
                                detectVerticalDragGestures { _, dragAmount ->
                                    val deltaDp = dragAmount / density.density
                                    galleryHeight = (galleryHeight - deltaDp).coerceIn(80f, 500f)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (splitterHovered) Color(0xFF4CAF50) else Color(0xFF333333))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (uiState.playbackMode == PlaybackMode.REFERENCE) Modifier.border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = MaterialTheme.shapes.small
                                ) else Modifier
                            )
                    ) {
                        SonogramGallery(
                            matchResults = activeResults,
                            selectedResult = uiState.selectedMatchResult,
                            onSelectResult = { result -> viewModel.selectMatchResult(result) },
                            onPlayAudio = { result -> viewModel.playReferenceAudio(result) },
                            onStopAudio = { viewModel.stopPlayback() },
                            onClose = { viewModel.clearMatchResult() },
                            isLoading = uiState.isSearching,
                            isPlayingAudio = uiState.isPlaying,
                            playingRecordingId = uiState.playingReferenceId,
                            downloadingRecordingId = uiState.downloadingReferenceId,
                            referencePlaybackPositionSec = {
                                if (uiState.playbackMode == PlaybackMode.REFERENCE) playbackPosition.value else 0f
                            },
                            referenceAudioDurationSec = uiState.referenceAudioDurationSec,
                            speciesLocale = speciesLocale,
                            isSyncMode = uiState.isSyncMode,
                            refViewOffsetSec = uiState.refViewOffsetSec,
                            visibleDurationSec = uiState.viewEndSec - uiState.viewStartSec,
                            onRefOffsetChange = viewModel::setRefViewOffset,
                            modifier = Modifier.fillMaxWidth().height(galleryHeight.dp)
                        )
                    }
                }
            }
        }
    }

    // Busy-Overlay: blockiert alle Klicks waehrend Berechnung laeuft
    if (isBusy) {
        Box(
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                tonalElevation = 8.dp
            ) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(
                            uiState.statusText.ifEmpty { "Berechne..." },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    // Scan: Anteil, Restzeit und Abbrechen auch waehrend des ersten (blockierenden) Abschnitts
                    scanFortschritt?.let { f ->
                        ScanFortschrittAnzeige(f, Modifier.width(420.dp), onAbbrechen = viewModel::scanAbbrechen)
                    }
                }
            }
        }
    }
    } // Box
}


// ====================================================================
// U1: Globale Tastaturkuerzel
// ====================================================================

private fun handleGlobalShortcut(
    event: KeyEvent,
    viewModel: CompareViewModel,
    uiState: CompareUiState,
    onScan: () -> Unit,
    onHilfe: () -> Unit = {}
): Boolean {
    val ctrl = event.isCtrlPressed
    return when {
        // === Datei ===
        ctrl && event.key == Key.S -> { viewModel.saveProjectManual(); true }
        ctrl && event.key == Key.Z -> { viewModel.undo(); true }

        // === Wiedergabe ===
        event.key == Key.Escape -> {
            when {
                // Auch eine pausierte Wiedergabe: sonst setzte die Leertaste spaeter dort fort
                // ... und eine, deren Abschnitt noch laedt: sonst startete sie nach Esc trotzdem
                uiState.isPlaying || uiState.isPaused || viewModel.wiedergabeLaedt() -> { viewModel.stopPlayback(); true }
                uiState.selectedAnnotationIds.isNotEmpty() -> { viewModel.clearMultiSelection(); true }
                // Vorher clearSelection(): das loeschte nur die Bereichsauswahl, die Markierung blieb aktiv
                uiState.activeAnnotationId != null -> { viewModel.markierungAufheben(); true }
                uiState.selection != null -> { viewModel.clearSelection(); true }
                else -> false
            }
        }

        // === Navigation (S + Pfeil wird in onPreviewKeyEvent behandelt) ===
        event.key == Key.DirectionLeft && !ctrl -> { viewModel.navigateLeft(); true }
        event.key == Key.DirectionRight && !ctrl -> { viewModel.navigateRight(); true }
        event.key == Key.DirectionLeft && ctrl -> { viewModel.previousAnnotation(); true }
        event.key == Key.DirectionRight && ctrl -> { viewModel.nextAnnotation(); true }

        // === Zoom ===
        event.key == Key.Plus || event.key == Key.Equals -> { viewModel.zoomIn(); true }
        event.key == Key.Minus -> { viewModel.zoomOut(); true }
        event.key == Key.Zero && ctrl -> { viewModel.zoomReset(); true }

        // === Multi-Select (U3) ===
        ctrl && event.key == Key.A -> { viewModel.selectAllAnnotations(); true }

        // === Annotation ===
        event.key == Key.Delete || event.key == Key.Backspace -> {
            if (uiState.selectedAnnotationIds.isNotEmpty()) {
                viewModel.deleteSelectedAnnotations(); true
            } else {
                val annId = uiState.activeAnnotationId
                if (annId != null) { viewModel.deleteAnnotation(annId); true } else false
            }
        }

        // === Loop-Toggle (L-Taste, AP-29 / AP-47: CapsLock = Referenz-Loop) ===
        event.key == Key.L && !ctrl && uiState.editingLabelId == null -> {
            if (uiState.playbackMode == PlaybackMode.REFERENCE) viewModel.toggleReferenceLoop() else viewModel.toggleLoop()
            true
        }

        // === Schnellkontrolle: J = bestaetigen, N = verwerfen, danach zur naechsten im Listenfilter ===
        event.key == Key.J && !ctrl && uiState.editingLabelId == null -> { viewModel.pruefenUndWeiter(bestaetigen = true); true }
        event.key == Key.N && !ctrl && uiState.editingLabelId == null -> { viewModel.pruefenUndWeiter(bestaetigen = false); true }

        // === Analyse ===
        // Scan fragt zuerst nach (vorhandene Erkennungen, Modell)
        event.key == Key.F5 -> { onScan(); true }
        event.key == Key.F1 -> { onHilfe(); true }
        event.key == Key.F2 -> {
            val annId = uiState.activeAnnotationId
            if (annId != null) { viewModel.startEditingLabel(annId); true } else false
        }

        else -> false
    }
}


private var lastExportDir: File? = null

/** Delegiert an AudioExporter.ffmpegAvailable. */
private val ffmpegAvailable: Boolean get() = AudioExporter.ffmpegAvailable

/** Rueckgabe: Datei + Typ ("png", "wav", "flac", "mp3", "wav10x") */
private suspend fun showExportDialog(suggestedName: String = "sonogramm_export.png", isBatMode: Boolean = false): Pair<File, String>? {
    val exportSettings = ch.etasystems.amsel.data.SettingsStore.load()
    val startDir = lastExportDir
        ?: exportSettings.resolvedExportDir()
        ?: javax.swing.filechooser.FileSystemView.getFileSystemView().defaultDirectory

    // Typen in der Reihenfolge der Auswahl im Dialog: Typ, Name, Endung
    val typen = buildList {
        add(Triple("png", "Sonogramm (*.png)", "png"))
        add(Triple("wav", "Audio WAV (*.wav)", "wav"))
        if (ffmpegAvailable) {
            add(Triple("flac", "Audio FLAC (*.flac)", "flac"))
            add(Triple("m4a", "Audio M4A/AAC (*.m4a)", "m4a"))
            add(Triple("mp3", "Audio MP3 (*.mp3)", "mp3"))
        }
        if (isBatMode) add(Triple("wav10x", "Audio WAV 10x Zeitdehnung (*.wav)", "wav"))
    }
    val ziel = Dateidialog.speichern(
        titel = "Region exportieren",
        vorschlag = File(startDir, suggestedName),
        filter = typen.map { Dateidialog.Filter(it.second, listOf(it.third)) }
    ) ?: return null
    val (type, _, ext) = typen.getOrElse(ziel.filterIndex) { typen[0] }
    // Endung passend zum gewaehlten Typ: eine andere Export-Endung ersetzen, sonst anhaengen
    var file = ziel.datei
    if (!file.name.endsWith(".$ext", ignoreCase = true)) {
        val basis = if (file.extension.lowercase() in typen.map { it.third }) file.nameWithoutExtension else file.name
        file = File(file.absoluteFile.parentFile, "$basis.$ext")
    }
    lastExportDir = file.parentFile
    return Pair(file, type)
}

// ════════════════════════════════════════════════════════════════════
// Anzeige-Einstellungen (Dynamik + Helligkeit) als Panel im Ansicht-Tab
// ════════════════════════════════════════════════════════════════════

@Composable
private fun DisplaySettingsPanel(
    dbRange: Float,
    gamma: Float,
    onDbRangeChanged: (Float) -> Unit,
    onGammaChanged: (Float) -> Unit,
    currentPalette: Colormap.Palette,
    onPaletteChanged: (Colormap.Palette) -> Unit,
    exportBlackAndWhite: Boolean,
    onToggleExportBW: () -> Unit,
    useLogFreqAxis: Boolean = false,
    onToggleLogFreqAxis: () -> Unit = {},
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // Dynamik + Helligkeit Slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Dynamik-Slider (dB-Bereich)
                StepSlider(
                    label = "Dynamik",
                    value = dbRange,
                    valueRange = 3f..12f,
                    step = 0.5f,
                    format = { "${"%.1f".format(it)} dB" },
                    onValueChange = onDbRangeChanged,
                    modifier = Modifier.weight(1f),
                    tooltip = "Dynamikbereich der Anzeige in dB. Weniger = mehr Kontrast."
                )
                // Helligkeit-Slider (Gamma) — invertiert: links=dunkel(3.0), rechts=hell(0.2)
                StepSlider(
                    label = "Helligkeit",
                    value = 3.2f - gamma,
                    valueRange = 0.2f..3f,
                    step = 0.1f,
                    format = { "${"%.1f".format(3.2f - it)}" },
                    onValueChange = { onGammaChanged(3.2f - it) },
                    modifier = Modifier.weight(1f),
                    tooltip = "Helligkeit der Anzeige. Links = dunkel, rechts = hell."
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Farbpalette als FilterChip-Reihe
            Text(
                "Farbpalette",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (p in Colormap.Palette.entries) {
                    val label = when (p) {
                        Colormap.Palette.MAGMA -> "Magma"
                        Colormap.Palette.VIRIDIS -> "Viridis"
                        Colormap.Palette.INFERNO -> "Inferno"
                        Colormap.Palette.GRAYSCALE -> "Graustufen"
                        Colormap.Palette.BW_PRINT -> "S/W Druck"
                    }
                    FilterChip(
                        selected = currentPalette == p,
                        onClick = { onPaletteChanged(p) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.height(28.dp)
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                // S/W Export Toggle
                FilterChip(
                    selected = exportBlackAndWhite,
                    onClick = onToggleExportBW,
                    label = { Text("S/W Export", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.height(28.dp)
                )

                Spacer(modifier = Modifier.width(16.dp))

                // Frequenzachse: Linear / Logarithmisch
                FilterChip(
                    selected = useLogFreqAxis,
                    onClick = onToggleLogFreqAxis,
                    label = {
                        Text(
                            if (useLogFreqAxis) "Freq: Logarithmisch" else "Freq: Linear",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.height(28.dp)
                )
            }
        }
    }
}
