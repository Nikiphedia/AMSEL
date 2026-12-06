package ch.etasystems.amsel.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ch.etasystems.amsel.core.classifier.GpuInferenz
import ch.etasystems.amsel.core.classifier.InferenzWunsch
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import ch.etasystems.amsel.core.similarity.OnnxSimilarityMetric
import ch.etasystems.amsel.data.ModelRegistry
import ch.etasystems.amsel.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bereiche des Einstellungsdialogs, in der Reihenfolge der Navigation. */
internal enum class EinstellungsBereich(val titel: String, val icon: ImageVector) {
    ALLGEMEIN("Allgemein", Icons.Default.Settings),
    ERKENNUNG("Erkennung", Icons.Default.Tune),
    GRAFIKKARTE("Grafikkarte", Icons.Default.Memory),
    SONOGRAMM("Sonogramm", Icons.Default.GraphicEq),
    EXPORT("Export", Icons.Default.SaveAlt),
    REFERENZEN("Referenzen", Icons.Default.CloudDownload),
    ORDNER("Ordner", Icons.Default.Folder)
}

/**
 * Einstellungen: links die Bereiche, rechts deren Inhalt. Alle Bereiche werden zusammen mit
 * "Speichern" uebernommen; "Abbrechen" (oder Escape) verwirft die Aenderungen.
 */
@Composable
fun UnifiedSettingsDialog(
    // Aktuelle Werte fuer den Bereich Referenzen
    referenceSpeciesCount: Int = 0,
    referenceRecordingCount: Int = 0,
    downloadProgress: ch.etasystems.amsel.data.reference.ReferenceDownloader.DownloadProgress = ch.etasystems.amsel.data.reference.ReferenceDownloader.DownloadProgress(),
    // Callbacks
    onStartDownload: (List<String>, Int) -> Unit = { _, _ -> },
    onCancelDownload: () -> Unit = {},
    onApiKeySaved: (String) -> Unit = {},
    onSettingsChanged: () -> Unit = {},
    onRescanReferences: suspend () -> Unit = {},
    onStartAudioBatchDownload: (
        onProgress: (current: Int, total: Int, species: String) -> Unit,
        onComplete: (String) -> Unit,
        onCancel: () -> Unit
    ) -> Unit = { _, _, _ -> },
    onCancelAudioBatchDownload: () -> Unit = {},
    onGetAudioStats: (regionSetId: String) -> Pair<Int, Int> = { Pair(0, 0) },
    onDismiss: () -> Unit,
    /** Mit diesem Bereich oeffnen */
    startBereich: Int = 0
) {
    val geladen = remember { SettingsStore.load() }
    val e = remember { EinstellungenEntwurf(geladen) }
    var bereich by remember { mutableStateOf(EinstellungsBereich.entries.getOrElse(startBereich) { EinstellungsBereich.ALLGEMEIN }) }
    val scope = rememberCoroutineScope()

    // ── Modelle ──
    var showModelDialog by remember { mutableStateOf(false) }
    val modelRegistry = remember { ModelRegistry() }
    var modelsConfig by remember { mutableStateOf(modelRegistry.load()) }
    var modellHinweis by remember { mutableStateOf<String?>(null) }

    // ── Grafikkarte ──
    var gpuZustand by remember { mutableStateOf(GpuInferenz.zustand) }
    var gpuPrueftGerade by remember { mutableStateOf(false) }

    // ── Referenzen ──
    var efficientNetDa by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { efficientNetDa = withContext(Dispatchers.IO) { OnnxSimilarityMetric.isModelAvailable() } }
    var isRescanning by remember { mutableStateOf(false) }
    var rescanResult by remember { mutableStateOf("") }
    var isDownloadingAudio by remember { mutableStateOf(false) }
    var audioDownloadCurrent by remember { mutableIntStateOf(0) }
    var audioDownloadTotal by remember { mutableIntStateOf(0) }
    var audioDownloadSpecies by remember { mutableStateOf("") }
    var audioDownloadResult by remember { mutableStateOf("") }
    var audioExistingCount by remember { mutableIntStateOf(0) }
    var audioTotalCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(e.artenset) {
        withContext(Dispatchers.IO) {
            val stats = onGetAudioStats(e.artenset)
            audioExistingCount = stats.first
            audioTotalCount = stats.second
        }
    }

    if (showModelDialog) {
        ModelManagerDialog(
            models = modelsConfig.models,
            activeModel = modelsConfig.activeModel,
            hinweis = modellHinweis,
            onSelectModel = { filename ->
                // Selbstpruefung vor dem Aktivieren: laedt das Modell und rechnet ein Fenster
                scope.launch(Dispatchers.Default) {
                    modellHinweis = "Prüfe $filename ..."
                    val grund = OnnxBirdNetV3.pruefeAuswahl(filename)
                    if (grund == null) {
                        modelsConfig = modelsConfig.copy(activeModel = filename)
                        modelRegistry.save(modelsConfig)
                        modellHinweis = null
                    } else {
                        modellHinweis = "Nicht aktiviert: $grund"
                    }
                }
            },
            onAddModel = { onnxFile, labelsFile ->
                try {
                    val neu = modelRegistry.addModel(onnxFile, labelsFile)
                    modellHinweis = "Hinzugefügt: ${neu.name}. Zum Verwenden aktivieren (AMSEL prüft dabei das Modell)."
                } catch (e: Exception) {
                    modellHinweis = "Nicht hinzugefügt: ${e.message}"
                }
                modelsConfig = modelRegistry.load()
            },
            onFehler = { modellHinweis = it },
            onRemoveModel = { filename ->
                modelRegistry.removeModel(filename)
                modelsConfig = modelRegistry.load()
            },
            onDismiss = { showModelDialog = false }
        )
    }

    fun speichern() {
        // Frisch laden: Fenstergroesse, Listenordner usw. koennen sich seit dem Oeffnen geaendert haben
        val aktuell = SettingsStore.load()
        val neu = e.alsSettings(aktuell, modelsConfig.activeModel)
        SettingsStore.save(neu)
        if (neu.xenoCantoApiKey != geladen.xenoCantoApiKey) onApiKeySaved(neu.xenoCantoApiKey)
        onSettingsChanged()
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.width(960.dp).height(720.dp).onPreviewKeyEvent { k ->
                if (k.key == Key.Escape && k.type == KeyEventType.KeyUp) { onDismiss(); true } else false
            },
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp
        ) {
            Row(Modifier.fillMaxSize()) {
                // Navigation
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(210.dp).fillMaxHeight()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Einstellungen", style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 16.dp)
                        )
                        for (b in EinstellungsBereich.entries) {
                            NavigationDrawerItem(
                                label = { Text(b.titel) },
                                icon = { Icon(b.icon, null, Modifier.size(20.dp)) },
                                selected = bereich == b,
                                onClick = { bereich = b },
                                modifier = Modifier.height(44.dp)
                            )
                        }
                    }
                }
                // Inhalt
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Text(
                        bereich.titel, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 28.dp, top = 24.dp, end = 28.dp, bottom = 8.dp)
                    )
                    key(bereich) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                .padding(horizontal = 28.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (bereich) {
                                EinstellungsBereich.ALLGEMEIN -> BereichAllgemein(e)
                                EinstellungsBereich.ERKENNUNG -> BereichErkennung(
                                    e,
                                    modelsConfig.models.firstOrNull { it.filename == modelsConfig.activeModel }
                                        ?.let { ch.etasystems.amsel.ui.compare.modellBezeichnung(it, modelsConfig.models) } ?: modelsConfig.activeModel,
                                    onModelleVerwalten = { showModelDialog = true }
                                )
                                EinstellungsBereich.GRAFIKKARTE -> BereichGrafikkarte(e, gpuZustand, gpuPrueftGerade) {
                                    gpuPrueftGerade = true
                                    scope.launch {
                                        // Probe mit den Werten im Dialog, unabhaengig vom laufenden Klassifikator
                                        val fehler = withContext(Dispatchers.IO) {
                                            val probe = OnnxBirdNetV3(inferenzWunsch = InferenzWunsch(true, e.gpuOrdner.trim().trim('"')))
                                            try { probe.pruefen() } finally { probe.close() }
                                        }
                                        gpuZustand = GpuInferenz.zustand + (fehler?.let { " - $it" } ?: "")
                                        gpuPrueftGerade = false
                                    }
                                }
                                EinstellungsBereich.SONOGRAMM -> BereichSonogramm(e)
                                EinstellungsBereich.EXPORT -> TabExport(
                                    freqMinKHz = e.freqMin, onFreqMinChanged = { e.freqMin = it },
                                    freqMaxKHz = e.freqMax, onFreqMaxChanged = { e.freqMax = it },
                                    freqStepKHz = e.freqSchritt, onFreqStepChanged = { e.freqSchritt = it },
                                    maxFreqKHz = e.maxFreq, onMaxFreqChanged = { e.maxFreq = it },
                                    secPerCm = e.sekProCm, onSecPerCmChanged = { e.sekProCm = it },
                                    cmPerHalfSec = e.cmProHalbeSek, onCmPerHalfSecChanged = { e.cmProHalbeSek = it },
                                    rowLengthCm = e.zeileCm, onRowLengthChanged = { e.zeileCm = it },
                                    reportSortOrder = e.berichtSortierung, onReportSortOrderChanged = { e.berichtSortierung = it }
                                )
                                EinstellungsBereich.REFERENZEN -> {
                                    BereichReferenzenKopf(e, efficientNetDa)
                                    TabDatenbank(
                                        referenceSpeciesCount = referenceSpeciesCount,
                                        referenceRecordingCount = referenceRecordingCount,
                                        downloadProgress = downloadProgress,
                                        onStartDownload = onStartDownload,
                                        onCancelDownload = onCancelDownload,
                                        isRescanning = isRescanning,
                                        rescanResult = rescanResult,
                                        onRescan = {
                                            isRescanning = true
                                            rescanResult = ""
                                            scope.launch {
                                                onRescanReferences()
                                                isRescanning = false
                                                rescanResult = "$referenceSpeciesCount Arten, $referenceRecordingCount Referenzen"
                                            }
                                        },
                                        activeRegionSet = e.artenset,
                                        isDownloadingAudio = isDownloadingAudio,
                                        audioDownloadCurrent = audioDownloadCurrent,
                                        audioDownloadTotal = audioDownloadTotal,
                                        audioDownloadSpecies = audioDownloadSpecies,
                                        audioDownloadResult = audioDownloadResult,
                                        audioExistingCount = audioExistingCount,
                                        audioTotalCount = audioTotalCount,
                                        onStartAudioBatchDownload = {
                                            isDownloadingAudio = true
                                            audioDownloadResult = ""
                                            onStartAudioBatchDownload(
                                                { current, total, species ->
                                                    audioDownloadCurrent = current
                                                    audioDownloadTotal = total
                                                    audioDownloadSpecies = species
                                                },
                                                { result ->
                                                    isDownloadingAudio = false
                                                    audioDownloadResult = result
                                                    val stats = onGetAudioStats(e.artenset)
                                                    audioExistingCount = stats.first
                                                    audioTotalCount = stats.second
                                                },
                                                {
                                                    isDownloadingAudio = false
                                                    audioDownloadResult = "Abgebrochen"
                                                }
                                            )
                                        },
                                        onCancelAudioBatchDownload = onCancelAudioBatchDownload
                                    )
                                }
                                EinstellungsBereich.ORDNER -> BereichOrdner(e)
                            }
                        }
                    }
                    // Fusszeile
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Änderungen gelten erst nach Speichern.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismiss) { Text("Abbrechen") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { speichern() }) { Text("Speichern") }
                    }
                }
            }
        }
    }
}
