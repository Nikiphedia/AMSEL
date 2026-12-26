package ch.etasystems.amsel.ui.compare

import androidx.compose.ui.geometry.Rect
import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.MatchResult
import ch.etasystems.amsel.ui.annotation.ListenSprung
import ch.etasystems.amsel.core.audio.AudioDecoder
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.core.filter.FilterConfig
import ch.etasystems.amsel.core.similarity.CosineSimilarityMetric
import ch.etasystems.amsel.core.similarity.DtwSimilarityMetric
import ch.etasystems.amsel.core.similarity.EmbeddingSimilarityMetric
import ch.etasystems.amsel.core.similarity.OnnxSimilarityMetric
import ch.etasystems.amsel.core.similarity.SimilarityEngine
import ch.etasystems.amsel.core.similarity.SimilarityMetric
import ch.etasystems.amsel.data.AmselProject
import ch.etasystems.amsel.data.AudioReference
import ch.etasystems.amsel.data.ComparisonAlgorithm
import ch.etasystems.amsel.data.FilterPreset
import ch.etasystems.amsel.data.ProjectMetadata
import ch.etasystems.amsel.data.ProjectStore
import ch.etasystems.amsel.data.RecordingMetadata
import ch.etasystems.amsel.data.api.XenoCantoRecordingProvider
import ch.etasystems.amsel.core.spectrogram.SpectrogramData
import ch.etasystems.amsel.core.spectrogram.MelFilterbank
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.data.reference.ReferenceDownloader
import ch.etasystems.amsel.data.reference.ReferenceLibrary
import ch.etasystems.amsel.data.reference.ReferenceLibraryFeatureProvider
import org.slf4j.LoggerFactory
import ch.etasystems.amsel.data.api.XenoCantoApi
import ch.etasystems.amsel.core.model.AuditEntry
import ch.etasystems.amsel.core.model.VolumePoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import java.io.File

data class CompareUiState(
    val audioFile: File? = null,
    val audioSegment: AudioSegment? = null,
    val pcmCache: ch.etasystems.amsel.core.audio.PcmCacheFile? = null,  // Random-Access Cache fuer grosse Dateien

    // Spektrogramme
    val overviewSpectrogramData: SpectrogramData? = null,
    val originalOverviewData: SpectrogramData? = null,
    val zoomedSpectrogramData: SpectrogramData? = null,
    val originalZoomedData: SpectrogramData? = null,

    // Zeitnavigation
    val viewStartSec: Float = 0f,
    val viewEndSec: Float = 0f,
    val totalDurationSec: Float = 0f,

    // Auswahl
    val selection: Rect? = null,
    val selectionMode: Boolean = false,

    // Annotationen
    val annotations: List<Annotation> = emptyList(),
    val activeAnnotationId: String? = null,
    val editingLabelId: String? = null,
    val selectedAnnotationIds: Set<String> = emptySet(),

    // Playback
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val isLooping: Boolean = false,
    val playbackMode: PlaybackMode = PlaybackMode.MAIN,
    val isReferenceLooping: Boolean = false,
    val activeReferenceIndex: Int = -1,
    val referenceAudioDurationSec: Float = 0f,

    // Status
    val isProcessing: Boolean = false,
    val isSearching: Boolean = false,
    val isComputingZoom: Boolean = false,
    val statusText: String = "",
    val sidebarStatus: String = "",  // Fortschritt in der Seitenleiste anzeigen
    val detectedMode: String = "",
    val searchProgress: Float = 0f,

    // Filter
    val filterConfig: FilterConfig = FilterConfig(),
    val showFilterPanel: Boolean = false,

    // Export
    val lastExportFile: File? = null,
    val exportBlackAndWhite: Boolean = false,

    // API-Key + Download
    val showApiKeyDialog: Boolean = false,
    val hasApiKey: Boolean = false,
    val showDownloadDialog: Boolean = false,
    val downloadProgress: ReferenceDownloader.DownloadProgress = ReferenceDownloader.DownloadProgress(),
    val referenceSpeciesCount: Int = 0,
    val referenceRecordingCount: Int = 0,

    // Referenz-Sonogramm (ausgewaehlter Treffer)
    val selectedMatchResult: MatchResult? = null,
    val playingReferenceId: String = "",
    val downloadingReferenceId: String = "",
    // Referenz-Sync-Modus
    val isSyncMode: Boolean = false,
    val refViewOffsetSec: Float = 0f,

    // Vergleichsdatei (zweites Sonogramm)
    val compareFile: File? = null,
    val compareSpectrogramData: SpectrogramData? = null,
    val compareOriginalData: SpectrogramData? = null,

    // Palette-Version: wird bei jedem Farbwechsel erhoeht → Bitmaps invalidieren
    val paletteVersion: Int = 0,

    // Dynamik-Anzeige: einstellbarer dB-Bereich und Gamma
    val displayDbRange: Float = 10f,     // Dynamikbereich in dB (3..12, 0.5er Schritte), Default 10
    val displayGamma: Float = 1.0f,     // Gamma-Korrektur (0.3..3.0, 1.0 = linear)
    val isNormalized: Boolean = false,       // Normalisierung aktiv (Toggle)
    val normGainDb: Float = 0f,              // Angewandter Gain in dB (fuer Anzeige)
    val normReferenceMaxDb: Float = 0f,      // Eingefrorener maxValue bei Normalisierung (0 = nicht eingefroren)

    // Lautstaerke-Automation (Volume Envelope)
    val volumeEnvelope: List<VolumePoint> = emptyList(),  // Breakpoints, sortiert nach Zeit
    val volumeEnvelopeActive: Boolean = false,            // Envelope aktiv
    val playbackGainDb: Float = 0f,                       // Lautstaerke beim Abspielen, 0..+40 dB
    val selectedVolumeIndex: Int = -1,                    // Selektierter Punkt (-1 = keiner)
    val displayFreqZoom: Float = 1.0f,  // Frequenz-Zoom: 1.0 = normal, 2.0 = doppelt (halber Bereich)
    val useLogFreqAxis: Boolean = false, // Frequenzachse: false = linear (Hz), true = logarithmisch (Mel-Bins direkt)
    val fullView: Boolean = false,      // Vollansicht: nur Sonogramm, kein Overview/Timeline/Ergebnisse
    val editMode: Boolean = false,       // Edit-Modus: Annotations-Raender per Drag anpassbar

    // Grosse-Dateien-Modus: Samples werden NICHT im RAM gehalten
    val isLargeFile: Boolean = false,    // true wenn Datei > 60 Sekunden
    val audioDurationSec: Float = 0f,    // Echte Audio-Dauer (auch wenn audioSegment null)
    val audioSampleRate: Int = 0,        // Sample-Rate (auch wenn audioSegment null)
    val audioOffsetSec: Float = 0f,      // Zeitversatz: wo Audio im virtuellen Zeitfenster startet (kurze Aufnahmen)

    // Audit-Trail: Protokolliert alle Verarbeitungsschritte fuer wissenschaftliche Reproduzierbarkeit
    val auditLog: List<AuditEntry> = emptyList(),

    // Slice-Verarbeitung
    val sliceManager: ch.etasystems.amsel.core.audio.SliceManager? = null,  // null = kein Slicing
    val activeSliceIndex: Int = 0,

    // Projekt
    val projectFile: File? = null,
    val projectDir: java.io.File? = null,
    val projectDirty: Boolean = false,

    // Multi-Audio
    val loadedAudioFiles: Map<String, AudioManager.AudioFileState> = emptyMap(),
    val activeAudioFileId: String? = null,

    // Solo-Modus: Chunk in voller Breite mit Vor-/Nachlauf anzeigen
    val isSoloMode: Boolean = false,

    // Live-Scan: Hintergrund-Scan laeuft + laufende Event-Anzahl
    val isBackgroundScanning: Boolean = false,
    val scanDetectionCount: Int = 0,

    // Annotations-Statistiken pro Audio-Datei (fileId -> Pair(gesamt, verifiziert))
    val annotationStatsPerFile: Map<String, Pair<Int, Int>> = emptyMap()
) {
    val activeAnnotation: Annotation?
        get() = annotations.find { it.id == activeAnnotationId }

    val hasResults: Boolean
        get() = annotations.any { it.matchResults.isNotEmpty() }

}

/** Formatiert eine Playback-Position als m:ss.mmm (Millisekunden fuer wissenschaftliche Genauigkeit). */
fun formatPlaybackPosition(s: Float): String {
    val m = (s / 60).toInt()
    val sec = (s % 60).toInt()
    val millis = ((s - s.toInt()) * 1000).toInt().coerceIn(0, 999)
    return "$m:${sec.toString().padStart(2, '0')}.${millis.toString().padStart(3, '0')}"
}

/** Lokaler ViewModel-State: Felder die keinem Manager gehoeren. */
data class LocalState(
    val isProcessing: Boolean = false,
    val statusText: String = "",
    val sidebarStatus: String = "",
    val detectedMode: String = "",
    val isSoloMode: Boolean = false,
    val isBackgroundScanning: Boolean = false,
    val scanDetectionCount: Int = 0,
    val isSyncMode: Boolean = false,
    val refViewOffsetSec: Float = 0f,
    val referenceAudioDurationSec: Float = 0f
)

/**
 * ViewModel für den Hauptbildschirm.
 * Orchestriert Audio-Import, Playback, Filter (debounced), Annotationen, Vergleich, Export und Event-Detection.
 *
 * WICHTIG: Viewport-Navigation ist in zwei Schichten getrennt:
 * - updateViewRange(): billig, nur Koordinaten updaten → UI reagiert sofort
 * - computeZoomedSpectrogramDebounced(): teuer, FFT → 400ms Debounce
 *
 * State-Propagation via combine(): 7 Manager-StateFlows + LocalState → CompareUiState (reaktiv).
 */
class CompareViewModel {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val _localState = MutableStateFlow(LocalState())
    private val _uiState = MutableStateFlow(CompareUiState())
    val uiState: StateFlow<CompareUiState> = _uiState.asStateFlow()

    /** Was die Karte braucht: alle Annotationen (aller Dateien) und die geladenen Audiodateien. */
    data class KartenQuelle(
        val annotationen: List<Annotation> = emptyList(),
        val dateien: Map<String, File> = emptyMap(),
        val aktiveDateiId: String = "",
        val aktiveAnnotationId: String? = null
    )
    private val _kartenQuelle = MutableStateFlow(KartenQuelle())
    val kartenQuelle: StateFlow<KartenQuelle> = _kartenQuelle.asStateFlow()

    /** Filter der Erkennungsliste; gilt auch fuer das Springen (Strg+Pfeil, J/N). */
    private val _listenFilter = MutableStateFlow(ch.etasystems.amsel.ui.annotation.ListenFilter())
    val listenFilter: StateFlow<ch.etasystems.amsel.ui.annotation.ListenFilter> = _listenFilter.asStateFlow()

    fun setzeListenFilter(filter: ch.etasystems.amsel.ui.annotation.ListenFilter) { _listenFilter.value = filter }

    /**
     * Playback-Position separat vom uiState (~30 Updates/s waehrend der Wiedergabe).
     * UI liest sie nur dort, wo sie gezeichnet wird — so rekomponiert nicht der ganze Screen.
     */
    val playbackPositionSec: StateFlow<Float> get() = playbackManager.positionSec

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // Manager: Audio (Import, Decoding, Slicing, Datei-Management)
    private val audioManager = AudioManager(
        onProgressUpdate = { msg -> _localState.update { it.copy(sidebarStatus = msg) } }
    )

    // Manager: Volume Envelope
    private val volumeManager = VolumeManager(
        onStateChanged = { spectrogramManager.incrementPaletteVersion(); projectManager.markDirty() },
        onEnvelopeModified = { spectrogramManager.applyFilterDebounced(spectrogramManager.state.value.filterConfig) }
    )
    private val xenoCantoApi = XenoCantoApi()
    private val referenceLibrary = ReferenceLibrary()
    private val featureCacheProvider = ReferenceLibraryFeatureProvider(referenceLibrary)
    private val recordingProvider = XenoCantoRecordingProvider(xenoCantoApi)
    private var similarityEngine = SimilarityEngine(
        recordings = recordingProvider,
        cache = featureCacheProvider,
        metric = createMetric(SettingsStore.load().comparisonAlgorithm)
    )
    private val referenceDownloader = ReferenceDownloader(referenceLibrary, xenoCantoApi)

    // Manager: Spektrogramm (FFT, Viewport, Zoom, Filter, Display)
    private val spectrogramManager = SpectrogramManager(
        audioData = AudioDataProvider(
            audioFile = { _uiState.value.audioFile },
            audioSegment = { _uiState.value.audioSegment },
            pcmCache = { _uiState.value.pcmCache },
            volumeEnvelope = { _uiState.value.volumeEnvelope },
            // Kurve gilt immer im Export, im Sonogramm nur auf Wunsch (Einstellungen)
            volumeEnvelopeActive = { _uiState.value.volumeEnvelopeActive && SettingsStore.load().kurveImSonogramm }
        ),
        onStatusUpdate = { statusText, sidebarStatus ->
            _localState.update {
                it.copy(
                    statusText = statusText ?: it.statusText,
                    sidebarStatus = sidebarStatus ?: it.sidebarStatus
                )
            }
        },
        onProcessingChanged = { processing ->
            _localState.update { it.copy(isProcessing = processing) }
        },
        onAuditEntry = { action, details -> projectManager.addAuditEntry(action, details) },
        onDirtyChanged = { projectManager.markDirty() },
        onCompareFileImported = { file -> audioManager.setCompareFile(file) },
        onAudioSegmentNormalized = { segment ->
            audioManager.setNormalizedSegment(segment)
        }
    )

    // Manager: Annotationen (CRUD, Selektion, Labels, Edit-Mode, Rubber-Band)
    private val annotationManager = AnnotationManager(
        viewport = AnnotationViewportProvider(
            viewStartSec = { _uiState.value.viewStartSec },
            viewEndSec = { _uiState.value.viewEndSec },
            totalDurationSec = { _uiState.value.totalDurationSec },
            zoomedSpectrogramData = { _uiState.value.originalZoomedData ?: _uiState.value.zoomedSpectrogramData },
            overviewSpectrogramData = { _uiState.value.originalOverviewData ?: _uiState.value.overviewSpectrogramData }
        ),
        onDirtyChanged = { projectManager.markDirty() },
        onZoomToRange = { start, end -> spectrogramManager.zoomToRange(start, end) },
        onStatusUpdate = { msg -> _localState.update { it.copy(statusText = msg) } },
        activeAudioFileId = { audioManager.state.value.activeFileId ?: "" }
    )

    // Manager: Klassifizierung (BirdNET, Similarity, Event-Detection, Download)
    private val classificationManager = ClassificationManager(
        audioData = ClassificationAudioProvider(
            audioFile = { _uiState.value.audioFile },
            audioSegment = { _uiState.value.audioSegment },
            pcmCache = { _uiState.value.pcmCache },
            volumeEnvelope = { _uiState.value.volumeEnvelope },
            // Kurve gilt immer im Export, vor dem Scan nur auf Wunsch (Einstellungen)
            volumeEnvelopeActive = { _uiState.value.volumeEnvelopeActive && SettingsStore.load().kurveInAnalyse },
            filterConfig = { _uiState.value.filterConfig },
            maxFreqHz = { spectrogramManager.maxFreqHz },
            totalDurationSec = { _uiState.value.totalDurationSec },
            viewStartSec = { _uiState.value.viewStartSec },
            viewEndSec = { _uiState.value.viewEndSec },
            zoomedSpectrogramData = { _uiState.value.zoomedSpectrogramData },
            messwertDaten = { _uiState.value.originalZoomedData ?: _uiState.value.zoomedSpectrogramData },
            messwerteNachScan = { scanAnnotationen -> messwerteNachScan(scanAnnotationen) },
            annotations = { _uiState.value.annotations },
            activeAnnotation = { _uiState.value.activeAnnotation },
            activeAnnotationId = { _uiState.value.activeAnnotationId },
            sliceManager = { _uiState.value.sliceManager },
            audioSampleRate = { _uiState.value.audioSampleRate },
            activeAudioFileId = { audioManager.state.value.activeFileId ?: "" },
            kanaele = { audioManager.state.value.activeFile?.kanaele ?: 1 },
            gestoerteKanaele = { audioManager.state.value.activeFile?.gestoerteKanaele ?: emptyList() },
            aufnahmeBeginn = { audioManager.state.value.activeFileId?.let { aufnahmeBeginnJeDatei()[it] } },
            scanQuelle = { id ->
                audioManager.state.value.loadedFiles[id]?.let { f ->
                    ScanQuelle(
                        dateiId = f.fileId,
                        audioFile = f.audioFile,
                        audioSegment = f.audioSegment,
                        pcmCache = f.pcmCache,
                        dauerSek = f.durationSec,
                        sliceManager = f.sliceManager,
                        kanaele = f.kanaele,
                        gestoerteKanaele = f.gestoerteKanaele,
                        aufnahmeBeginn = aufnahmeBeginnJeDatei()[id]
                    )
                }
            }
        ),
        annotationManager = annotationManager,
        xenoCantoApi = xenoCantoApi,
        referenceLibrary = referenceLibrary,
        referenceDownloader = referenceDownloader,
        similarityEngine = similarityEngine,
        onStatusUpdate = { statusText, sidebarStatus ->
            _localState.update {
                it.copy(
                    statusText = statusText ?: it.statusText,
                    sidebarStatus = sidebarStatus ?: it.sidebarStatus
                )
            }
        },
        onProcessingChanged = { processing ->
            _localState.update { it.copy(isProcessing = processing) }
        },
        onAuditEntry = { action, details -> projectManager.addAuditEntry(action, details) },
        onDirtyChanged = { projectManager.markDirty() },
        onZoomToRange = { start, end -> spectrogramManager.zoomToRange(start, end) }
    )

    /** Stand des Schalters "Kurve im Sonogramm" beim letzten reloadSettings */
    private var kurveImSonogrammStand = SettingsStore.load().kurveImSonogramm

    /** Zuletzt vom PlaybackManager gesetzte Meldung der Seitenleiste */
    @Volatile
    private var letzterWiedergabeStatus = ""

    // Manager: Playback (Play/Pause/Stop, Position, Referenz-Audio)
    private val playbackManager = PlaybackManager(
        onStatusUpdate = { msg ->
            // Leer raeumt nur die eigene Meldung ("Lade Abschnitt..."), nicht die eines Scans oder Imports.
            // Vorher blieb "Lade Abschnitt..." nach dem Abspielen in der Seitenleiste stehen.
            val vorher = letzterWiedergabeStatus
            letzterWiedergabeStatus = msg
            _localState.update {
                when {
                    msg.isNotBlank() -> it.copy(sidebarStatus = msg)
                    it.sidebarStatus == vorher -> it.copy(sidebarStatus = "")
                    else -> it
                }
            }
        },
        onViewportFollow = { newStart, newEnd ->
            // Koordinaten + debounced Neuberechnung, damit das Bild zur neuen Zeitachse passt
            spectrogramManager.updateViewRange(newStart, newEnd)
        },
        onPlaybackStopped = { viewportChanged ->
            if (viewportChanged) spectrogramManager.commitViewRange()
        }
    ).also { manager ->
        // Sync-Viewport-Provider fuer Referenz-Loop mit korrektem Offset (AP-75)
        manager.syncViewportProvider = {
            val state = _uiState.value
            if (state.isSyncMode && state.referenceAudioDurationSec > 0f) {
                Pair(state.refViewOffsetSec, state.viewEndSec - state.viewStartSec)
            } else null
        }
    }

    // Manager: Projekt (Load/Save/AutoSave, Audit-Trail, Export-State)
    private val projectManager = ProjectManager(
        onStatusUpdate = { msg -> _localState.update { it.copy(statusText = msg) } }
    )

    // Manager: Export (Sonogramm-PNG + Audio-WAV/MP3)
    private val exportManager = ExportManager(
        scope = scope,
        maxFreqHz = { spectrogramManager.maxFreqHz },
        onAuditEntry = { action, details -> projectManager.addAuditEntry(action, details) },
        onExportFileChanged = { file -> projectManager.setLastExportFile(file) },
        onLocalStateUpdate = { processing, statusText, sidebarStatus ->
            _localState.update {
                it.copy(
                    isProcessing = processing ?: it.isProcessing,
                    statusText = statusText ?: it.statusText,
                    sidebarStatus = sidebarStatus ?: it.sidebarStatus
                )
            }
        }
    )

    companion object {
        private const val INITIAL_ZOOM_DURATION_SEC = 30f

        /** Erstellt die passende SimilarityMetric fuer den gewaehlten Algorithmus */
        fun createMetric(algorithm: ComparisonAlgorithm): SimilarityMetric = when (algorithm) {
            ComparisonAlgorithm.MFCC_BASIC -> CosineSimilarityMetric
            ComparisonAlgorithm.MFCC_DTW -> DtwSimilarityMetric
            ComparisonAlgorithm.ONNX_EFFICIENTNET -> OnnxSimilarityMetric
            ComparisonAlgorithm.EMBEDDING -> EmbeddingSimilarityMetric()
            ComparisonAlgorithm.BIRDNET -> EmbeddingSimilarityMetric() // Fallback-Metrik, BirdNET wird separat aufgerufen
            ComparisonAlgorithm.BIRDNET_V3 -> EmbeddingSimilarityMetric() // Fallback-Metrik, BirdNET V3 wird separat via ONNX aufgerufen
        }
    }

    init {
        // ReferenceLibrary initialisieren (Ordner-Scan oder JSON-Index laden)
        scope.launch { referenceLibrary.initialize() }

        // ================================================================
        // Reaktive State-Propagation: combine() ersetzt die 7 syncXxxState()-Bridges
        // Option A: Verschachtelte combine() (typsicher, kein Casting)
        // ================================================================
        // Viewport-Follow: laeuft die Wiedergabe aus dem sichtbaren Bereich (z.B. nach
        // S+Pfeil-Sprung, der bis Dateiende spielt), springt die Ansicht mit.
        scope.launch {
            playbackManager.positionSec.collect {
                val s = spectrogramManager.state.value
                playbackManager.checkViewportFollow(s.viewStartSec, s.viewEndSec, s.totalDurationSec)
            }
        }

        val dateiAnsichtCache = DateiAnsicht()
        scope.launch {
            combine(
                combine(volumeManager.state, audioManager.state, playbackManager.state) { v, a, p -> Triple(v, a, p) },
                combine(spectrogramManager.state, annotationManager.state) { s, an -> Pair(s, an) },
                combine(classificationManager.state, projectManager.state, _localState) { c, pr, local -> Triple(c, pr, local) }
            ) { vap, san, cpl ->
                val (volume, audio, playback) = vap
                val (spectro, annotation) = san
                val (classification, project, local) = cpl
                val dateiAnsicht = dateiAnsichtCache.berechne(annotation.annotations, audio.activeFileId, audio.loadedFiles.keys)
                CompareUiState(
                    // Audio (10 Felder)
                    audioFile = audio.audioFile,
                    audioSegment = audio.audioSegment,
                    pcmCache = audio.pcmCache,
                    compareFile = audio.compareFile,
                    isLargeFile = audio.isLargeFile,
                    audioDurationSec = audio.audioDurationSec,
                    audioSampleRate = audio.audioSampleRate,
                    audioOffsetSec = audio.audioOffsetSec,
                    sliceManager = audio.sliceManager,
                    activeSliceIndex = audio.activeSliceIndex,
                    // Volume (3 Felder)
                    volumeEnvelope = volume.volumeEnvelope,
                    volumeEnvelopeActive = volume.volumeEnvelopeActive,
                    playbackGainDb = volume.playbackGainDb,
                    selectedVolumeIndex = volume.selectedVolumeIndex,
                    // Playback (8 Felder)
                    isPlaying = playback.isPlaying,
                    isPaused = playback.isPaused,
                    isLooping = playback.isLooping,
                    playingReferenceId = playback.playingReferenceId,
                    downloadingReferenceId = playback.downloadingReferenceId,
                    playbackMode = playback.playbackMode,
                    isReferenceLooping = playback.isReferenceLooping,
                    activeReferenceIndex = playback.activeReferenceIndex,
                    referenceAudioDurationSec = local.referenceAudioDurationSec,
                    // Spektrogramm (21 Felder)
                    overviewSpectrogramData = spectro.overviewSpectrogramData,
                    originalOverviewData = spectro.originalOverviewData,
                    zoomedSpectrogramData = spectro.zoomedSpectrogramData,
                    originalZoomedData = spectro.originalZoomedData,
                    compareSpectrogramData = spectro.compareSpectrogramData,
                    compareOriginalData = spectro.compareOriginalData,
                    isComputingZoom = spectro.isComputingZoom,
                    paletteVersion = spectro.paletteVersion,
                    viewStartSec = spectro.viewStartSec,
                    viewEndSec = spectro.viewEndSec,
                    totalDurationSec = spectro.totalDurationSec,
                    displayFreqZoom = spectro.displayFreqZoom,
                    useLogFreqAxis = spectro.useLogFreqAxis,
                    fullView = spectro.fullView,
                    filterConfig = spectro.filterConfig,
                    showFilterPanel = spectro.showFilterPanel,
                    displayDbRange = spectro.displayDbRange,
                    displayGamma = spectro.displayGamma,
                    isNormalized = spectro.isNormalized,
                    normGainDb = spectro.normGainDb,
                    normReferenceMaxDb = spectro.normReferenceMaxDb,
                    // Annotation (8 Felder) — nur Annotations der aktiven Audio-Datei anzeigen
                    // Nur neu gerechnet, wenn sich Annotationen oder Dateien aendern (DateiAnsicht)
                    annotations = dateiAnsicht.annotationen,
                    annotationStatsPerFile = dateiAnsicht.zaehler,
                    activeAnnotationId = annotation.activeAnnotationId,
                    editingLabelId = annotation.editingLabelId,
                    selectedAnnotationIds = annotation.selectedAnnotationIds,
                    selection = annotation.selection,
                    selectionMode = annotation.selectionMode,
                    editMode = annotation.editMode,
                    selectedMatchResult = annotation.selectedMatchResult,
                    // Klassifizierung (9 Felder)
                    isSearching = classification.isSearching,
                    searchProgress = classification.searchProgress,
                    showApiKeyDialog = classification.showApiKeyDialog,
                    hasApiKey = classification.hasApiKey,
                    showDownloadDialog = classification.showDownloadDialog,
                    downloadProgress = classification.downloadProgress,
                    referenceSpeciesCount = classification.referenceSpeciesCount,
                    referenceRecordingCount = classification.referenceRecordingCount,
                    // Projekt (6 Felder)
                    projectFile = project.projectFile,
                    projectDir = project.projectDir,
                    projectDirty = project.projectDirty,
                    auditLog = project.auditLog,
                    lastExportFile = project.lastExportFile,
                    exportBlackAndWhite = project.exportBlackAndWhite,
                    // Multi-Audio (2 Felder)
                    loadedAudioFiles = audio.loadedFiles,
                    activeAudioFileId = audio.activeFileId,
                    // Lokal (9 Felder)
                    isProcessing = local.isProcessing,
                    statusText = local.statusText,
                    sidebarStatus = local.sidebarStatus,
                    detectedMode = local.detectedMode,
                    isSoloMode = local.isSoloMode,
                    isBackgroundScanning = local.isBackgroundScanning,
                    scanDetectionCount = local.scanDetectionCount,
                    isSyncMode = local.isSyncMode,          // NEU
                    refViewOffsetSec = local.refViewOffsetSec  // NEU
                )
            }.collect { _uiState.value = it }
        }

        // Karte: alle Annotationen aller geladenen Dateien (uiState zeigt nur die der aktiven Datei)
        scope.launch {
            combine(annotationManager.state, audioManager.state) { an, au ->
                KartenQuelle(
                    annotationen = an.annotations,
                    dateien = au.loadedFiles.mapValues { it.value.audioFile },
                    aktiveDateiId = au.activeFileId.orEmpty(),
                    aktiveAnnotationId = an.activeAnnotationId
                )
            }.collect { _kartenQuelle.value = it }
        }

        // Live-Scan Flows → LocalState (separate Flows, nicht in ClassificationManager.State)
        scope.launch {
            classificationManager.isBackgroundScanning.collect { scanning ->
                _localState.update { it.copy(isBackgroundScanning = scanning) }
            }
        }
        scope.launch {
            classificationManager.scanDetectionCount.collect { count ->
                _localState.update { it.copy(scanDetectionCount = count) }
            }
        }

        // Side-Effect: Zoom-Aenderung invalidiert die Rubber-Band-Selektion (Pixel-Koordinaten veraltet)
        scope.launch {
            var prevZoomedData: SpectrogramData? = null
            spectrogramManager.state.collect { sp ->
                if (prevZoomedData != null && prevZoomedData !== sp.zoomedSpectrogramData) {
                    annotationManager.clearSelection()
                }
                prevZoomedData = sp.zoomedSpectrogramData
            }
        }

        // Settings laden
        val settings = SettingsStore.load()
        spectrogramManager.maxFreqHz = settings.maxFrequencyHz.toFloat()
        if (settings.xenoCantoApiKey.isNotBlank()) {
            xenoCantoApi.apiKey = settings.xenoCantoApiKey
            classificationManager.initApiKeyState(true)
        }

        // Letztes Projekt automatisch laden (verzoegert, nur wenn nichts offen)
        if (settings.lastProjectPath.isNotBlank()) {
            val lastProject = File(settings.lastProjectPath)
            if (lastProject.exists()) {
                scope.launch {
                    delay(1000)
                    // Nur laden wenn der User in der Zwischenzeit nichts geoeffnet hat
                    if (_uiState.value.audioFile == null) {
                        _localState.update { it.copy(statusText = "Lade letztes Projekt: ${lastProject.name}...") }
                        loadProject(lastProject)
                    }
                }
            }
        }

        // Auto-Save alle 5 Minuten (still, nur wenn dirty)
        scope.launch {
            while (true) {
                delay(5 * 60 * 1000L)
                val proj = projectManager.state.value
                if (proj.projectDirty && proj.projectFile != null) {
                    autoSaveProject()
                }
            }
        }
    }

    // ====================================================================
    // Datei schliessen
    // ====================================================================

    /** Gibt die Liste aller gecachten Arten zurueck — delegiert an ClassificationManager */
    fun getReferenceSpeciesList(): List<String> = classificationManager.getReferenceSpeciesList()

    /**
     * Aufnahmen des offenen Projekts, die beim Laden nicht gefunden wurden (verschoben, Laufwerk fehlt).
     * Sie bleiben beim Speichern im Projekt, sonst gingen ihr Eintrag und ihre Metadaten verloren.
     */
    private val fehlendeAudioIds = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Aufnahme-Metadaten: in die Projektdatei oder, ohne sie, bis zum naechsten Speichern im Speicher. */
    private val aufnahmeMeta = AufnahmeMetaSpeicher()

    fun closeFile() {
        playbackManager.reset()
        // Offenes Projekt speichern bevor wir schliessen
        autoSaveProject()
        fehlendeAudioIds.clear()
        aufnahmeMeta.leeren()
        // lastProjectPath leeren
        projectManager.clearLastProjectPath()
        // Audio-State aufraumen (inkl. PCM-Cache)
        audioManager.closeAudio()
        volumeManager.reset()
        spectrogramManager.reset()
        annotationManager.reset()
        classificationManager.reset()
        projectManager.reset()
        _localState.value = LocalState()
        System.gc()  // RAM freigeben
    }

    // ====================================================================
    // Projekt — Auto-Save + Laden (Orchestrierung im ViewModel, Serialisierung im ProjectManager)
    // ====================================================================

    /**
     * Speichert den aktuellen Zustand in die Projektdatei (wenn vorhanden).
     * @param vorlage bei "Speichern unter": die bisherige Projektdatei, aus der Projekt-Metadaten und
     *   Aufnahme-Metadaten uebernommen werden (die neue Datei gibt es noch nicht oder sie ist ein anderes Projekt)
     */
    fun autoSaveProject(vorlage: File? = null) {
        val proj = projectManager.state.value
        if (proj.projectFile == null || !proj.projectDirty) return
        val state = _uiState.value
        val loadedFiles = audioManager.state.value.loadedFiles
        if (loadedFiles.isEmpty()) return

        val settings = SettingsStore.load()
        // Lesen und Schreiben als ein Schritt: sonst ueberschreibt dieser Autosave eine Metadaten-Aenderung,
        // die zwischen Lesen und Schreiben gespeichert wurde
        synchronized(ProjectStore) {
        // Bestehende Projektdatei lesen, damit recordingMeta und Projekt-Metadaten nicht verloren gehen
        val vorhanden = try {
            (vorlage ?: proj.projectFile).takeIf { it.isFile }?.let { ProjectStore.load(it) }
        } catch (_: Exception) { null }
        val existingMeta = vorhanden?.audioFiles?.associateBy { it.id } ?: emptyMap()
        val audioFileRefs = loadedFiles.map { (fileId, fileState) ->
            AudioReference(
                id = fileId,
                originalFileName = fileState.audioFile.name,
                durationSec = fileState.durationSec,
                sampleRate = fileState.sampleRate,
                sliceLengthMin = settings.sliceLengthMin,
                sliceOverlapSec = settings.sliceOverlapSec,
                recordingMeta = aufnahmeMeta.ausstehend(fileId) ?: existingMeta[fileId]?.recordingMeta,
                geladenerKanal = when {
                    fileState.kanaele <= 1 -> null
                    fileState.kanal >= 1 -> fileState.kanal
                    else -> ch.etasystems.amsel.core.audio.AudioDecoder.KANAL_MITTEL
                },
                gestoerteKanaele = fileState.gestoerteKanaele
            )
        } + vorhanden?.audioFiles.orEmpty().filter { it.id in fehlendeAudioIds && it.id !in loadedFiles }

        val project = AmselProject(
            version = 2,
            metadata = projectManager.metadatenFuerSpeichern(vorhanden, settings),
            audioFiles = audioFileRefs,
            annotations = annotationManager.state.value.annotations,  // ALLE Annotations (nicht gefiltert)
            volumeEnvelope = state.volumeEnvelope,
            volumeEnvelopeActive = state.volumeEnvelopeActive,
            filterPreset = if (state.filterConfig != FilterConfig()) FilterPreset.fromFilterConfig("project", state.filterConfig) else null,
            auditLog = proj.auditLog,
            displayDbRange = state.displayDbRange,
            displayGamma = state.displayGamma,
            isNormalized = state.isNormalized,
            normGainDb = state.normGainDb
        )
        projectManager.serializeProject(project)
        // Geschrieben: ausstehende Metadaten der gespeicherten Dateien stehen jetzt in der Projektdatei
        if (!projectManager.state.value.projectDirty) {
            aufnahmeMeta.gespeichert(audioFileRefs)
        }
        }
    }

    /**
     * Manuell Projekt speichern (fuer kurze Dateien ohne Auto-Projekt).
     * @param chosenFile wenn null, wird automatisch neben Audio-Datei gespeichert
     */
    fun saveProjectManual(chosenFile: File? = null) {
        val state = _uiState.value
        val audioFile = state.audioFile ?: run {
            _localState.update { it.copy(statusText = "Kein Audio -- zuerst Datei importieren") }
            return
        }
        val bisher = projectManager.state.value.projectFile
        val pf = projectManager.prepareManualSave(chosenFile, audioFile) ?: return
        autoSaveProject(vorlage = bisher?.takeIf { it.absoluteFile != pf.absoluteFile })
        _localState.update { it.copy(statusText = "Projekt gespeichert: ${pf.name}") }
    }

    /** Erstellt ein neues Projekt in einem dedizierten Ordner (Delegation an ProjectManager). */
    fun createNewProject(projectDir: File, projectName: String, metadata: ProjectMetadata) {
        projectManager.createProject(projectDir, projectName, metadata)
    }

    /** Laedt ein AMSEL-Projekt aus einer .amsel.json Datei. */
    fun loadProject(projectFile: File) {
        scope.launch { loadProjectSuspend(projectFile) }
    }

    private suspend fun loadProjectSuspend(projectFile: File) {
            try {
                val project = projectManager.deserializeProject(projectFile) ?: return

                // Alle Audio-Dateien laden
                val audioRefs = project.audioFiles
                if (audioRefs.isEmpty()) {
                    _localState.update { it.copy(statusText = "Projekt hat keine Audio-Dateien") }
                    return
                }

                playbackManager.stopPlayback()

                // Ist schon etwas offen: erst schliessen (speichert ein offenes Projekt). Sonst blieben
                // dessen Aufnahmen geladen, seine Aenderungen gingen verloren und der naechste Autosave
                // schriebe fremde Aufnahmen in dieses Projekt (wie stapelLaden)
                val offen = audioManager.state.value.loadedFiles.isNotEmpty() || projectManager.state.value.projectFile != null
                if (offen) withContext(Dispatchers.Main) { closeFile() }

                for ((index, audioRef) in audioRefs.withIndex()) {
                    // Audio-Datei suchen: neben Projekt, dann in audio/ Unterordner
                    val beside = File(projectFile.parentFile, audioRef.originalFileName)
                    val inSubdir = File(projectFile.parentFile, "audio/${audioRef.originalFileName}")
                    val resolved = when {
                        beside.exists() -> beside
                        inSubdir.exists() -> inSubdir
                        else -> {
                            System.err.println("[ViewModel] Audio nicht gefunden: ${audioRef.originalFileName}")
                            fehlendeAudioIds += audioRef.id
                            continue
                        }
                    }
                    importAudioSuspend(
                        resolved, fileId = audioRef.id, kanal = audioRef.geladenerKanal,
                        projektAnlegen = false, gestoertBekannt = audioRef.gestoerteKanaele
                    )
                }

                // Volume wiederherstellen
                volumeManager.restoreFromProject(project.volumeEnvelope, project.volumeEnvelopeActive)

                // Filter/Display wiederherstellen
                val restoredFilter = project.filterPreset?.toFilterConfig() ?: FilterConfig()
                spectrogramManager.restoreFromProject(
                    filterConfig = restoredFilter,
                    displayDbRange = project.displayDbRange,
                    displayGamma = project.displayGamma,
                    isNormalized = project.isNormalized,
                    normGainDb = project.normGainDb
                )

                // Annotations wiederherstellen (mit audioFileId aus Projekt)
                annotationManager.restoreFromProject(project.annotations)

                // Projekt-State setzen
                projectManager.setProjectLoaded(projectFile, project.auditLog)
                if (fehlendeAudioIds.isNotEmpty()) {
                    val namen = audioRefs.filter { it.id in fehlendeAudioIds }.joinToString(", ") { it.originalFileName }
                    _localState.update { it.copy(statusText = "Nicht gefunden (bleibt im Projekt): $namen") }
                }
            } catch (e: Exception) {
                _localState.update { it.copy(statusText = "Projekt-Fehler: ${e.message}") }
            }
    }

    // ====================================================================
    // Slice-Navigation
    // ====================================================================

    /** Wechselt zum angegebenen Slice und aktualisiert Viewport. */
    fun selectSlice(sliceIndex: Int) {
        val range = audioManager.selectSlice(sliceIndex) ?: return
        spectrogramManager.updateViewRange(range.first, range.second)
    }

    /** Naechster Slice. */
    fun nextSlice() {
        val range = audioManager.nextSlice() ?: return
        spectrogramManager.updateViewRange(range.first, range.second)
    }

    /** Vorheriger Slice. */
    fun previousSlice() {
        val range = audioManager.previousSlice() ?: return
        spectrogramManager.updateViewRange(range.first, range.second)
    }

    // ====================================================================
    // Multi-Audio Datei-Verwaltung
    // ====================================================================

    /** Wechselt zur angegebenen Audio-Datei und berechnet Spektrogramm neu. */
    fun switchAudioFile(fileId: String, danach: (() -> Unit)? = null) {
        // Wechsel auch waehrend eines Scans: der Scan haelt seine Datei beim Start fest (ScanQuelle).
        // Vorher war der Wechsel dann gesperrt, Klicks auf andere Dateien schienen wirkungslos.
        val fileState = audioManager.switchActiveFile(fileId) ?: return
        playbackManager.stopPlayback()
        scope.launch {
            _localState.update { it.copy(isProcessing = true, sidebarStatus = "Wechsle Datei...") }
            try {
                val maxFreqHz = spectrogramManager.maxFreqHz
                val segment = fileState.audioSegment
                val pcmCache = fileState.pcmCache
                val switchSettings = SettingsStore.load()

                if (segment != null) {
                    val overview = ch.etasystems.amsel.core.spectrogram.ChunkedSpectrogram
                        .computeOverview(segment, targetFrames = 4000, maxFreqHz = maxFreqHz)
                    val end = fileState.sliceManager?.slices?.firstOrNull()?.endSec
                        ?: fileState.durationSec.coerceAtMost(INITIAL_ZOOM_DURATION_SEC)
                    val zoomedData = ch.etasystems.amsel.core.spectrogram.ChunkedSpectrogram
                        .computeRegion(
                            segment, 0f, end, maxFreqHz,
                            switchSettings.specWindowType, switchSettings.specFftSize, switchSettings.specHopFraction
                        )
                    spectrogramManager.setInitialSpectrograms(
                        overviewData = overview.spectrogramData,
                        zoomedData = zoomedData,
                        totalDurationSec = fileState.durationSec,
                        initialViewEnd = end
                    )
                } else if (pcmCache != null) {
                    // Blockweise wie beim Import: die ganze Datei auf einmal (1 h bei 48 kHz ~1.4 GB)
                    // lief bei langen Aufnahmen in OutOfMemory, "Wechsle Datei..." blieb stehen
                    val overview = ch.etasystems.amsel.core.spectrogram.ChunkedSpectrogram
                        .computeOverview(pcmCache, targetFrames = 4000, maxFreqHz = maxFreqHz)
                    val end = fileState.sliceManager?.slices?.firstOrNull()?.endSec
                        ?: fileState.durationSec.coerceAtMost(INITIAL_ZOOM_DURATION_SEC)
                    val zoomedSeg = pcmCache.readRange(0f, end)
                    val spec = ch.etasystems.amsel.core.spectrogram.MelSpectrogram.auto(
                        zoomedSeg.sampleRate, maxFreqHz,
                        switchSettings.specWindowType, switchSettings.specFftSize, switchSettings.specHopFraction
                    )
                    val zoomedData = spec.compute(zoomedSeg.samples)
                    spectrogramManager.setInitialSpectrograms(
                        overviewData = overview.spectrogramData,
                        zoomedData = zoomedData,
                        totalDurationSec = fileState.durationSec,
                        initialViewEnd = end
                    )
                }

                _localState.update {
                    it.copy(
                        isProcessing = false,
                        statusText = "${fileState.audioFile.name} — ${fileState.durationSec.format(1)}s",
                        sidebarStatus = ""
                    )
                }
                // z.B. von der Karte: erst nach dem Wechsel auf die Annotation zoomen
                danach?.invoke()
            } catch (e: Exception) {
                _localState.update {
                    it.copy(isProcessing = false, statusText = "Fehler: ${e.message}")
                }
            }
        }
    }

    /**
     * Fuer die Karte: Anfang (Ortszeit -> Zeitpunkt) und Position jeder Datei aus den
     * Aufnahme-Metadaten (Projekt und noch nicht gespeicherte).
     */
    suspend fun kartenDateiOrte(): Map<String, ch.etasystems.amsel.core.karte.DateiOrt> = withContext(Dispatchers.IO) {
        loadAudioReferencesMap().values.associate { ref ->
            val m = ref.recordingMeta
            val start = try {
                if (m == null || m.date.isBlank() || m.time.isBlank()) null
                else java.time.LocalDate.parse(m.date.trim())
                    .atTime(java.time.LocalTime.parse(m.time.trim().let { if (it.length == 5) "$it:00" else it }))
                    .atZone(java.time.ZoneId.systemDefault()).toInstant()
            } catch (_: Exception) { null }
            val geo = m?.takeIf { it.latitude != 0.0 && it.longitude != 0.0 }
                ?.let { ch.etasystems.amsel.core.karte.Geo(it.latitude, it.longitude) }
            ref.id to ch.etasystems.amsel.core.karte.DateiOrt(start, geo)
        }
    }

    /**
     * Von der Karte: Annotation waehlen und im Sonogramm dorthin zoomen (mit Vor-/Nachlauf aus
     * den Einstellungen). Gehoert sie zu einer anderen Datei, wird diese zuerst geladen.
     */
    /**
     * Erkennungen fuer den Listenabgleich: die der aktiven Aufnahme ([nurAktiveDatei]) oder aller
     * Aufnahmen des Projekts. Direkt aus dem AnnotationManager (aktueller Status).
     */
    fun erkennungenFuerAbgleich(nurAktiveDatei: Boolean): List<Annotation> {
        val alle = annotationManager.state.value.annotations
        if (!nurAktiveDatei) return alle
        val aktiv = audioManager.state.value.activeFileId.orEmpty()
        return alle.filter { it.audioFileId == aktiv || it.audioFileId.isEmpty() }
    }

    fun zeigeAnnotation(annotationId: String) {
        val ann = annotationManager.state.value.annotations.find { it.id == annotationId } ?: return
        val zeigen = {
            val s = SettingsStore.load()
            selectAnnotation(ann.id)
            zoomToRange((ann.startTimeSec - s.eventPrerollSec).coerceAtLeast(0f), ann.endTimeSec + s.eventPostrollSec)
        }
        val aktiv = audioManager.state.value.activeFileId
        if (ann.audioFileId.isNotEmpty() && ann.audioFileId != aktiv &&
            audioManager.state.value.loadedFiles.containsKey(ann.audioFileId)
        ) {
            switchAudioFile(ann.audioFileId, zeigen)
        } else zeigen()
    }

    /** Entfernt eine Audio-Datei aus dem Projekt. */
    fun removeAudioFile(fileId: String) {
        if (classificationManager.scanLaeuft()) {
            _localState.update { it.copy(statusText = "Scan läuft: Datei erst nach dem Scan entfernen") }
            return
        }
        audioManager.removeFile(fileId)
        // Falls noch Dateien uebrig: Spektrogramm der neuen aktiven Datei laden
        val newActive = audioManager.state.value.activeFile
        if (newActive != null) {
            switchAudioFile(newActive.fileId)
        }
    }

    /**
     * Fuehrt einen Import-Plan aus ([ch.etasystems.amsel.core.importer.ImportRegister]): die
     * Schritte laufen der Reihe nach, damit z.B. eine Tabelle erst gelesen wird, wenn ihre
     * Aufnahmen geladen sind. Ein Fehler in einem Schritt beendet den Import mit Meldung.
     */
    fun importiere(plan: ch.etasystems.amsel.core.importer.ImportPlan) {
        playbackManager.stopPlayback()
        scope.launch { importiereSuspend(plan) }
    }

    /** Wie [importiere], kehrt aber erst zurueck, wenn alle Schritte ausgefuehrt sind. @return false bei Fehler */
    private suspend fun importiereSuspend(plan: ch.etasystems.amsel.core.importer.ImportPlan): Boolean {
        run {
            var aktuell = ""
            try {
                for (schritt in plan.schritte) {
                    aktuell = schritt.datei.name
                    when (schritt) {
                        is ch.etasystems.amsel.core.importer.ImportSchritt.Entpacken -> {
                            _localState.update { it.copy(isProcessing = true, sidebarStatus = "Entpacke ${schritt.datei.name}...") }
                            withContext(Dispatchers.IO) {
                                ch.etasystems.amsel.core.importer.ZipEntpacker.entpacke(schritt.datei, schritt.ziel)
                            }
                            _localState.update { it.copy(isProcessing = false, sidebarStatus = "") }
                        }
                        is ch.etasystems.amsel.core.importer.ImportSchritt.ProjektOeffnen -> loadProjectSuspend(schritt.datei)
                        is ch.etasystems.amsel.core.importer.ImportSchritt.AudioLaden -> {
                            val geladen = audioManager.state.value.loadedFiles.values
                            // Schon geladen (z.B. ueber das Projekt der ersten Datei): nicht doppelt
                            if (geladen.any { it.audioFile.absoluteFile == schritt.datei.absoluteFile }) continue
                            // Liegt neben der ersten Datei schon ihr Projekt, wird es geoeffnet (wie importAudio)
                            val vorhanden = if (geladen.isEmpty()) projectManager.vorhandenesProjektFuer(schritt.datei) else null
                            if (vorhanden != null) loadProjectSuspend(vorhanden) else importAudioSuspend(schritt.datei)
                        }
                        is ch.etasystems.amsel.core.importer.ImportSchritt.BildLaden -> importSonogramImage(schritt.datei)
                        is ch.etasystems.amsel.core.importer.ImportSchritt.RavenTabelle ->
                            withContext(Dispatchers.IO) { importRavenSuspend(schritt.datei) }
                        is ch.etasystems.amsel.core.importer.ImportSchritt.GpxTrack ->
                            withContext(Dispatchers.IO) { importGpxSuspend(schritt.datei) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Import fehlgeschlagen bei {}", aktuell, e)
                _localState.update {
                    it.copy(isProcessing = false, sidebarStatus = "", statusText = "Import (${plan.modul}): Fehler bei $aktuell: ${e.message}")
                }
                return false
            }
        }
        return true
    }

    // ====================================================================
    // Stapelverarbeitung: Bausteine, die der Stapel der Reihe nach aufruft
    // ====================================================================

    /** Stapel: offenes Projekt speichern und schliessen, dann [plan] laden. @return false bei Fehler */
    suspend fun stapelLaden(plan: ch.etasystems.amsel.core.importer.ImportPlan): Boolean {
        withContext(Dispatchers.Main) { closeFile() }
        return importiereSuspend(plan)
    }

    // ====================================================================
    // Signal-Tab (Oszilloskop und Spektrum)
    // ====================================================================

    /**
     * Zeitbereich fuer den Signal-Tab: die Auswahl im Sonogramm (mit ihrem Frequenzband), sonst die
     * aktive Markierung, sonst die Ansicht. Frequenzen wie beim Markieren (Mel-Abbildung der Zoom-Ansicht).
     */
    fun signalBereich(state: CompareUiState): ch.etasystems.amsel.ui.signal.SignalBereich? {
        if (state.totalDurationSec <= 0f) return null
        // Neu laden, wenn Aufnahme, Kanal (neuer Cache) oder Filter der Bearbeitung wechseln
        val quelle = state.pcmCache ?: state.audioSegment
        val kennung = "${state.activeAudioFileId}|${System.identityHashCode(quelle)}|${state.filterConfig.hashCode()}"
        val rate = state.pcmCache?.sampleRate ?: state.audioSegment?.sampleRate ?: 0
        return signalBereichOhneKennung(state)?.copy(kennung = kennung, rate = rate)
    }

    private fun signalBereichOhneKennung(state: CompareUiState): ch.etasystems.amsel.ui.signal.SignalBereich? {
        val sel = state.selection
        val daten = state.zoomedSpectrogramData
        if (sel != null && daten != null && state.viewEndSec > state.viewStartSec) {
            val dauer = state.viewEndSec - state.viewStartSec
            val melMin = MelFilterbank.hzToMel(daten.fMin); val melMax = MelFilterbank.hzToMel(daten.fMax)
            val oben = MelFilterbank.melToHz(melMax - sel.top * (melMax - melMin))
            val unten = MelFilterbank.melToHz(melMax - sel.bottom * (melMax - melMin))
            return ch.etasystems.amsel.ui.signal.SignalBereich(
                state.viewStartSec + sel.left * dauer, state.viewStartSec + sel.right * dauer,
                unten.coerceAtLeast(daten.fMin), oben.coerceAtMost(daten.fMax), "Auswahl"
            )
        }
        state.activeAnnotation?.let { a ->
            return ch.etasystems.amsel.ui.signal.SignalBereich(a.startTimeSec, a.endTimeSec, a.lowFreqHz, a.highFreqHz, "Markierung ${a.label}")
        }
        return ch.etasystems.amsel.ui.signal.SignalBereich(state.viewStartSec, state.viewEndSec, null, null, "Ansicht")
    }

    /**
     * Samples fuer den Signal-Tab (geladener Kanal). [mitBearbeitung]: Filter der Bearbeitung anwenden,
     * wie beim Abhoeren und im Sonogramm.
     */
    suspend fun signalSamples(startSec: Float, endSec: Float, mitBearbeitung: Boolean): AudioSegment? = withContext(Dispatchers.IO) {
        val state = _uiState.value
        val a = startSec.coerceAtLeast(0f); val b = endSec.coerceAtMost(state.totalDurationSec)
        if (b <= a) return@withContext null
        val seg = state.pcmCache?.readRange(a, b) ?: state.audioSegment?.subRangeSec(a, b) ?: return@withContext null
        if (!mitBearbeitung) return@withContext seg
        AudioSegment(ch.etasystems.amsel.core.audio.FilteredAudio.apply(AudioSegment(seg.samples.clone(), seg.sampleRate), state.filterConfig, spectrogramManager.maxFreqHz), seg.sampleRate)
    }

    // ====================================================================
    // Artenuebersicht (eigenes Fenster, liest und schreibt Projektdateien)
    // ====================================================================

    /** Projektdatei, die im Hauptfenster offen ist (absolut), oder null. */
    fun uebersichtOffenesProjekt(): File? = projectManager.state.value.projectFile?.absoluteFile

    /** Vor dem Einlesen: offenes Projekt speichern, damit die Datei den Stand des Fensters hat. */
    fun uebersichtSpeichern() {
        if (projectManager.state.value.projectFile != null && projectManager.state.value.projectDirty) saveProjectManual()
    }

    /** Status des Art-Kandidaten im offenen Projekt setzen ([ziele]: Annotation-ID -> Kandidat). */
    fun uebersichtStatus(ziele: Map<String, String>, neu: ch.etasystems.amsel.core.uebersicht.ArtStatus) {
        for ((id, art) in ziele) when (neu) {
            ch.etasystems.amsel.core.uebersicht.ArtStatus.BESTAETIGT -> annotationManager.verifyCandidateInAnnotation(id, art)
            ch.etasystems.amsel.core.uebersicht.ArtStatus.VERWORFEN -> annotationManager.rejectCandidateInAnnotation(id, art)
            ch.etasystems.amsel.core.uebersicht.ArtStatus.UNKLAR -> annotationManager.uncertainCandidateInAnnotation(id, art)
            ch.etasystems.amsel.core.uebersicht.ArtStatus.OFFEN -> annotationManager.resetCandidateInAnnotation(id, art)
        }
    }

    /**
     * Erkennung im Hauptfenster zeigen; ist ihr Projekt nicht offen, wird es geladen
     * (das offene wird vorher gespeichert). @return false, wenn das Projekt nicht ladbar ist
     */
    suspend fun uebersichtZeige(projekt: File, annotationId: String): Boolean {
        if (uebersichtOffenesProjekt() != projekt.absoluteFile) {
            val plan = withContext(Dispatchers.IO) { ch.etasystems.amsel.core.importer.ImportRegister.plane(projekt) } ?: return false
            if (!stapelLaden(plan)) return false
        }
        withContext(Dispatchers.Main) { zeigeAnnotation(annotationId) }
        return true
    }

    /** Stapel: Tabelle (z.B. von Sitta) ins offene Projekt einlesen. @return false bei Fehler */
    suspend fun stapelTabelle(tabelle: File): Boolean {
        val plan = withContext(Dispatchers.IO) { ch.etasystems.amsel.core.importer.ImportRegister.plane(tabelle) } ?: return false
        return importiereSuspend(plan)
    }

    /** Stapel: Name der geladenen Datei, oder null. */
    fun stapelDateiName(): String? = audioManager.state.value.activeFile?.audioFile?.name

    /**
     * Stapel: [modellDatei] aktivieren (wie in der Nachfrage), jede geladene Datei ganz scannen, warten.
     * Der Scan arbeitet auf der aktiven Datei; bei mehreren (PIROL-Session mit Segmenten) wird darum
     * nacheinander jede aktiv gemacht. Vorher wurde nur die zuletzt geladene gescannt.
     * @return Namen der Dateien, die nicht gewechselt werden konnten (nicht gescannt)
     */
    /** Stand des laufenden Scans fuer Fortschrittsbalken und Restzeit; null = kein Scan. */
    val scanFortschritt: kotlinx.coroutines.flow.StateFlow<ch.etasystems.amsel.core.classifier.ScanFortschritt?>
        get() = classificationManager.scanFortschritt

    /** Laufenden Scan abbrechen; bereits gefundene Erkennungen bleiben. */
    fun scanAbbrechen() = classificationManager.scanAbbrechen()

    /**
     * Stapel: alle geladenen Dateien mit [modellDatei] scannen.
     * @return Ausgang je Datei (Name) und nicht gescannte Dateien (Wechsel gescheitert)
     */
    suspend fun stapelScan(modellDatei: String, auchAeltereScans: Boolean): StapelScanErgebnis {
        val s = SettingsStore.load()
        if (s.activeModelFilename != modellDatei) SettingsStore.save(s.copy(activeModelFilename = modellDatei))
        val dateien = audioManager.state.value.loadedFiles
        if (dateien.size <= 1) {
            val name = audioManager.state.value.activeFile?.audioFile?.name ?: ""
            return StapelScanErgebnis(listOf(name to classificationManager.scanUndWarten(auchAeltereScans)), emptyList())
        }
        val ausgelassen = ArrayList<String>()
        val ausgaenge = ArrayList<Pair<String, ScanAusgang>>()
        for ((id, datei) in dateien) {
            if (audioManager.state.value.activeFile?.fileId != id) {
                val fertig = CompletableDeferred<Unit>()
                withContext(Dispatchers.Main) { switchAudioFile(id) { fertig.complete(Unit) } }
                withTimeoutOrNull(120_000) { fertig.await() }
                if (audioManager.state.value.activeFile?.fileId != id || !fertig.isCompleted) {
                    ausgelassen += datei.audioFile.name
                    continue
                }
            }
            val ausgang = classificationManager.scanUndWarten(auchAeltereScans)
            ausgaenge += datei.audioFile.name to ausgang
            // Kein Modell rechnet: die uebrigen Dateien scheitern gleich
            if (ausgang.modellFehlt) break
        }
        return StapelScanErgebnis(ausgaenge, ausgelassen)
    }

    /**
     * Stapel: Projekt neben der Aufnahme speichern; auf Wunsch Raven-Tabelle daneben
     * (`<Aufnahme>.amsel.selections.txt`, ueberschreibt keine Tabelle von PIROL oder Sitta).
     * @return geschriebene Tabelle oder null
     */
    suspend fun stapelSpeichern(ravenDaneben: Boolean): File? {
        withContext(Dispatchers.Main) {
            projectManager.markDirty()
            saveProjectManual()
        }
        if (!ravenDaneben) return null
        val audio = audioManager.state.value.activeFile?.audioFile ?: return null
        val ziel = File(audio.absoluteFile.parentFile, audio.nameWithoutExtension + ".amsel.selections.txt")
        return withContext(Dispatchers.IO) {
            try {
                val settings = SettingsStore.load()
                val audioRefMap = loadAudioReferencesMap()
                val infos = audioManager.state.value.loadedFiles.map { (id, f) ->
                    val meta = audioRefMap[id]?.recordingMeta
                    ch.etasystems.amsel.core.export.ReportExporter.AudioFileInfo(
                        fileId = id, fileName = f.audioFile.name, durationSec = f.durationSec,
                        recordingDate = meta?.date ?: "", recordingTime = meta?.time ?: "",
                        kanal = f.kanal, kanaele = f.kanaele
                    )
                }
                val config = ch.etasystems.amsel.core.export.ReportExporter.ReportConfig(
                    audioFiles = infos,
                    operatorName = settings.operatorName,
                    deviceName = settings.deviceName,
                    locationName = settings.locationName,
                    totalDurationSec = infos.sumOf { it.durationSec.toDouble() }.toFloat(),
                    annotations = annotationManager.allAnnotations(),
                    sortOrder = settings.reportSortOrder
                )
                ch.etasystems.amsel.core.export.RavenSelectionExporter.export(ziel, config, audioRefMap)
                ziel
            } catch (e: Exception) {
                logger.warn("Stapel: Raven-Tabelle nicht geschrieben: {}", e.message)
                null
            }
        }
    }

    /** Importiert mehrere Audio-Dateien sequenziell. */
    /**
     * Mehrere Audiodateien nacheinander laden (Drag & Drop). Je Datei ein eigener Start liefe parallel:
     * alle hielten sich fuer die erste Datei, aktive Datei und Spektrogramm konnten von verschiedenen
     * Dateien stammen. Liegt neben der ersten Datei ihr Projekt, wird es geoeffnet wie bei importAudio.
     */
    fun importMultipleAudioFiles(files: List<File>) {
        playbackManager.stopPlayback()
        scope.launch {
            for ((i, file) in files.withIndex()) {
                if (i == 0 && audioManager.isFirstFile()) {
                    val vorhanden = projectManager.vorhandenesProjektFuer(file)
                    if (vorhanden != null) {
                        _localState.update { it.copy(statusText = "Öffne vorhandenes Projekt: ${vorhanden.name}...") }
                        loadProjectSuspend(vorhanden)
                        continue
                    }
                }
                importAudioSuspend(file)
            }
        }
    }

    // ====================================================================
    // Audio-Import
    // ====================================================================

    /**
     * Laedt ein Sonogramm-Bild (PNG/JPG) als visuelles Spektrogramm (ohne Audio).
     * Liest PNG tEXt-Chunks fuer AMSEL-Metadaten wenn vorhanden.
     */
    fun importSonogramImage(file: File) {
        scope.launch {
            _localState.update { it.copy(isProcessing = true, sidebarStatus = "Lade Sonogramm-Bild...") }
            try {
                val image = javax.imageio.ImageIO.read(file) ?: throw Exception("Bild konnte nicht gelesen werden")
                val width = image.width
                val height = image.height

                // Bild in SpectrogramData konvertieren (Grauwert → log10-Wert)
                val nMels = height
                val nFrames = width
                val matrix = FloatArray(nMels * nFrames)
                // Alle Pixel in einem Aufruf lesen statt getRGB pro Pixel
                val argb = image.getRGB(0, 0, width, height, null, 0, width)

                for (y in 0 until height) {
                    val mel = height - 1 - y  // Flip: oben = hohe Frequenz
                    for (x in 0 until width) {
                        val rgb = argb[y * width + x]
                        val r = (rgb shr 16) and 0xFF
                        val g = (rgb shr 8) and 0xFF
                        val b = rgb and 0xFF
                        val brightness = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                        matrix[mel * nFrames + x] = -10f + brightness * 10f
                    }
                }

                val spectrogramData = SpectrogramData(
                    matrix = matrix,
                    nMels = nMels,
                    nFrames = nFrames,
                    sampleRate = 48000,
                    hopSize = 512,
                    fMin = 0f,
                    fMax = 16000f
                )

                val durationSec = nFrames.toFloat() / 100f

                // Alle Manager zuruecksetzen + audioFile fuer Bild-Import setzen
                audioManager.closeAudio()
                volumeManager.reset()
                spectrogramManager.reset()
                annotationManager.reset()
                classificationManager.reset()
                projectManager.reset()
                audioManager.setImageFile(file)

                _localState.update {
                    LocalState(
                        statusText = "${file.name} — Sonogramm-Bild (${width}x${height})",
                        detectedMode = "image"
                    )
                }
                spectrogramManager.setImageSpectrograms(spectrogramData, durationSec)
            } catch (e: Exception) {
                _localState.update { it.copy(isProcessing = false, statusText = "Bild-Fehler: ${e.message}") }
            }
        }
    }

    /**
     * @param existingFileId beim Neuaufbau einer schon geladenen Datei: deren Id
     * @param kanal beim Neuaufbau: der bisher geladene Kanal; null = Einstellung verwenden
     */
    fun importAudio(file: File, existingFileId: String? = null, kanal: Int? = null) {
        playbackManager.stopPlayback()
        // Liegt neben der Datei schon ihr Projekt, wird es geoeffnet statt die Datei ohne Projekt zu laden:
        // sonst blieben die vorhandenen Annotationen unsichtbar und neue wuerden nicht gespeichert.
        if (existingFileId == null && audioManager.isFirstFile()) {
            val vorhanden = projectManager.vorhandenesProjektFuer(file)
            if (vorhanden != null) {
                _localState.update { it.copy(statusText = "Öffne vorhandenes Projekt: ${vorhanden.name}...") }
                loadProject(vorhanden)
                return
            }
        }
        scope.launch {
            importAudioSuspend(file, fileId = existingFileId ?: java.util.UUID.randomUUID().toString(), kanal = kanal)
        }
    }

    /**
     * Suspend-Variante des Audio-Imports. Wird direkt von loadProject() aufgerufen
     * damit kein separater scope.launch die Reihenfolge mit restoreFromProject() zerstoert.
     */
    private suspend fun importAudioSuspend(
        file: File,
        fileId: String = java.util.UUID.randomUUID().toString(),
        /** Kanal aus dem Projekt; null = Einstellung verwenden */
        kanal: Int? = null,
        /** false beim Laden eines Projekts: dessen Datei darf nicht durch ein leeres Projekt ersetzt werden */
        projektAnlegen: Boolean = true,
        /** Aus dem Projekt bekannte gestoerte Kanaele */
        gestoertBekannt: List<Int> = emptyList()
    ) {
        _localState.update { it.copy(isProcessing = true, sidebarStatus = "Dekodiere Audio...") }

        try {
            val settings = SettingsStore.load()
            val isFirstFile = audioManager.isFirstFile()
            aufbauStand = aufbauSchluessel(settings)

            val result = audioManager.importAudio(
                file = file,
                maxFreqHz = spectrogramManager.maxFreqHz,
                minDisplayDurationSec = settings.minDisplayDurationSec,
                shortFileStartPct = settings.shortFileStartPct,
                sliceLengthMin = settings.sliceLengthMin,
                sliceOverlapSec = settings.sliceOverlapSec,
                initialZoomDurationSec = INITIAL_ZOOM_DURATION_SEC,
                specWindowType = settings.specWindowType,
                specFftSize = settings.specFftSize,
                specHopFraction = settings.specHopFraction,
                fileId = fileId,
                kanal = kanal ?: settings.importKanal,
                gestoertBekannt = gestoertBekannt
            )

            // Spektrogramm setzen (immer fuer die aktive Datei)
            spectrogramManager.setInitialSpectrograms(
                overviewData = result.overviewSpectrogramData,
                zoomedData = result.zoomedSpectrogramData,
                totalDurationSec = result.duration,
                initialViewEnd = result.initialViewEnd
            )

            // Annotations nur bei ERSTER Datei zuruecksetzen
            if (isFirstFile) {
                annotationManager.reset()
                projectManager.resetForNewAudio()
            }

            _localState.update {
                it.copy(
                    isProcessing = false,
                    statusText = "${file.name} — ${result.duration.format(1)}s @ ${result.sampleRate} Hz",
                    sidebarStatus = "",
                    detectedMode = result.mode
                )
            }

            if (result.hasSlices && isFirstFile && projektAnlegen) {
                projectManager.autoCreateProject(file, result.duration, result.sampleRate, settings)
            }
        } catch (e: Exception) {
            _localState.update {
                it.copy(isProcessing = false, statusText = "Fehler: ${e.message}")
            }
        }
    }

    // ====================================================================
    // Audio-Metadaten
    // ====================================================================

    /** Setzt Aufnahme-Metadaten fuer eine Audio-Datei und speichert im Projekt. */
    fun setAudioMetadata(fileId: String, metadata: RecordingMetadata) {
        aendereAufnahmeMeta(mapOf(fileId to { _: RecordingMetadata? -> metadata }))
        autoSaveProject()
    }

    /**
     * Setzt Zeitstempel fuer mehrere Audio-Dateien gleichzeitig.
     * Laedt das Projektfile einmal, aktualisiert alle Eintraege, speichert einmal.
     */
    fun setMultiFileTimestamps(metadatenMap: Map<String, RecordingMetadata>) {
        if (metadatenMap.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            try {
                aendereAufnahmeMeta(metadatenMap.mapValues { (_, meta) -> { _: RecordingMetadata? -> meta } })
                autoSaveProject()
            } catch (e: Exception) {
                logger.error("Zeitstempel-Kette speichern fehlgeschlagen: ${e.message}")
            }
        }
    }

    /** Laedt die AudioReferences aus dem Projektfile (fuer UI-Abfragen), mit noch nicht gespeicherten Metadaten. */
    fun loadAudioReferencesMap(): Map<String, AudioReference> {
        val ausDatei = try {
            projectManager.state.value.projectFile?.takeIf { it.isFile }
                ?.let { ProjectStore.load(it).audioFiles.associateBy { r -> r.id } } ?: emptyMap()
        } catch (_: Exception) { emptyMap() }
        val geladen = audioManager.state.value.loadedFiles
        return aufnahmeMeta.ueberlagere(ausDatei) { id ->
            geladen[id]?.let { f ->
                AudioReference(id = id, originalFileName = f.audioFile.name, durationSec = f.durationSec, sampleRate = f.sampleRate)
            }
        }
    }

    /** Beginn je Aufnahme (Datum und Zeit der Metadaten), fuer die Saison der Artenlisten. */
    fun aufnahmeBeginnJeDatei(): Map<String, java.time.LocalDateTime> =
        loadAudioReferencesMap().mapNotNull { (id, r) ->
            ch.etasystems.amsel.data.ListenSaison.beginn(r.recordingMeta)?.let { id to it }
        }.toMap()

    /**
     * Kalenderdatum (Monat, Tag) je Erkennung fuer den Listenabgleich: Beginn der Aufnahme plus
     * Startzeit der Erkennung. Erkennungen ohne Datei gehoeren zur aktiven Aufnahme.
     */
    fun erkennungsDatum(): (Annotation) -> Pair<Int, Int>? {
        val beginne = aufnahmeBeginnJeDatei()
        val aktiv = audioManager.state.value.activeFileId.orEmpty()
        return { a ->
            ch.etasystems.amsel.data.ListenSaison.monatTag(beginne[a.audioFileId.ifEmpty { aktiv }], a.startTimeSec.toDouble())
        }
    }

    /** Aendert Aufnahme-Metadaten (siehe [AufnahmeMetaSpeicher.aendere]) und markiert das Projekt. */
    private fun aendereAufnahmeMeta(aenderungen: Map<String, (RecordingMetadata?) -> RecordingMetadata>) {
        if (aenderungen.isEmpty()) return
        aufnahmeMeta.aendere(projectManager.state.value.projectFile, aenderungen)
        projectManager.markDirty()
    }

    /**
     * Importiert einen GPX-Tracklog und setzt GPS-Koordinaten fuer alle geladenen
     * Audio-Dateien die ein Aufnahmedatum und eine Uhrzeit haben.
     * Laedt das Projektfile einmal, aktualisiert alle Eintraege, speichert einmal.
     */
    fun importGpxTrack(datei: java.io.File) {
        scope.launch(Dispatchers.IO) { importGpxSuspend(datei) }
    }

    private suspend fun importGpxSuspend(datei: java.io.File) {
            val punkte = try {
                ch.etasystems.amsel.core.export.GpxImporter.lesePunkte(datei)
            } catch (e: Exception) {
                _localState.update { it.copy(statusText = "GPX-Lesefehler: ${e.message}") }
                return
            }

            if (punkte.isEmpty()) {
                _localState.update { it.copy(statusText = "GPX-Datei enthält keine Trackpunkte") }
                return
            }

            val loadedFiles = audioManager.state.value.loadedFiles
            val audioRefMap = loadAudioReferencesMap()

            var gesetzt = 0
            val metadatenMap = mutableMapOf<String, RecordingMetadata>()

            for ((fileId, _) in loadedFiles) {
                val meta = audioRefMap[fileId]?.recordingMeta ?: RecordingMetadata()
                val datum   = meta.date
                val uhrzeit = meta.time
                if (datum.isBlank() || uhrzeit.isBlank()) continue

                val zuordnung = ch.etasystems.amsel.core.export.GpxImporter
                    .findeNaechstenPunkt(punkte, datum, uhrzeit) ?: continue

                metadatenMap[fileId] = meta.copy(
                    latitude  = zuordnung.lat,
                    longitude = zuordnung.lon,
                    altitude  = zuordnung.alt
                )
                gesetzt++
            }

            if (gesetzt > 0) {
                // Nur die Position aendern: Datum und Uhrzeit koennen inzwischen anders sein
                aendereAufnahmeMeta(metadatenMap.mapValues { (_, neu) ->
                    { alt: RecordingMetadata? -> AufnahmeMetaSpeicher.nurPosition(alt, neu) }
                })
                autoSaveProject()
            }

            _localState.update {
                it.copy(statusText = "GPX-Import: GPS für $gesetzt von ${loadedFiles.size} Dateien gesetzt")
            }
    }

    /**
     * Importiert eine Raven Pro Selection Table (.txt, TSV) als Annotationen. Nennt die
     * Tabelle je Zeile eine Datei (Sitta, PIROL, AMSEL-Export), geht jede Zeile an die geladene
     * Datei dieses Namens, sonst an die aktive. Position und, bei PIROL-Tabellen, Datum und
     * Uhrzeit des Dateianfangs werden als Aufnahme-Metadaten der jeweiligen Datei gesetzt.
     */
    fun importRavenSelections(datei: java.io.File) {
        scope.launch(Dispatchers.IO) { importRavenSuspend(datei) }
    }

    private suspend fun importRavenSuspend(datei: java.io.File) {
            val aktiveId = audioManager.state.value.activeFileId ?: run {
                _localState.update { it.copy(statusText = "Kein Audio geladen") }
                return
            }

            // Tabellen koennen mehrere Dateien abdecken: jede Zeile geht an ihre geladene Datei
            val geladeneDateien = audioManager.state.value.loadedFiles.values
            val geladen = geladeneDateien.associate { it.audioFile.name to it.fileId }
            val dauer = geladeneDateien.associate { it.fileId to it.durationSec }

            val gelesen = try {
                ch.etasystems.amsel.core.export.RavenSelectionImporter.importiere(datei, aktiveId, geladen, dauer)
            } catch (e: Exception) {
                _localState.update { it.copy(statusText = "Raven-Lesefehler: ${e.message}") }
                return
            }
            // PIROL: weitere Kandidaten und Genauigkeit der Position aus der Detektionsdatei daneben.
            // Fehlt sie oder ist sie unlesbar, bleibt es bei der Tabelle.
            var ergaenzt = 0
            var versatz: Double? = null
            val ergebnis = if (gelesen.istPirol) {
                val detektionsDatei = ch.etasystems.amsel.core.importer.PirolDetektionen.dateiZurTabelle(datei)
                if (detektionsDatei != null) {
                    try {
                        val detektionen = ch.etasystems.amsel.core.importer.PirolDetektionen.lese(detektionsDatei)
                        // PIROL vor 0.2.1: Wanduhrzeit der Tabelle zu spaet, neu lesen mit Korrektur
                        versatz = ch.etasystems.amsel.core.importer.PirolDetektionen.startVersatz(gelesen.annotationen, detektionen)
                        val basis = versatz?.let {
                            ch.etasystems.amsel.core.export.RavenSelectionImporter.importiere(datei, aktiveId, geladen, dauer, zeitVersatzSec = it)
                        } ?: gelesen
                        val e = ch.etasystems.amsel.core.importer.PirolDetektionen.ergaenze(
                            basis.annotationen, detektionen, basis.spalten
                        )
                        ergaenzt = e.mitAlternativen
                        basis.copy(annotationen = e.annotationen)
                    } catch (e: Exception) {
                        logger.warn("Detektionsdatei nicht lesbar: {}", detektionsDatei, e)
                        gelesen
                    }
                } else gelesen
            } else gelesen

            if (ergebnis.annotationen.isEmpty() && ergebnis.fehler.isNotEmpty()) {
                _localState.update { it.copy(statusText = "Raven-Import: ${ergebnis.fehler.first()}") }
                return
            }
            if (ergebnis.annotationen.isEmpty() && ergebnis.andereDatei > 0) {
                _localState.update {
                    it.copy(statusText = "Raven-Import: keine der ${ergebnis.andereDatei} Zeilen gehört zu einer geladenen Datei")
                }
                return
            }

            // Schon vorhandene Zeilen (erneuter Import derselben Tabelle) nicht doppelt anlegen
            val neue = ch.etasystems.amsel.core.export.RavenSelectionImporter
                .ohneVorhandene(ergebnis.annotationen, annotationManager.state.value.annotations)
            val schonDa = ergebnis.annotationen.size - neue.size
            if (neue.isNotEmpty()) {
                annotationManager.addAnnotations(neue)
                projectManager.markDirty()
                autoSaveProject()
            }

            if (ergebnis.metaJeDatei.isNotEmpty()) {
                // Ohne Projektdatei (kurze Segmente) bleiben die Metadaten bis zum Speichern im Speicher
                aendereAufnahmeMeta(ergebnis.metaJeDatei.mapValues { (_, neu) ->
                    { alt: RecordingMetadata? -> AufnahmeMetaSpeicher.ausTabelle(alt, neu) }
                })
                autoSaveProject()
            }

            val gpsHinweis = if (ergebnis.gpsMetadata != null) " (GPS gesetzt)" else ""
            val fehlerHinweis = if (ergebnis.fehler.isNotEmpty()) ", ${ergebnis.fehler.size} Zeile(n) übersprungen" else ""
            val dateiHinweis = if (ergebnis.andereDatei > 0) ", ${ergebnis.andereDatei} Zeile(n) nicht geladener Dateien ausgelassen" else ""
            val anzahlDateien = neue.map { it.audioFileId }.distinct().size
            val doppeltHinweis = if (schonDa > 0) ", $schonDa schon vorhanden" else ""
            val verteilHinweis = if (anzahlDateien > 1) " in $anzahlDateien Dateien" else ""
            val kandidatenHinweis = if (ergaenzt > 0) ", $ergaenzt mit weiteren Kandidaten" else ""
            val versatzHinweis = versatz?.let { ", Uhrzeit um " + String.format(java.util.Locale.US, "%.1f", it) + " s korrigiert (PIROL vor 0.2.1)" }.orEmpty()
            _localState.update {
                it.copy(statusText = "Raven-Import: ${neue.size} Annotationen$verteilHinweis$kandidatenHinweis$versatzHinweis$doppeltHinweis$gpsHinweis$fehlerHinweis$dateiHinweis")
            }
    }

    // ====================================================================
    // Playback
    // ====================================================================

    fun togglePlayPause() {
        val state = _uiState.value
        playbackManager.togglePlayPause(
            audioSegment = state.audioSegment,
            pcmCache = state.pcmCache,
            audioFile = state.audioFile,
            filterConfig = state.filterConfig,
            maxFreqHz = spectrogramManager.maxFreqHz,
            viewStartSec = state.viewStartSec,
            viewEndSec = state.viewEndSec,
            volumeEnvelope = state.volumeEnvelope,
            volumeEnvelopeActive = state.volumeEnvelopeActive,
            totalDurationSec = state.totalDurationSec
        )
    }

    fun stopPlayback() {
        playbackManager.stopPlayback()
    }

    /** Abschnitt fuer die Wiedergabe laedt noch (vor dem Start) */
    fun wiedergabeLaedt(): Boolean = playbackManager.laedt()

    /** Startet Playback ab einer bestimmten Position (Space+Klick, AP-52). */
    fun seekToPositionAndPlay(positionSec: Float) {
        neuAbspielen(positionSec, _uiState.value.viewEndSec)
    }

    /**
     * Wiedergabe von [startSec] bis [endSec], auch wenn gerade etwas spielt oder pausiert ist.
     * Der Bereich wird ausdruecklich uebergeben: nach einem Zoom zieht die Ansicht im Zustand
     * verzoegert nach, die alte Ansicht wuerde sonst gespielt.
     */
    private fun neuAbspielen(startSec: Float, endSec: Float) {
        playbackManager.stopPlayback()
        val state = _uiState.value
        val ende = if (endSec > startSec + 0.05f) endSec else state.totalDurationSec
        playbackManager.togglePlayPause(
            audioSegment = state.audioSegment,
            pcmCache = state.pcmCache,
            audioFile = state.audioFile,
            filterConfig = state.filterConfig,
            maxFreqHz = spectrogramManager.maxFreqHz,
            viewStartSec = startSec,
            viewEndSec = ende,
            volumeEnvelope = state.volumeEnvelope,
            volumeEnvelopeActive = state.volumeEnvelopeActive,
            totalDurationSec = state.totalDurationSec
        )
    }

    fun toggleLoop() = playbackManager.toggleLoop()

    /** Meldung in der Statuszeile (z.B. Ergebnis eines Exports aus der Oberflaeche). */
    fun meldeStatus(text: String) {
        _localState.update { it.copy(statusText = text) }
    }

    /**
     * Sprach-Memo einer PIROL-Annotation abspielen (Spalte "Memo", z.B. `memos/<id>.wav`).
     * Der Pfad gilt relativ zum Ordner der Aufnahme, zu der die Annotation gehoert (Session-Ordner).
     */
    fun playMemo(annotation: ch.etasystems.amsel.core.annotation.Annotation) {
        val datei = memoDatei(annotation) ?: run {
            _localState.update { it.copy(statusText = "Kein Sprach-Memo an dieser Annotation") }
            return
        }
        playbackManager.playMemo(datei)
    }

    /** Datei des Sprach-Memos einer Annotation; null = keines eingetragen. Prueft nicht, ob es sie gibt. */
    fun memoDatei(annotation: ch.etasystems.amsel.core.annotation.Annotation): java.io.File? {
        val pfad = annotation.zusatz["Memo"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val direkt = java.io.File(pfad)
        if (direkt.isAbsolute) return direkt
        val loaded = audioManager.state.value.loadedFiles
        val ordner = (loaded[annotation.audioFileId] ?: loaded.values.firstOrNull())
            ?.audioFile?.absoluteFile?.parentFile ?: return null
        return java.io.File(ordner, pfad)
    }

    fun playReferenceAudio(result: ch.etasystems.amsel.core.annotation.MatchResult) {
        val results = _uiState.value.activeAnnotation?.matchResults ?: emptyList()
        playbackManager.setReferenceResults(results)
        playbackManager.playReferenceAudio(result, referenceLibrary, referenceDownloader)
    }

    // ====================================================================
    // Zoom-Navigation — delegiert an SpectrogramManager
    // ====================================================================

    fun updateViewRange(startSec: Float, endSec: Float) {
        spectrogramManager.updateViewRange(startSec, endSec)
        audioManager.markiereSliceBei((startSec + endSec) / 2f)
    }
    fun updateViewRangeLive(startSec: Float, endSec: Float) = spectrogramManager.updateViewRangeLive(startSec, endSec)
    fun commitViewRange() = spectrogramManager.commitViewRange()
    /** Zoomt; die Dateiauswahl markiert den Abschnitt, in dem die Ansicht jetzt liegt. */
    fun zoomToRange(startSec: Float, endSec: Float) {
        spectrogramManager.zoomToRange(startSec, endSec)
        audioManager.markiereSliceBei((startSec + endSec) / 2f)
    }
    fun zoomIn() = spectrogramManager.zoomIn()
    fun zoomOut() = spectrogramManager.zoomOut()
    fun zoomReset() = spectrogramManager.zoomReset()
    fun freqZoomIn() = spectrogramManager.freqZoomIn()
    fun freqZoomOut() = spectrogramManager.freqZoomOut()
    fun toggleFullView() = spectrogramManager.toggleFullView()
    fun toggleLogFreqAxis() = spectrogramManager.toggleLogFreqAxis()

    // ====================================================================
    // Vergleichsdatei (zweites Sonogramm)
    // ====================================================================

    fun importCompareFile(file: File) = spectrogramManager.importCompareFile(file)

    // ====================================================================
    // Palette & Display — delegiert an SpectrogramManager
    // ====================================================================

    fun refreshAfterPaletteChange() = spectrogramManager.refreshAfterPaletteChange()
    fun setDisplayDbRange(dbRange: Float) = spectrogramManager.setDisplayDbRange(dbRange)
    fun setDisplayGamma(gamma: Float) = spectrogramManager.setDisplayGamma(gamma)

    // ====================================================================
    // Auswahl — delegiert an AnnotationManager
    // ====================================================================

    fun updateSelection(rect: Rect?) = annotationManager.updateSelection(rect)
    fun toggleSelectionMode() = annotationManager.toggleSelectionMode()

    // ====================================================================
    // Annotationen — delegiert an AnnotationManager
    // ====================================================================

    fun createAnnotationFromSelection() = annotationManager.createAnnotationFromSelection()

    fun selectAnnotation(annotationId: String) {
        val annotation = annotationManager.selectAnnotation(annotationId)
        // Solo-Modus: Viewport sofort auf die angeklickte Annotation zoomen
        if (_localState.value.isSoloMode) {
            // Direkt aus AnnotationManager lesen (nicht _uiState — der ist asynchron via combine())
            val ann = annotationManager.state.value.annotations.find { it.id == annotationId }
            if (ann != null) soloZoomToAnnotation(ann)
        }
        // Orchestrierung: bei nicht-generischem Label automatisch Referenz-Sonogramme suchen
        if (annotation != null && annotation.matchResults.isEmpty()) {
            val label = annotation.label
            val isGeneric = label.isBlank() || label.startsWith("Markierung_") ||
                label.startsWith("Zoom-Bereich") ||
                label.startsWith("Singvogel") || label.startsWith("Breitband") ||
                label.startsWith("Fledermaus") || label.startsWith("Insekt") ||
                label.startsWith("Amphibie") || label.startsWith("Grossvogel")
            if (!isGeneric) {
                classificationManager.searchSimilar()
            }
        }
    }

    // ====================================================================
    // Solo-Modus: Chunk in voller Breite mit Vor-/Nachlauf
    // ====================================================================

    fun toggleSoloMode() {
        _localState.update { it.copy(isSoloMode = !it.isSoloMode) }
    }

    /** Solo: Zum naechsten Chunk springen und Viewport anpassen */
    fun soloNextAnnotation() {
        // Direkt aus AnnotationManager lesen (nicht _uiState — der ist asynchron via combine())
        val amState = annotationManager.state.value
        val anns = amState.annotations.sortedBy { it.startTimeSec }
        if (anns.isEmpty()) return
        val currentId = amState.activeAnnotationId
        val currentIdx = anns.indexOfFirst { it.id == currentId }
        val nextIdx = if (currentIdx < 0 || currentIdx >= anns.lastIndex) 0 else currentIdx + 1
        val ann = anns[nextIdx]
        selectAnnotation(ann.id)
        soloZoomToAnnotation(ann)
    }

    /** Solo: Zum vorherigen Chunk springen und Viewport anpassen */
    fun soloPreviousAnnotation() {
        // Direkt aus AnnotationManager lesen (nicht _uiState — der ist asynchron via combine())
        val amState = annotationManager.state.value
        val anns = amState.annotations.sortedBy { it.startTimeSec }
        if (anns.isEmpty()) return
        val currentId = amState.activeAnnotationId
        val currentIdx = anns.indexOfFirst { it.id == currentId }
        val prevIdx = if (currentIdx > 0) currentIdx - 1 else anns.lastIndex
        val ann = anns[prevIdx]
        selectAnnotation(ann.id)
        soloZoomToAnnotation(ann)
    }

    /** Solo: Viewport auf eine einzelne Annotation mit Vor-/Nachlauf zoomen */
    private fun soloZoomToAnnotation(ann: ch.etasystems.amsel.core.annotation.Annotation) {
        val settings = ch.etasystems.amsel.data.SettingsStore.load()
        val preroll = settings.soloPrerollSec
        val postroll = settings.soloPostrollSec
        val start = (ann.startTimeSec - preroll).coerceAtLeast(0f)
        val end = (ann.endTimeSec + postroll).coerceAtMost(_uiState.value.totalDurationSec)
        spectrogramManager.zoomToRange(start, end)
    }

    fun zoomToEvent(annotationId: String) = annotationManager.zoomToEvent(annotationId)
    fun deleteAnnotation(annotationId: String) = annotationManager.deleteAnnotation(annotationId)
    fun updateAnnotationLabel(annotationId: String, label: String) = annotationManager.updateAnnotationLabel(annotationId, label)

    fun startEditingLabel(annotationId: String) {
        annotationManager.startEditingLabel(annotationId)
        classificationManager.stopSearching()
    }

    fun stopEditingLabel() = annotationManager.stopEditingLabel()
    fun toggleEditMode() = annotationManager.toggleEditMode()

    fun updateAnnotationBounds(
        id: String,
        startTimeSec: Float? = null,
        endTimeSec: Float? = null,
        lowFreqHz: Float? = null,
        highFreqHz: Float? = null
    ) = annotationManager.updateAnnotationBounds(id, startTimeSec, endTimeSec, lowFreqHz, highFreqHz)

    fun syncReferenceToEvent() = annotationManager.syncReferenceToEvent()

    /** Sync-Modus umschalten: Referenz-Bild an Haupt-Audio-Zeitbreite koppeln. */
    fun toggleSyncMode() {
        _localState.update { it.copy(
            isSyncMode = !it.isSyncMode,
            refViewOffsetSec = 0f
        ) }
    }

    /** Referenz-Viewport-Offset setzen (Sekunden ab Clip-Beginn). */
    fun setRefViewOffset(sec: Float) {
        val duration = _uiState.value.referenceAudioDurationSec
        val visible = _uiState.value.viewEndSec - _uiState.value.viewStartSec
        val maxOffset = (duration - visible).coerceAtLeast(0f)
        _localState.update { it.copy(refViewOffsetSec = sec.coerceIn(0f, maxOffset)) }
    }

    // Multi-Select (U3)
    fun toggleMultiSelection(annotationId: String) = annotationManager.toggleMultiSelection(annotationId)
    fun selectAllAnnotations() = annotationManager.selectAll()
    fun clearMultiSelection() = annotationManager.clearMultiSelection()
    fun selectRange(toAnnotationId: String) = annotationManager.selectRange(toAnnotationId)
    fun deleteSelectedAnnotations() = annotationManager.deleteSelected()

    /**
     * Rechnet die Messwerte (Peak, Center, -3-dB-Grenzen, SNR) aller Annotationen neu,
     * aus dem ungefilterten Spektrogramm der jeweiligen Datei. Noetig fuer Projekte, deren
     * Werte mit falschem Zeitbezug oder aus gefiltertem Bild entstanden sind.
     * Annotationen, deren Datei nicht geladen ist, behalten ihre Werte.
     */
    fun messwerteNeuBerechnen() {
        val alle = _uiState.value.annotations
        if (alle.isEmpty()) return
        scope.launch {
            val startNano = System.nanoTime()
            _localState.update { it.copy(isProcessing = true, sidebarStatus = "Berechne Messwerte...") }
            try {
                val neu = berechneMesswerte(alle) { bearbeitet ->
                    _localState.update { it.copy(sidebarStatus = "Berechne Messwerte... $bearbeitet/${alle.size}") }
                }
                annotationManager.setzeMesswerte(neu)
                ch.etasystems.amsel.core.audio.PerformanceLog.eintrag(
                    "Messwerte neu berechnet: ${neu.size} von ${alle.size} Annotationen in " +
                        "${ch.etasystems.amsel.core.audio.PerformanceLog.f1(ch.etasystems.amsel.core.audio.PerformanceLog.msSeit(startNano))} ms"
                )
                val rest = alle.size - neu.size
                _localState.update {
                    it.copy(
                        isProcessing = false, sidebarStatus = "",
                        statusText = "Messwerte neu berechnet: ${neu.size} von ${alle.size}" +
                            if (rest > 0) " ($rest unverändert: Datei nicht geladen oder nicht messbar)" else ""
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Messwerte neu berechnen fehlgeschlagen", e)
                _localState.update {
                    it.copy(isProcessing = false, sidebarStatus = "", statusText = "Messwerte: Fehler: ${e.message}")
                }
            }
        }
    }
    /**
     * Messwerte der genannten Annotationen aus dem ungefilterten Spektrogramm ihrer Datei,
     * blockweise gerechnet (jeder Block mit Kontext fuer den Rauschpegel). Annotationen ohne
     * geladene Datei oder ohne messbares Ergebnis fehlen im Ergebnis.
     */
    private suspend fun berechneMesswerte(
        annotationen: List<Annotation>,
        fortschritt: (bearbeitet: Int) -> Unit = {}
    ): Map<String, ch.etasystems.amsel.core.annotation.AnnotationMetrics> {
        val audio = audioManager.state.value
        val neu = HashMap<String, ch.etasystems.amsel.core.annotation.AnnotationMetrics>()
        var bearbeitet = 0
        val jeDatei = annotationen.groupBy { it.audioFileId.ifEmpty { audio.activeFileId ?: "" } }
        for ((fileId, gruppe) in jeDatei) {
            val datei = audio.loadedFiles[fileId]
            // Ohne Audio (Datei nicht geladen, Sonogramm-Bild) gibt es nichts zu rechnen
            if (datei == null || datei.durationSec <= 0f) continue
            val bloecke = ch.etasystems.amsel.core.annotation.AnnotationMetricsAnalyzer
                .bloecke(gruppe, datei.durationSec)
            for (block in bloecke) {
                val daten = spectrogramManager.computeRegion(
                    datei.audioSegment, datei.pcmCache, datei.audioFile, block.startSec, block.endSec
                )
                for (a in block.annotationen) {
                    val m = ch.etasystems.amsel.core.annotation.AnnotationMetricsAnalyzer.compute(
                        daten, a.startTimeSec, a.endTimeSec, a.lowFreqHz, a.highFreqHz
                    )
                    if (m.isComputed) neu[a.id] = m
                }
                bearbeitet += block.annotationen.size
                fortschritt(bearbeitet)
            }
        }
        return neu
    }

    /**
     * Nach einem Scan: Messwerte fuer alle Annotationen des Scans, auch ausserhalb der
     * sichtbaren Zoom-Ansicht. Waehrend des Scans stammen die Werte nur aus der Zoom-Ansicht
     * (schnell, aber unvollstaendig und am Rand der Ansicht mit zu wenig Kontext); hier werden
     * sie fuer alle gleich gerechnet. Die Oberflaeche bleibt dabei bedienbar.
     * Ein Fehler hier darf den Scan nicht als gescheitert erscheinen lassen.
     */
    private suspend fun messwerteNachScan(scanAnnotationen: List<Annotation>) {
        if (scanAnnotationen.isEmpty()) return
        val startNano = System.nanoTime()
        try {
            val neu = berechneMesswerte(scanAnnotationen) { bearbeitet ->
                _localState.update { it.copy(sidebarStatus = "Messwerte... $bearbeitet/${scanAnnotationen.size}") }
            }
            // Nur uebernehmen, wo die Grenzen seit dem Scan unveraendert sind: eine inzwischen
            // verschobene Annotation hat ihre Messwerte schon aus den neuen Grenzen.
            val vorher = scanAnnotationen.associateBy { it.id }
            // Alle Annotationen, nicht nur die der angezeigten Datei: beim Scan aller Dateien (oder nach
            // einem Dateiwechsel) gehoeren die Scan-Annotationen meist nicht zur angezeigten Datei
            val gueltig = annotationManager.state.value.annotations.filter { a ->
                val v = vorher[a.id]
                v != null && a.startTimeSec == v.startTimeSec && a.endTimeSec == v.endTimeSec &&
                    a.lowFreqHz == v.lowFreqHz && a.highFreqHz == v.highFreqHz
            }.mapNotNull { a -> neu[a.id]?.let { a.id to it } }.toMap()
            annotationManager.setzeMesswerte(gueltig)
            ch.etasystems.amsel.core.audio.PerformanceLog.eintrag(
                "  Messwerte nach Scan: ${gueltig.size} von ${scanAnnotationen.size} Annotationen in " +
                    "${ch.etasystems.amsel.core.audio.PerformanceLog.f1(ch.etasystems.amsel.core.audio.PerformanceLog.msSeit(startNano))} ms"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Messwerte nach Scan fehlgeschlagen", e)
        } finally {
            // Nur die eigene Anzeige raeumen, nicht die einer inzwischen gestarteten Suche
            _localState.update { if (it.sidebarStatus.startsWith("Messwerte...")) it.copy(sidebarStatus = "") else it }
        }
    }

    fun getSelectedAnnotations(): List<Annotation> = annotationManager.getSelectedAnnotations()

    // ====================================================================
    // Filter & Display — delegiert an SpectrogramManager
    // ====================================================================

    fun toggleFilterPanel() = spectrogramManager.toggleFilterPanel()
    fun toggleFilterBypass() = spectrogramManager.toggleFilterBypass()
    fun resetDisplaySettings() = spectrogramManager.resetDisplaySettings()
    fun applyFilterDebounced(config: FilterConfig) = spectrogramManager.applyFilterDebounced(config)

    // ====================================================================
    // Klassifizierung — delegiert an ClassificationManager
    // ====================================================================

    fun searchSimilar(speciesQuery: String = "") = classificationManager.searchSimilar(speciesQuery)
    fun fullScanBirdNet() = classificationManager.fullScanBirdNet()
    fun analyseStarten() = classificationManager.analyseStarten()

    /** Vorhandene Erkennungen der aktiven Datei nach Herkunft (fuer die Nachfrage vor dem Scan). */
    fun vorhandeneScans(): List<ch.etasystems.amsel.core.classifier.ScanHerkunft.Vorhanden> {
        val aktiv = audioManager.state.value.activeFileId ?: return emptyList()
        return ch.etasystems.amsel.core.classifier.ScanHerkunft.vorhanden(
            annotationManager.state.value.annotations, aktiv, aktiv
        )
    }

    /**
     * Scan nach der Nachfrage: [modellDatei] wird das aktive Modell (wie im Modell-Dialog),
     * dann laeuft der volle Scan. Ersetzt werden nur offene Erkennungen desselben Modells.
     */
    fun scanMitModell(modellDatei: String, auchAeltereScans: Boolean) {
        modellAktivieren(modellDatei)
        classificationManager.fullScanBirdNet(auchAeltereScans)
    }

    /** [modellDatei] wird das aktive Modell (Einstellungen und models.json, wie im Modell-Dialog). */
    private fun modellAktivieren(modellDatei: String) {
        val s = SettingsStore.load()
        if (s.activeModelFilename != modellDatei) {
            SettingsStore.save(s.copy(activeModelFilename = modellDatei))
            // models.json fuehrt die Auswahl ebenfalls (Modell-Dialog liest sie dort)
            try {
                val registry = ch.etasystems.amsel.data.ModelRegistry()
                registry.save(registry.load().copy(activeModel = modellDatei))
            } catch (e: Exception) {
                logger.warn("Modellauswahl nicht in models.json gespeichert: {}", e.message)
            }
        }
    }

    /** Anzahl geladener Audio-Dateien (fuer "Alle geladenen Dateien scannen") */
    fun geladeneDateien(): Int = audioManager.state.value.loadedFiles.size

    /** Vorhandene Erkennungen ueber alle geladenen Dateien, je Herkunft zusammengezaehlt (Nachfrage vor dem Scan aller Dateien) */
    fun vorhandeneScansAlle(): List<ch.etasystems.amsel.core.classifier.ScanHerkunft.Vorhanden> {
        val audio = audioManager.state.value
        val aktiv = audio.activeFileId.orEmpty()
        val alle = annotationManager.state.value.annotations
        return audio.loadedFiles.keys
            .flatMap { ch.etasystems.amsel.core.classifier.ScanHerkunft.vorhanden(alle, it, aktiv) }
            .groupBy { it.bezeichnung to it.art }
            .map { (_, liste) ->
                liste.first().copy(
                    anzahl = liste.sumOf { it.anzahl },
                    bestaetigt = liste.sumOf { it.bestaetigt },
                    abgelehnt = liste.sumOf { it.abgelehnt }
                )
            }
    }

    /**
     * Alle geladenen Dateien nacheinander mit [modellDatei] scannen, im Hintergrund (Fortschritt in
     * der Seitenleiste, Abbrechen dort). Dateien wechseln und anhoeren geht dabei weiter.
     */
    fun alleDateienScannen(modellDatei: String, auchAeltereScans: Boolean) {
        modellAktivieren(modellDatei)
        classificationManager.alleScannen(audioManager.state.value.loadedFiles.keys.toList(), auchAeltereScans)
    }

    fun scanBirdNetRegion(annotationId: String) = classificationManager.scanBirdNetRegion(annotationId)
    fun detectEvents() = classificationManager.detectEvents()
    fun adoptCandidate(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        classificationManager.adoptCandidate(annotationId, candidate)

    fun verifyAnnotation(id: String) = annotationManager.verifyAnnotation(id)
    fun rejectAnnotation(id: String) = annotationManager.rejectAnnotation(id)
    fun unrejectAnnotation(id: String) = annotationManager.unrejectAnnotation(id)
    fun updateAnnotationNotes(id: String, notes: String) = annotationManager.updateAnnotationNotes(id, notes)
    fun verifySelected() = annotationManager.verifySelected()
    fun rejectSelected() = annotationManager.rejectSelected()

    fun verifyCandidateInAnnotation(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        annotationManager.verifyCandidateInAnnotation(annotationId, candidate.species)
    fun verifyCandidateAndSearch(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        classificationManager.verifyCandidateAndSearch(annotationId, candidate)
    fun rejectCandidateInAnnotation(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        annotationManager.rejectCandidateInAnnotation(annotationId, candidate.species)
    fun resetCandidateInAnnotation(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        annotationManager.resetCandidateInAnnotation(annotationId, candidate.species)

    fun uncertainCandidateInAnnotation(annotationId: String, candidate: ch.etasystems.amsel.core.annotation.SpeciesCandidate) =
        annotationManager.uncertainCandidateInAnnotation(annotationId, candidate.species)

    fun addManualCandidate(annotationId: String, scientificName: String, displayLabel: String) =
        annotationManager.addManualCandidate(annotationId, scientificName, displayLabel)

    // ====================================================================
    // Export — delegiert an ExportManager
    // ====================================================================

    fun exportAnnotation(outputFile: File) {
        exportManager.exportAnnotation(outputFile, _uiState.value)
    }

    fun toggleExportBlackAndWhite() = projectManager.toggleExportBlackAndWhite()

    /** Report exportieren (U4): PDF + CSV der selektierten (oder aller) Annotationen */
    fun exportReport() {
        scope.launch {
            val settings = ch.etasystems.amsel.data.SettingsStore.load()

            // RecordingMetadata aus Projektdatei laden
            val audioRefMap = loadAudioReferencesMap()

            // Audio-File-Infos zusammenstellen (mit Aufnahmedatum/zeit)
            val audioFileInfos = audioManager.state.value.loadedFiles.map { (id, fileState) ->
                val meta = audioRefMap[id]?.recordingMeta
                ch.etasystems.amsel.core.export.ReportExporter.AudioFileInfo(
                    fileId = id,
                    fileName = fileState.audioFile.name,
                    durationSec = fileState.durationSec,
                    recordingDate = meta?.date ?: "",
                    recordingTime = meta?.time ?: "",
                    kanal = fileState.kanal,
                    kanaele = fileState.kanaele
                )
            }
            val totalDuration = audioFileInfos.sumOf { it.durationSec.toDouble() }.toFloat()

            // Alle Annotations sammeln (nicht nur aktive Datei)
            val allAnns = annotationManager.allAnnotations()
            val selectedAnns = annotationManager.getSelectedAnnotations()
            val reportAnnotations = (selectedAnns.ifEmpty { allAnns }).filter { !it.rejected }

            if (reportAnnotations.isEmpty()) {
                _localState.update { it.copy(statusText = "Keine Annotationen vorhanden") }
                return@launch
            }

            // Warnung bei unverifizierten Slices
            val unverifiedCount = reportAnnotations.count { !it.verified }
            if (unverifiedCount > 0) {
                val totalCount = reportAnnotations.size
                val userConfirmed = withContext(Dispatchers.IO) {
                    var confirmed = false
                    javax.swing.SwingUtilities.invokeAndWait {
                        val result = javax.swing.JOptionPane.showConfirmDialog(
                            null,
                            "$unverifiedCount von $totalCount Slices nicht verifiziert.\nTrotzdem exportieren?",
                            "Export-Warnung",
                            javax.swing.JOptionPane.YES_NO_OPTION,
                            javax.swing.JOptionPane.WARNING_MESSAGE
                        )
                        confirmed = result == javax.swing.JOptionPane.YES_OPTION
                    }
                    confirmed
                }
                if (!userConfirmed) {
                    return@launch
                }
            }

            val config = ch.etasystems.amsel.core.export.ReportExporter.ReportConfig(
                audioFiles = audioFileInfos,
                operatorName = settings.operatorName,
                deviceName = settings.deviceName,
                locationName = settings.locationName,
                totalDurationSec = totalDuration,
                annotations = reportAnnotations,
                sortOrder = settings.reportSortOrder
            )

            val baseName = projectManager.state.value.projectFile?.nameWithoutExtension
                ?: audioManager.state.value.audioFile?.nameWithoutExtension
                ?: "AMSEL_Report"

            // PDF Speichern-Dialog
            val pdfFile = showReportSaveDialog("PDF Report speichern", "$baseName.pdf", "pdf")
            if (pdfFile != null) {
                try {
                    ch.etasystems.amsel.core.export.ReportExporter.exportPdf(pdfFile, config)
                    _localState.update { it.copy(statusText = "PDF exportiert: ${pdfFile.name}") }
                } catch (e: Exception) {
                    _localState.update { it.copy(statusText = "PDF-Fehler: ${e.message}") }
                }
            }

            // CSV Speichern-Dialog
            val csvFile = showReportSaveDialog("CSV Export speichern", "$baseName.csv", "csv")
            if (csvFile != null) {
                try {
                    ch.etasystems.amsel.core.export.ReportExporter.exportCsv(csvFile, config)
                    _localState.update { it.copy(statusText = "CSV exportiert: ${csvFile.name}") }
                } catch (e: Exception) {
                    _localState.update { it.copy(statusText = "CSV-Fehler: ${e.message}") }
                }
            }

            // Raven Selection Table (fuer Cornell Raven + Vogelwarte bioacoustic-tools)
            val ravenFile = showReportSaveDialog("Raven Selection Table speichern", "$baseName.selections.txt", "txt")
            if (ravenFile != null) {
                try {
                    ch.etasystems.amsel.core.export.RavenSelectionExporter.export(ravenFile, config, audioRefMap)
                    _localState.update { it.copy(statusText = "Raven-Tabelle exportiert: ${ravenFile.name}") }
                } catch (e: Exception) {
                    _localState.update { it.copy(statusText = "Raven-Fehler: ${e.message}") }
                }
            }
        }
    }

    private suspend fun showReportSaveDialog(title: String, defaultName: String, extension: String): File? {
        // Startordner wie bisher beim JFileChooser: der Dokumente-Ordner
        val start = javax.swing.filechooser.FileSystemView.getFileSystemView().defaultDirectory
        val ziel = Dateidialog.speichern(
            titel = title,
            vorschlag = File(start, defaultName),
            filter = listOf(Dateidialog.Filter("$extension-Dateien (*.${extension})", listOf(extension)))
        ) ?: return null
        var file = ziel.datei
        if (!file.name.endsWith(".$extension")) file = File(file.parent, "${file.name}.$extension")
        return file
    }

    fun exportAudio(outputFile: File, format: String = "wav", timeStretch: Int = 1) {
        exportManager.exportAudio(outputFile, _uiState.value, format, timeStretch)
    }

    /** Einstellungen, mit denen die geladene Datei zuletzt aufgebaut wurde, siehe [aufbauSchluessel]. */
    private var aufbauStand: String? = null

    /** Settings neu laden (z.B. nach Export-Settings- oder Algorithmus-Aenderung) */
    fun reloadSettings() {
        val settings = SettingsStore.load()
        spectrogramManager.maxFreqHz = settings.maxFrequencyHz.toFloat()

        // Schalter "Kurve im Sonogramm" geaendert: Bild mit bzw. ohne Kurve neu rechnen
        if (settings.kurveImSonogramm != kurveImSonogrammStand) {
            kurveImSonogrammStand = settings.kurveImSonogramm
            if (_uiState.value.volumeEnvelopeActive && _uiState.value.volumeEnvelope.isNotEmpty()) {
                spectrogramManager.applyFilterDebounced(spectrogramManager.state.value.filterConfig)
            }
        }

        // Vergleichs-Algorithmus ggf. aktualisieren
        val newMetric = createMetric(settings.comparisonAlgorithm)
        if (similarityEngine.metric.cacheKey != newMetric.cacheKey) {
            similarityEngine = SimilarityEngine(recordings = recordingProvider, cache = featureCacheProvider, metric = newMetric)
            classificationManager.similarityEngine = similarityEngine
        }

        // Wenn Datei geladen: nur neu aufbauen, wenn sich eine Einstellung geaendert hat, von der der
        // Aufbau abhaengt. Sonst wuerde jedes "Einstellungen speichern" die ganze Aufnahme neu dekodieren.
        val state = _uiState.value
        val file = state.audioFile
        val aktiveFileId = state.activeAudioFileId
        if (file != null && aufbauSchluessel(settings) != aufbauStand) {
            // Den geladenen Kanal behalten: Annotationen und Treffer gehoeren zu diesem Signal
            val geladen = aktiveFileId?.let { audioManager.state.value.loadedFiles[it] }
            val kanal = when {
                geladen == null || geladen.kanaele <= 1 -> null
                geladen.kanal >= 1 -> geladen.kanal
                else -> ch.etasystems.amsel.core.audio.AudioDecoder.KANAL_MITTEL
            }
            importAudio(file, existingFileId = aktiveFileId, kanal = kanal)
        } else {
            _localState.update {
                it.copy(statusText = "Einstellungen geladen (${newMetric.displayName}, max ${settings.maxFrequencyHz} Hz)")
            }
        }
    }

    // ====================================================================
    // Normalisierung — delegiert an SpectrogramManager
    // ====================================================================

    fun toggleNormalization(targetDbfs: Float = -2f) {
        val state = _uiState.value
        spectrogramManager.toggleNormalization(
            targetDbfs = targetDbfs,
            audioOffsetSec = state.audioOffsetSec,
            activeAnnotation = state.activeAnnotation
        )
    }

    // ====================================================================
    // Lautstaerke-Automation (Volume Envelope) — delegiert an VolumeManager
    // ====================================================================

    fun addVolumePoint(timeSec: Float, gainDb: Float) = volumeManager.addVolumePoint(timeSec, gainDb)
    fun moveVolumePoint(index: Int, timeSec: Float, gainDb: Float) = volumeManager.moveVolumePoint(index, timeSec, gainDb)
    fun removeVolumePoint(index: Int) = volumeManager.removeVolumePoint(index)
    fun clearVolumeEnvelope() = volumeManager.clearVolumeEnvelope()
    fun selectVolumePoint(index: Int) = volumeManager.selectVolumePoint(index)
    fun toggleVolumeEnvelope() = volumeManager.toggleVolumeEnvelope()

    /** Lautstaerke beim Abspielen (0..+40 dB). Kein Einfluss auf Sonogramm, Export und Projekt. */
    fun setPlaybackGain(gainDb: Float) {
        volumeManager.setPlaybackGain(gainDb)
        playbackManager.setzeWiedergabeVerstaerkung(volumeManager.state.value.playbackGainDb)
    }

    // ====================================================================
    // Gummiband-Auswahl aus Overview — delegiert an AnnotationManager
    // ====================================================================

    fun rubberBandSelect(startSec: Float, endSec: Float) = annotationManager.rubberBandSelect(startSec, endSec)

    // ====================================================================
    // Referenz-Sonogramm — delegiert an AnnotationManager
    // ====================================================================

    fun selectMatchResult(result: MatchResult) {
        annotationManager.selectMatchResult(result)
        // Dauer fuer Sync-Viewport: ueber eigenen AudioDecoder lesen (unterstuetzt MP3/FLAC/WAV)
        if (result.audioUrl.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                try {
                    val audioFile = java.io.File(result.audioUrl)
                    if (audioFile.exists()) {
                        val segment = AudioDecoder.decode(audioFile)
                        val durationSec = segment.durationSec
                        if (durationSec > 0f) {
                            _localState.update { it.copy(referenceAudioDurationSec = durationSec) }
                        }
                    }
                } catch (_: Exception) {
                    // noop — Dauer bleibt 0 wenn File nicht lesbar
                }
            }
        }
    }
    fun clearMatchResult() {
        annotationManager.clearMatchResult()
        _localState.update { it.copy(
            isSyncMode = false,
            refViewOffsetSec = 0f,
            referenceAudioDurationSec = 0f
        ) }
    }

    fun clearCompareFile() {
        audioManager.clearCompareFile()
        spectrogramManager.clearCompareSpectrograms()
    }

    // ====================================================================
    // API-Key & Download — delegiert an ClassificationManager
    // ====================================================================

    fun showApiKeyDialog() = classificationManager.showApiKeyDialog()
    fun dismissApiKeyDialog() = classificationManager.dismissApiKeyDialog()
    fun saveApiKey(key: String) = classificationManager.saveApiKey(key)
    fun getApiKey(): String = classificationManager.getApiKey()
    fun showDownloadDialog() = classificationManager.showDownloadDialog()
    fun dismissDownloadDialog() = classificationManager.dismissDownloadDialog()
    fun startDownload(speciesList: List<String>, maxPerSpecies: Int) = classificationManager.startDownload(speciesList, maxPerSpecies)
    fun cancelDownload() = classificationManager.cancelDownload()

    fun startAudioBatchDownload(
        onProgress: (current: Int, total: Int, species: String) -> Unit,
        onComplete: (String) -> Unit,
        onCancel: () -> Unit
    ) {
        referenceDownloader.startAudioBatchDownload(onProgress, onComplete, onCancel)
    }

    fun cancelAudioBatchDownload() = referenceDownloader.cancelAudioBatchDownload()

    fun getAudioStats(regionSetId: String): Pair<Int, Int> =
        referenceDownloader.getAudioStats(regionSetId)

    suspend fun rescanReferences() {
        referenceLibrary.rescan()
    }

    // ====================================================================
    // U1: Tastaturkuerzel — Navigation & Annotation
    // ====================================================================

    /** Viewport um 25% der sichtbaren Breite nach links scrollen */
    fun navigateLeft() {
        val s = _uiState.value
        val range = s.viewEndSec - s.viewStartSec
        if (range <= 0f) return
        val shift = range * 0.25f
        val newStart = (s.viewStartSec - shift).coerceAtLeast(0f)
        spectrogramManager.zoomToRange(newStart, newStart + range)
    }

    /** Viewport um 25% der sichtbaren Breite nach rechts scrollen */
    fun navigateRight() {
        val s = _uiState.value
        val range = s.viewEndSec - s.viewStartSec
        if (range <= 0f) return
        val shift = range * 0.25f
        val duration = s.totalDurationSec
        val newEnd = (s.viewEndSec + shift).coerceAtMost(duration)
        spectrogramManager.zoomToRange(newEnd - range, newEnd)
    }

    /** Playback-Position um deltaSec springen, Viewport bleibt (S + Pfeil, AP-29) */
    fun seekPlayback(deltaSec: Float) {
        val s = _uiState.value
        playbackManager.seekPlayback(
            deltaSec, s.audioSegment, s.pcmCache, s.totalDurationSec,
            volumeEnvelope = s.volumeEnvelope,
            volumeEnvelopeActive = s.volumeEnvelopeActive
        )
    }

    /** Wechselt Playback-Modus (MAIN/REFERENCE). Stoppt laufendes Audio. */
    fun switchPlaybackMode(mode: PlaybackMode) {
        playbackManager.switchMode(mode)
    }

    /** Loop fuer Referenz-Audio ein/aus. */
    fun toggleReferenceLoop() {
        playbackManager.toggleReferenceLoop()
    }

    /** Naechste Referenz auswaehlen und abspielen. */
    fun nextReference() {
        val idx = playbackManager.nextReference()
        if (idx >= 0) {
            val results = _uiState.value.activeAnnotation?.matchResults ?: return
            if (idx < results.size) {
                playReferenceAudio(results[idx])
            }
        }
    }

    /** Vorherige Referenz auswaehlen und abspielen. */
    fun previousReference() {
        val idx = playbackManager.previousReference()
        if (idx >= 0) {
            val results = _uiState.value.activeAnnotation?.matchResults ?: return
            if (idx < results.size) {
                playReferenceAudio(results[idx])
            }
        }
    }

    /** Naechste Referenz auswaehlen OHNE abzuspielen (fuer Pfeiltasten-Navigation). */
    fun selectNextReference() {
        playbackManager.nextReference()
    }

    /** Vorherige Referenz auswaehlen OHNE abzuspielen (fuer Pfeiltasten-Navigation). */
    fun selectPreviousReference() {
        playbackManager.previousReference()
    }

    /** Sichtbare Erkennungen in Sprung-Reihenfolge: Listenfilter angewendet, zeitlich sortiert. */
    private fun sprungListe(): List<Annotation> {
        // Direkt aus den Managern (nicht _uiState, der folgt asynchron ueber combine()):
        // nach Bestaetigen/Verwerfen muss die Liste den neuen Status schon kennen
        val dateiId = audioManager.state.value.activeFileId.orEmpty()
        val anns = annotationManager.state.value.annotations.filter { it.audioFileId == dateiId || it.audioFileId.isEmpty() }
        return _listenFilter.value.anwenden(anns).sortedBy { it.startTimeSec }
    }

    private fun aktiveAnnotationId(): String? = annotationManager.state.value.activeAnnotationId

    /** Annotation waehlen und mit Vor-/Nachlauf ins Bild holen. */
    private fun springeZu(ann: Annotation) {
        selectAnnotation(ann.id)
        val settings = ch.etasystems.amsel.data.SettingsStore.load()
        spectrogramManager.zoomToRange(
            (ann.startTimeSec - settings.eventPrerollSec).coerceAtLeast(0f),
            ann.endTimeSec + settings.eventPostrollSec
        )
    }

    /** Zur vorherigen Annotation springen (zeitlich sortiert, zyklisch, nur gefilterte) */
    fun previousAnnotation() {
        val anns = sprungListe()
        if (anns.isEmpty()) return
        val currentIdx = anns.indexOfFirst { it.id == aktiveAnnotationId() }
        springeZu(anns[if (currentIdx > 0) currentIdx - 1 else anns.lastIndex])
    }

    /** Zur naechsten Annotation springen (zeitlich sortiert, zyklisch, nur gefilterte) */
    fun nextAnnotation() {
        val anns = sprungListe()
        if (anns.isEmpty()) return
        val currentIdx = anns.indexOfFirst { it.id == aktiveAnnotationId() }
        springeZu(anns[if (currentIdx < 0 || currentIdx >= anns.lastIndex) 0 else currentIdx + 1])
    }

    /**
     * Schnellkontrolle: aktive Erkennung bestaetigen ([bestaetigen] = true, Taste J) oder verwerfen
     * (Taste N) und zur naechsten im Listenfilter springen. Mit Mehrfachauswahl gilt es fuer alle
     * gewaehlten, ohne Sprung.
     */
    fun pruefenUndWeiter(bestaetigen: Boolean) {
        if (annotationManager.state.value.selectedAnnotationIds.isNotEmpty()) {
            if (bestaetigen) verifySelected() else rejectSelected()
            return
        }
        val aktivId = aktiveAnnotationId() ?: return nextAnnotation()
        val vorher = sprungListe()
        if (bestaetigen) verifyAnnotation(aktivId) else rejectAnnotation(aktivId)
        // Naechste: die auf die aktive folgende, die den Filter nach der Aenderung noch passiert
        val danach = sprungListe()
        val ziel = ListenSprung.naechste(vorher, danach, aktivId) ?: return
        springeZu(ziel)
    }

    // ====================================================================
    // Panel-Keyboard-Navigation
    // ====================================================================

    /** Naechster Kandidat in der Kandidatenliste — TODO: eigenes Feature (kein activeCandidate-State). */
    fun nextCandidate() {
        // Noop — es gibt keinen "activeCandidate"-State im CandidatePanel
    }

    /** Vorheriger Kandidat in der Kandidatenliste — TODO: eigenes Feature (kein activeCandidate-State). */
    fun previousCandidate() {
        // Noop — es gibt keinen "activeCandidate"-State im CandidatePanel
    }

    /** Navigiert im Files-Panel aufwaerts (vorheriger Slice oder vorherige Datei). */
    fun navigateFilesPanelUp() {
        val activeId = audioManager.state.value.activeFileId ?: return
        val fileState = audioManager.state.value.loadedFiles[activeId] ?: return
        val sm = fileState.sliceManager

        if (sm != null && fileState.activeSliceIndex > 0) {
            // Vorheriger Slice
            selectSlice(fileState.activeSliceIndex - 1)
        } else {
            // Vorherige Datei
            val fileIds = audioManager.state.value.loadedFiles.keys.toList()
            val currentIdx = fileIds.indexOf(activeId)
            if (currentIdx > 0) {
                switchAudioFile(fileIds[currentIdx - 1])
            }
        }
    }

    /** Navigiert im Files-Panel abwaerts (naechster Slice oder naechste Datei). */
    fun navigateFilesPanelDown() {
        val activeId = audioManager.state.value.activeFileId ?: return
        val fileState = audioManager.state.value.loadedFiles[activeId] ?: return
        val sm = fileState.sliceManager

        if (sm != null && fileState.activeSliceIndex < sm.sliceCount - 1) {
            // Naechster Slice
            selectSlice(fileState.activeSliceIndex + 1)
        } else {
            // Naechste Datei
            val fileIds = audioManager.state.value.loadedFiles.keys.toList()
            val currentIdx = fileIds.indexOf(activeId)
            if (currentIdx < fileIds.size - 1) {
                switchAudioFile(fileIds[currentIdx + 1])
            }
        }
    }

    /** Auswahl aufheben */
    fun clearSelection() = annotationManager.clearSelection()

    /** Keine Markierung mehr aktiv (Escape); die Bereichsauswahl geht mit. */
    fun markierungAufheben() = annotationManager.aktiveAufheben()

    /** Undo (Platzhalter — TODO: vollstaendige Undo-Implementierung) */
    fun undo() {
        logger.info("TODO: Undo ist noch nicht implementiert")
    }

    // ====================================================================
    // U2: Kontextmenue-Aktionen
    // ====================================================================

    /** Neue Annotation an der angegebenen Zeitposition erstellen (±1s Breite) */
    fun createAnnotationAt(timeSec: Float) {
        val s = _uiState.value
        // Ungefiltert: Messwerte duerfen nicht von der Filtereinstellung abhaengen
        val data = s.originalZoomedData ?: s.zoomedSpectrogramData ?: return
        val startSec = (timeSec - 1f).coerceAtLeast(0f)
        val endSec = (timeSec + 1f).coerceAtMost(s.totalDurationSec)
        annotationManager.createAnnotationAtRange(startSec, endSec, data.fMin, data.fMax, spectrogramData = data)
    }

    /** Viewport auf eine bestimmte Zeit zentrieren */
    fun zoomToTime(timeSec: Float) {
        val s = _uiState.value
        val range = s.viewEndSec - s.viewStartSec
        if (range <= 0f) return
        val halfRange = range / 2f
        val newStart = (timeSec - halfRange).coerceAtLeast(0f)
        val newEnd = (newStart + range).coerceAtMost(s.totalDurationSec)
        spectrogramManager.zoomToRange(newEnd - range, newEnd)
    }

    /** Wiedergabe ab einer bestimmten Position starten — zoomt hin und startet Play */
    fun playFromTime(timeSec: Float) {
        // Viewport auf die Position zentrieren, dann ab der Position spielen. Vorher lief eine
        // schon laufende Wiedergabe an der alten Stelle weiter (nur die Ansicht sprang).
        val s = _uiState.value
        val range = s.viewEndSec - s.viewStartSec
        zoomToTime(timeSec)
        val ende = if (range > 0f) (timeSec + range / 2f).coerceAtMost(s.totalDurationSec) else s.totalDurationSec
        neuAbspielen(timeSec, ende)
    }

    /** BirdNET-Scan fuer den aktuell sichtbaren Bereich */
    fun scanBirdNetVisible() {
        // Vollscan nutzt den sichtbaren Bereich wenn keine Annotation aktiv
        val prevActiveId = _uiState.value.activeAnnotationId
        if (prevActiveId != null) {
            annotationManager.clearSelection()
        }
        classificationManager.fullScanBirdNet()
    }

    /** Zeitbereich einer Annotation abspielen — zoomt hin und startet Play */
    fun playRange(startSec: Float, endSec: Float) {
        spectrogramManager.zoomToRange(startSec, endSec)
        // Auch wenn schon etwas spielt: diesen Bereich (vorher sprang nur die Ansicht)
        neuAbspielen(startSec, endSec)
    }

    /** Region als WAV exportieren */
    fun exportRegionWav(startSec: Float, endSec: Float) {
        logger.info("TODO: exportRegionWav($startSec, $endSec) — muss in ExportManager implementiert werden")
    }

    /** Region als PNG exportieren */
    fun exportRegionPng(startSec: Float, endSec: Float) {
        logger.info("TODO: exportRegionPng($startSec, $endSec) — muss in ExportManager implementiert werden")
    }

    // ====================================================================
    // Lifecycle
    // ====================================================================

    fun dispose() {
        autoSaveProject()
        playbackManager.dispose()
        spectrogramManager.dispose()
        classificationManager.dispose()
        scope.cancel()
    }

}

/**
 * Die Einstellungen, von denen der Aufbau einer geladenen Audiodatei abhaengt (Dekodierung, Auffuellen
 * kurzer Aufnahmen, Slices, Uebersichts- und Zoom-Spektrogramm). Aendert sich keine davon, muss die
 * Datei nach "Einstellungen speichern" nicht neu geladen werden. Die Kanalwahl gehoert nicht dazu:
 * eine geladene Datei behaelt ihren Kanal.
 */
internal fun aufbauSchluessel(settings: ch.etasystems.amsel.data.AppSettings): String = listOf(
    settings.maxFrequencyHz, settings.minDisplayDurationSec, settings.shortFileStartPct,
    settings.sliceLengthMin, settings.sliceOverlapSec,
    settings.specWindowType, settings.specFftSize, settings.specHopFraction
).joinToString("|")

/** Ergebnis eines Stapel-Scans: Ausgang je gescannter Datei und Dateien, die nicht geladen werden konnten. */
data class StapelScanErgebnis(
    val ausgaenge: List<Pair<String, ScanAusgang>>,
    val ausgelassen: List<String>
) {
    val erkennungen: Int get() = ausgaenge.sumOf { it.second.erkennungen }
    val fehler: List<String> get() = ausgaenge.mapNotNull { (n, a) -> a.fehler?.let { "$n: $it" } }
    val modellFehlt: Boolean get() = ausgaenge.any { it.second.modellFehlt }
}
