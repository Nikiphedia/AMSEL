package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.annotation.MatchResult
import ch.etasystems.amsel.core.annotation.SpeciesCandidate
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.core.audio.PerformanceLog
import ch.etasystems.amsel.core.audio.PcmCacheFile
import ch.etasystems.amsel.core.classifier.BirdNetBridge
import ch.etasystems.amsel.core.classifier.ClassifierResult
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import ch.etasystems.amsel.core.filter.FilterConfig
import ch.etasystems.amsel.core.model.VolumePoint
import ch.etasystems.amsel.core.model.gainAtTime
import ch.etasystems.amsel.core.model.gainDbToLinear
import ch.etasystems.amsel.core.similarity.SimilarityEngine
import ch.etasystems.amsel.core.similarity.SimilarityMetric
import ch.etasystems.amsel.core.spectrogram.MelFilterbank
import ch.etasystems.amsel.core.spectrogram.SpectrogramData
import ch.etasystems.amsel.data.AppSettings
import ch.etasystems.amsel.data.RegionSetRegistry
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.data.api.XenoCantoApi
import ch.etasystems.amsel.data.reference.ReferenceDownloader
import ch.etasystems.amsel.data.reference.ReferenceLibrary
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Lazy-Zugriff auf Audio- und Spektrogramm-Daten fuer Klassifizierung.
 * Vermeidet direkte Abhaengigkeiten zu AudioManager/SpectrogramManager.
 */
data class ClassificationAudioProvider(
    val audioFile: () -> File?,
    val audioSegment: () -> AudioSegment?,
    val pcmCache: () -> PcmCacheFile?,
    val volumeEnvelope: () -> List<VolumePoint>,
    val volumeEnvelopeActive: () -> Boolean,
    val filterConfig: () -> FilterConfig,
    val maxFreqHz: () -> Float,
    val totalDurationSec: () -> Float,
    val viewStartSec: () -> Float,
    val viewEndSec: () -> Float,
    val zoomedSpectrogramData: () -> SpectrogramData?,
    /** Ungefilterte Zoom-Daten fuer die Messwerte je Annotation (unabhaengig vom Filter). */
    val messwertDaten: () -> SpectrogramData? = zoomedSpectrogramData,
    /** Nach dem Scan: Messwerte aller Scan-Annotationen, auch ausserhalb der Zoom-Ansicht. */
    val messwerteNachScan: suspend (List<Annotation>) -> Unit = {},
    val annotations: () -> List<Annotation>,
    val activeAnnotation: () -> Annotation?,
    val activeAnnotationId: () -> String?,
    val sliceManager: () -> ch.etasystems.amsel.core.audio.SliceManager?,
    val audioSampleRate: () -> Int,
    val activeAudioFileId: () -> String = { "" },
    /** Kanalzahl der Quelldatei (Mehrkanal-Scan) */
    val kanaele: () -> Int = { 1 },
    /** Beim Laden als gestoert erkannte Kanaele (ab 1): der Mehrkanal-Scan laesst sie aus */
    val gestoerteKanaele: () -> List<Int> = { emptyList() },
    /** Beginn der aktiven Aufnahme (Datum/Zeit der Metadaten) fuer die Saison der Artenliste; null = unbekannt */
    val aufnahmeBeginn: () -> java.time.LocalDateTime? = { null },
    /** Quelle einer beliebigen geladenen Datei (fuer "Alle geladenen Dateien scannen"); null = nicht geladen */
    val scanQuelle: (dateiId: String) -> ScanQuelle? = { null }
)

/**
 * Was ein Scan von seiner Datei braucht, beim Start festgehalten. Vorher las der Scan je Abschnitt
 * Audio und Datei-Id der gerade aktiven Datei: ein Dateiwechsel mitten im Scan las den Rest aus der
 * anderen Datei, darum war der Wechsel waehrend eines Scans gesperrt.
 */
data class ScanQuelle(
    val dateiId: String,
    val audioFile: File?,
    val audioSegment: AudioSegment?,
    val pcmCache: PcmCacheFile?,
    val dauerSek: Float,
    val sliceManager: ch.etasystems.amsel.core.audio.SliceManager?,
    val kanaele: Int = 1,
    val gestoerteKanaele: List<Int> = emptyList(),
    val aufnahmeBeginn: java.time.LocalDateTime? = null
)

/**
 * Verwaltet BirdNET-Klassifizierung, Similarity-Suche, Event-Detection und Download-Management.
 * Erstellt Annotationen ueber den AnnotationManager (direkte Referenz).
 *
 * Callbacks:
 * - onStateChanged: State-Bridge in CompareUiState aktualisieren
 * - onStatusUpdate: statusText und/oder sidebarStatus aktualisieren (null = unveraendert)
 * - onProcessingChanged: isProcessing-Flag im ViewModel setzen
 * - onAuditEntry: Eintrag im Audit-Trail erstellen
 * - onDirtyChanged: Projekt als geaendert markieren
 * - onZoomToRange: Viewport auf Zeitbereich zoomen
 */
class ClassificationManager(
    private val audioData: ClassificationAudioProvider,
    private val annotationManager: AnnotationManager,
    private val xenoCantoApi: XenoCantoApi,
    private val referenceLibrary: ReferenceLibrary,
    private val referenceDownloader: ReferenceDownloader,
    var similarityEngine: SimilarityEngine,
    private val onStateChanged: () -> Unit = {},
    private val onStatusUpdate: (statusText: String?, sidebarStatus: String?) -> Unit = { _, _ -> },
    private val onProcessingChanged: (Boolean) -> Unit = {},
    private val onAuditEntry: (action: String, details: String) -> Unit = { _, _ -> },
    private val onDirtyChanged: () -> Unit = {},
    private val onZoomToRange: (startSec: Float, endSec: Float) -> Unit = { _, _ -> }
) {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /**
     * ONNX-Classifier gemaess Auswahl im Modell-Dialog (BirdNET V3 oder Perch v2).
     * Wird neu erzeugt, wenn die Auswahl wechselt; waehrend eines Scans bleibt das laufende Modell.
     * Die Python-Bridge ist Rueckfall nur fuer BirdNET.
     */
    private var klassifikator: OnnxBirdNetV3? = null
    private var klassifikatorDatei: String? = null
    private val klassifikatorSperre = Any()
    private val onnxClassifier: OnnxBirdNetV3
        get() = synchronized(klassifikatorSperre) {
            val einstellungen = SettingsStore.load()
            val gewaehlt = einstellungen.activeModelFilename
            // GPU-Einstellung gehoert zum Schluessel: Umschalten legt die Session neu an
            val schluessel = "$gewaehlt|gpu=${einstellungen.gpuInferenz}|${einstellungen.gpuBibliothekOrdner}"
            val aktuell = klassifikator
            if (aktuell != null && (schluessel == klassifikatorDatei || _isBackgroundScanning.value)) return aktuell
            if (aktuell != null) schliessenWennFrei(aktuell)
            OnnxBirdNetV3.fuerAuswahl(gewaehlt).also {
                klassifikator = it
                klassifikatorDatei = schluessel
            }
        }

    /**
     * Klassifikatoren, die gerade rechnen. Ein Modellwechsel (oder das Schliessen der App) schliesst
     * einen solchen erst nach dem letzten Aufruf: sonst liefe ein Scan oder eine Schnell-Bestimmung
     * auf eine geschlossene ONNX-Session.
     */
    private val ausleihe = ch.etasystems.amsel.core.classifier.Ausleihe<OnnxBirdNetV3> { it.close() }

    /** Schliesst [k] sofort, oder nach dem letzten laufenden Aufruf. */
    private fun schliessenWennFrei(k: OnnxBirdNetV3) = ausleihe.ausmustern(k)

    /** Fuehrt [block] mit dem aktuellen Klassifikator aus; er bleibt bis zum Ende offen. */
    private inline fun <T> mitKlassifikator(block: (OnnxBirdNetV3) -> T): T {
        // Holen und Ausleihen unter derselben Sperre: dazwischen darf kein Wechsel ihn schliessen
        val k = synchronized(klassifikatorSperre) { onnxClassifier.also { ausleihe.ausleihen(it) } }
        try {
            return block(k)
        } finally {
            ausleihe.zurueckgeben(k)
        }
    }

    /** Laeuft gerade ein Hintergrund-Scan? */
    private val _isBackgroundScanning = MutableStateFlow(false)
    val isBackgroundScanning: StateFlow<Boolean> = _isBackgroundScanning.asStateFlow()

    /** Laufende Anzahl erkannter Events (fuer Live-Zaehler) */
    private val _scanDetectionCount = MutableStateFlow(0)
    val scanDetectionCount: StateFlow<Int> = _scanDetectionCount.asStateFlow()

    /** Stand des laufenden Scans (Anteil, Abschnitt, Treffer, Restzeit); null = kein Scan */
    private val _scanFortschritt = MutableStateFlow<ch.etasystems.amsel.core.classifier.ScanFortschritt?>(null)
    val scanFortschritt: StateFlow<ch.etasystems.amsel.core.classifier.ScanFortschritt?> = _scanFortschritt.asStateFlow()

    /**
     * Ausgang des letzten Scans, fuer den Stapel: wie viele Erkennungen, oder warum es keine gibt.
     * Vorher meldete ein gescheiterter Scan (kein Modell, Python fehlt, Fehler) nur in der Statuszeile;
     * der Stapel schrieb "gescannt" und speicherte leere Projekte.
     */
    @Volatile
    private var letzterAusgang: ScanAusgang? = null

    /** Laufenden Scan abbrechen. Was schon gerechnet und angezeigt ist, bleibt. */
    fun scanAbbrechen() {
        val alle = alleJob?.takeIf { it.isActive }
        val job = backgroundScanJob?.takeIf { it.isActive }
        if (alle == null && job == null) return
        alle?.cancel()
        job?.cancel()
        onStatusUpdate("Scan abgebrochen: bereits gefundene Erkennungen bleiben", "")
    }

    /** Job des aktuellen Scans (fuer Abbruch bei Neustart) */
    @Volatile
    private var backgroundScanJob: Job? = null

    /** Lauf "Alle geladenen Dateien scannen": startet die Scans der Dateien nacheinander */
    @Volatile
    private var alleJob: Job? = null

    /** true, solange ein Scan rechnet (beide Phasen, auch der Lauf ueber alle Dateien). */
    fun scanLaeuft(): Boolean = backgroundScanJob?.isActive == true || alleJob?.isActive == true

    /** true, solange der Lauf ueber alle Dateien laeuft: ein weiterer Scan wuerde ihn stoeren. */
    private fun alleLaufen(): Boolean {
        if (alleJob?.isActive != true) return false
        onStatusUpdate("Scan aller Dateien läuft: erst abwarten oder abbrechen", null)
        return true
    }

    /** Die aktive Datei als Scan-Quelle (F5, Kontextmenue, Stapel). */
    private fun aktiveQuelle() = ScanQuelle(
        dateiId = audioData.activeAudioFileId(),
        audioFile = audioData.audioFile(),
        audioSegment = audioData.audioSegment(),
        pcmCache = audioData.pcmCache(),
        dauerSek = audioData.totalDurationSec(),
        sliceManager = audioData.sliceManager(),
        kanaele = audioData.kanaele(),
        gestoerteKanaele = audioData.gestoerteKanaele(),
        aufnahmeBeginn = audioData.aufnahmeBeginn()
    )

    /**
     * Alle geladenen Dateien nacheinander ganz scannen, im Hintergrund: die Oberflaeche bleibt frei,
     * Dateien wechseln und anhoeren geht weiter. Gleichzeitig rechnen braechte kein Tempo, das Modell
     * nutzt schon alle Prozessorkerne.
     * @param dateiIds in dieser Reihenfolge; nicht (mehr) geladene werden ausgelassen
     */
    fun alleScannen(dateiIds: List<String>, auchAeltereScans: Boolean) {
        if (scanLaeuft()) {
            onStatusUpdate("Es läuft schon ein Scan: erst abwarten oder abbrechen", null)
            return
        }
        if (dateiIds.isEmpty()) return
        alleJob = scope.launch {
            var erkennungen = 0
            var gescannt = 0
            val fehler = mutableListOf<String>()
            try {
                for ((i, id) in dateiIds.withIndex()) {
                    ensureActive()
                    val quelle = audioData.scanQuelle(id) ?: continue
                    ersetzeAeltereScans = auchAeltereScans
                    letzterAusgang = null
                    // Frueh gescheitert (kein Audio, kein Modell): kein Job, der Ausgang steht schon fest
                    scanBirdNetInternal(null, ganzeDatei = true, vorgabe = quelle, dateiZaehler = (i + 1) to dateiIds.size)?.join()
                    ensureActive()
                    val a = letzterAusgang
                    val name = quelle.audioFile?.name ?: id
                    when {
                        a == null -> fehler += "$name: nicht gestartet"
                        a.fehler != null -> fehler += "$name: ${a.fehler}"
                        else -> { gescannt++; erkennungen += a.erkennungen }
                    }
                    // Ohne Modell scheitert jede weitere Datei gleich
                    if (a?.modellFehlt == true) break
                }
                onStatusUpdate(
                    "Alle Dateien gescannt: $erkennungen Erkennungen in $gescannt von ${dateiIds.size} Dateien" +
                        (if (fehler.isNotEmpty()) " — Fehler: " + fehler.joinToString("; ") else ""),
                    ""
                )
                PerformanceLog.eintrag("Alle Dateien gescannt: $gescannt von ${dateiIds.size}, $erkennungen Erkennungen, ${fehler.size} Fehler")
            } catch (e: CancellationException) {
                // Abbruch: auch den Scan der laufenden Datei beenden
                backgroundScanJob?.cancel()
                throw e
            }
        }
    }

    data class State(
        val isSearching: Boolean = false,
        val searchProgress: Float = 0f,
        val showApiKeyDialog: Boolean = false,
        val hasApiKey: Boolean = false,
        val showDownloadDialog: Boolean = false,
        val downloadProgress: ReferenceDownloader.DownloadProgress = ReferenceDownloader.DownloadProgress(),
        val referenceSpeciesCount: Int = 0,
        val referenceRecordingCount: Int = 0
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Download-Fortschritt beobachten
        scope.launch {
            referenceDownloader.progress.collect { progress ->
                _state.update {
                    it.copy(
                        downloadProgress = progress,
                        referenceRecordingCount = referenceLibrary.getRecordingCount(),
                        referenceSpeciesCount = referenceLibrary.getSpeciesCount()
                    )
                }
                onStateChanged()
            }
        }

        // Referenz-Statistik initial laden
        _state.update {
            it.copy(
                referenceRecordingCount = referenceLibrary.getRecordingCount(),
                referenceSpeciesCount = referenceLibrary.getSpeciesCount()
            )
        }
    }

    /** Initialisiert hasApiKey aus Settings (aufgerufen nach Konstruktion). */
    fun initApiKeyState(hasKey: Boolean) {
        _state.update { it.copy(hasApiKey = hasKey) }
        onStateChanged()
    }

    // ====================================================================
    // Referenz-Arten-Liste
    // ====================================================================

    /** Gibt die Liste aller Referenz-Arten zurueck (wissenschaftliche Namen) */
    fun getReferenceSpeciesList(): List<String> = referenceLibrary.getSpeciesList()

    // ====================================================================
    // Similarity-Suche (Referenz-Sonogramme)
    // ====================================================================

    /**
     * Vergleich: Sucht Referenz-Sonogramme in der Offline-DB fuer die aktive Annotation/Art.
     * Strategie: Art-Name aus Annotation extrahieren → Cache nach dieser Art durchsuchen
     * → Sonogramme als Referenz anzeigen.
     * Falls keine Art bekannt: BirdNET schnell auf den Bereich anwenden.
     */
    fun searchSimilar(speciesQuery: String = "") {
        val audioFile = audioData.audioFile()
        val audioSegment = audioData.audioSegment()
        if (audioFile == null && audioSegment == null) {
            onStatusUpdate("Kein Audio -- zuerst Datei importieren", null)
            return
        }

        scope.launch {
            _state.update { it.copy(isSearching = true, searchProgress = 0f) }
            onStateChanged()
            onStatusUpdate(null, "Suche Referenz-Sonogramme...")

            try {
                // 1. Art bestimmen: aus Annotation-Label oder per BirdNET
                val ann = audioData.activeAnnotation()
                var speciesName = speciesQuery

                // Art aus BirdNET-Label extrahieren ("Fringilla coelebs_Common Chaffinch (96%)")
                if (speciesName.isBlank() && ann != null) {
                    val label = ann.label
                    logger.debug("[searchSimilar] activeAnnotation: id={}, label='{}'", ann.id, label)
                    val isGeneric = label.startsWith("Markierung") || label.startsWith("Zoom") ||
                        label.startsWith("Singvogel") || label.startsWith("Grossvogel") ||
                        label.startsWith("Insekt") || label.startsWith("Fledermaus")
                    if (!isGeneric) {
                        if (label.contains("_")) {
                            // Format mit Common Name: "Fringilla coelebs_Common Chaffinch (96%)"
                            val sciName = label.substringBefore("_").trim()
                            val enName = label.substringAfter("_", "")
                                .replace(Regex("\\s*\\(\\d+%\\)"), "").trim()
                            speciesName = sciName.ifBlank { enName }
                        } else {
                            // Nur wissenschaftlicher Name: "Turdus philomelos (40%)"
                            val cleaned = label.replace(Regex("\\s*\\(\\d+%\\)\\s*$"), "").trim()
                            if (cleaned.contains(" ")) {
                                speciesName = cleaned
                            }
                        }
                    }
                }

                logger.debug("[searchSimilar] extracted speciesName: '{}'", speciesName)

                // Falls keine Art aus Label: Quick BirdNET nur auf Annotation-Region
                if (speciesName.isBlank() && (onnxClassifier.isAvailable() || BirdNetBridge.isAvailable())) {
                    onStatusUpdate("BirdNET identifiziert Art...", null)
                    val fullSegment = audioData.audioSegment()
                    val settings = SettingsStore.load()
                    // Nur den Bereich der aktiven Annotation analysieren, nicht das gesamte Audio
                    val segment = if (ann != null && fullSegment != null) {
                        fullSegment.subRangeSec(ann.startTimeSec, ann.endTimeSec)
                    } else {
                        fullSegment
                    }
                    if (segment != null) {
                        val results = try {
                            mitKlassifikator { k ->
                                if (k.isAvailable()) {
                                    k.classify(
                                        samples = segment.samples,
                                        sampleRate = segment.sampleRate,
                                        minConfidence = settings.birdnetMinConf,
                                        topN = 5
                                    )
                                } else { null }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.warn("ONNX Quick-ID fehlgeschlagen: {}", e.message)
                            null
                        }

                        if (results != null && results.isNotEmpty()) {
                            speciesName = results.first().scientificName.ifBlank { results.first().species }
                        } else if (BirdNetBridge.isAvailable() && audioFile != null) {
                            val pyResults = BirdNetBridge.classifyFile(audioFile, topN = 5,
                                lat = settings.locationLat, lon = settings.locationLon,
                                minConf = settings.birdnetMinConf)
                            if (pyResults.isNotEmpty()) {
                                speciesName = pyResults.first().scientificName.ifBlank { pyResults.first().species }
                            }
                        }
                    }
                }

                if (speciesName.isBlank()) {
                    _state.update { it.copy(isSearching = false) }
                    onStateChanged()
                    onStatusUpdate("Keine Art erkannt — zuerst BirdNET Scan durchführen", null)
                    return@launch
                }

                // Art-Name normalisieren: BirdNET V3 liefert "Parus major_Great Tit"
                val sciName = speciesName.substringBefore("_").trim()
                logger.debug("[Vergleich] sciName='{}'", sciName)
                logger.debug("[Vergleich] Referenzbibliothek hat {} Arten", referenceLibrary.getSpeciesCount())

                _state.update { it.copy(searchProgress = 0.3f) }
                onStateChanged()
                onStatusUpdate("Suche $sciName in Referenzbibliothek...", null)

                // 2. Referenzbibliothek nach Sonogrammen dieser Art durchsuchen (exakt + fuzzy)
                val qualitySettings = SettingsStore.load()
                val regionSetId = qualitySettings.activeRegionSet
                val rawRefCount = referenceLibrary.getRecordingsForSpecies(sciName).size
                logger.debug("[searchSimilar] referenceLibrary raw results for '{}': {}", sciName, rawRefCount)
                var refRecordings = referenceLibrary.getRecordingsForSpecies(sciName)
                    .filter { rec ->
                        // Artenset-Filter: nur Referenzen von Arten im aktiven Set anzeigen
                        RegionSetRegistry.isSpeciesInSet(regionSetId, rec.scientificName)
                    }
                    .filter { rec ->
                        val q = rec.qualitaet
                        if (q.isBlank()) true
                        else {
                            val qOrder = listOf("A", "B", "C", "D", "E")
                            val recIdx = qOrder.indexOf(q.uppercase())
                            val minIdx = qOrder.indexOf(qualitySettings.referenceMinQualityDisplay.uppercase())
                            recIdx in 0..minIdx
                        }
                    }
                if (refRecordings.isEmpty()) {
                    // Fuzzy: enthaelt-Suche
                    val matchingSpecies = referenceLibrary.searchSpecies(sciName)
                    refRecordings = matchingSpecies.flatMap { referenceLibrary.getRecordingsForSpecies(it) }
                    logger.debug("[Vergleich] Fuzzy: {} Eintraege", refRecordings.size)
                } else {
                    logger.debug("[Vergleich] Exakt: {} Eintraege", refRecordings.size)
                }
                _state.update { it.copy(searchProgress = 0.6f) }
                onStateChanged()

                if (refRecordings.isEmpty()) {
                    // Genus-Suche als Fallback
                    val genus = sciName.split(" ").firstOrNull() ?: sciName
                    val genusRecordings = referenceLibrary.searchSpecies(genus)
                        .flatMap { referenceLibrary.getRecordingsForSpecies(it) }

                    if (genusRecordings.isEmpty()) {
                        _state.update { it.copy(isSearching = false, searchProgress = 0f) }
                        onStateChanged()
                        onStatusUpdate(null, "Keine Referenz-Sonogramme für $sciName. Download starten?")
                        return@launch
                    }
                    refRecordings = genusRecordings
                }

                // 3. MatchResults erstellen (Sonogramm-Pfade als Referenz)
                logger.debug("[Vergleich] Erstelle {} MatchResults", refRecordings.size.coerceAtMost(15))
                val matchResults = refRecordings.take(15).mapIndexed { idx, rec ->
                    logger.debug("[Vergleich] #{}: {} pngFile={} exists={}", idx, rec.id, rec.pngFile?.absolutePath, rec.pngFile?.exists())
                    MatchResult(
                        recordingId = rec.id,
                        species = "",
                        scientificName = rec.scientificName,
                        sonogramUrl = rec.pngFile?.absolutePath ?: "",
                        audioUrl = rec.wavFile?.absolutePath ?: "",
                        quality = rec.qualitaet,
                        country = "",
                        similarity = 1f - (idx * 0.02f),
                        type = rec.typ
                    )
                }

                // 4. In Annotation speichern + Referenz anzeigen
                val targetId = ann?.id ?: audioData.activeAnnotationId()
                if (targetId != null) {
                    annotationManager.updateAnnotationMatchResults(targetId, matchResults)
                }
                if (matchResults.isNotEmpty()) {
                    annotationManager.selectMatchResult(matchResults.first())
                }
                _state.update { it.copy(isSearching = false, searchProgress = 0f) }
                onStateChanged()
                onStatusUpdate(audioData.audioFile()?.name ?: "", null)

            } catch (e: CancellationException) {
                // Abbruch ist kein Fehler: Zustand zuruecksetzen und weiterreichen
                _state.update { it.copy(isSearching = false, searchProgress = 0f) }
                onStateChanged()
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isSearching = false, searchProgress = 0f) }
                onStateChanged()
                onStatusUpdate("Vergleichsfehler: ${e.message}", null)
            }
        }
    }

    // ====================================================================
    // Full-File BirdNET Scan
    // ====================================================================

    /**
     * Sendet Audio an BirdNET und erstellt Annotationen.
     * Bei SliceManager: slice-weise Verarbeitung mit Overlap-Deduplizierung.
     * Bei aktiver Annotation: nur diesen Bereich analysieren.
     */
    fun fullScanBirdNet() = scanStarten(regionAnnotationId = null)

    /**
     * Voller Scan nach der Nachfrage (Modell ist dann schon in den Einstellungen gewaehlt).
     * @param auchAeltereScans aeltere AMSEL-Scans ohne Modellangabe mit ersetzen
     */
    fun fullScanBirdNet(auchAeltereScans: Boolean) {
        ersetzeAeltereScans = auchAeltereScans
        // Immer die ganze Datei: die Nachfrage zeigt "Scan: <Datei>". Vorher rechnete der Scan nur
        // den Bereich der aktiven Markierung (nach einem Scan ist immer eine aktiv: 3 s statt 1 h).
        scanStarten(regionAnnotationId = null, ganzeDatei = true)
    }

    /**
     * Fuer den Stapel: ganzen Scan der aktiven Datei starten und warten, bis er fertig ist
     * (auch die Hintergrund-Abschnitte und die Messwerte). Eine aktive Annotation wuerde den
     * Scan auf ihren Bereich beschraenken, darum wird die Auswahl vorher aufgehoben.
     */
    suspend fun scanUndWarten(auchAeltereScans: Boolean): ScanAusgang {
        if (alleLaufen()) return ScanAusgang(0, "Scan aller Dateien im Hauptfenster läuft")
        annotationManager.aktiveAufheben()
        // Der Zustand der Oberflaeche zieht verzoegert nach; der Scan liest die aktive Annotation dort
        withTimeoutOrNull(2_000) { while (audioData.activeAnnotation() != null) delay(20) }
        ersetzeAeltereScans = auchAeltereScans
        letzterAusgang = null
        // Frueh gescheitert (kein Audio, kein Modell): kein eigener Job; nicht auf einen aelteren warten
        val job = withContext(Dispatchers.IO) { scanBirdNetInternal(regionAnnotationId = null, ganzeDatei = true) }
        job?.join()
        return letzterAusgang ?: ScanAusgang(0, "Scan nicht gestartet")
    }

    /** Gilt fuer den naechsten Scan: aeltere Scans ohne Modellangabe ersetzen (siehe [ScanHerkunft]). */
    @Volatile
    private var ersetzeAeltereScans = true

    /**
     * Startet den Scan, ohne den Aufrufer (Oberflaeche: F5, Kontextmenue) zu blockieren.
     * Ohne ONNX-Modell prueft [scanBirdNetInternal] Python; das gehoert in den Hintergrund.
     */
    private fun scanStarten(regionAnnotationId: String?, ganzeDatei: Boolean = false) {
        if (alleLaufen()) return
        if (onnxClassifier.isAvailable()) {
            scanBirdNetInternal(regionAnnotationId, ganzeDatei)
            return
        }
        if (!analyseStartLaeuft.compareAndSet(false, true)) return
        onStatusUpdate("Prüfe BirdNET (Python)...", null)
        scope.launch {
            try {
                scanBirdNetInternal(regionAnnotationId, ganzeDatei)
            } finally {
                analyseStartLaeuft.set(false)
            }
        }
    }

    /** true, solange eine Python-Pruefung vor dem Scan laeuft (weitere Ausloeser zaehlen nicht). */
    private val analyseStartLaeuft = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Knopf "Analyse starten": BirdNET-Scan, wenn ein Klassifikator da ist, sonst die lokale
     * Event-Erkennung.
     *
     * Die Python-Pruefung (`BirdNetBridge.isAvailable`) startet beim ersten Mal Python mit
     * birdnetlib und dauert Sekunden (gemessen: 7 s). Sie darf nicht im Oberflaechen-Thread
     * laufen: das Fenster stand so lange still, der Klick schien wirkungslos, und jeder weitere
     * Klick startete danach einen eigenen Scan. Mit ONNX-Modell wird sie gar nicht gebraucht.
     */
    fun analyseStarten() {
        if (alleLaufen()) return
        if (onnxClassifier.isAvailable()) {
            fullScanBirdNet()
            return
        }
        if (!analyseStartLaeuft.compareAndSet(false, true)) return
        onStatusUpdate("Prüfe BirdNET (Python)...", null)
        scope.launch {
            try {
                if (BirdNetBridge.isAvailable()) scanBirdNetInternal(regionAnnotationId = null) else detectEvents()
            } finally {
                analyseStartLaeuft.set(false)
            }
        }
    }

    /**
     * BirdNET-Analyse fuer den Zeitbereich einer bestimmten Annotation.
     * Wird durch Rechtsklick auf eine Markierung ausgeloest.
     */
    fun scanBirdNetRegion(annotationId: String) = scanStarten(regionAnnotationId = annotationId)

    /**
     * @param regionAnnotationId nur den Bereich dieser Markierung (Kontextmenue)
     * @param ganzeDatei true = ganze Datei, auch wenn eine Markierung aktiv ist (Scan-Nachfrage, Stapel);
     *   false = Bereich der aktiven Markierung, falls eine aktiv ist
     * @param vorgabe diese Datei im Hintergrund scannen ("Alle geladenen Dateien"): Oberflaeche nicht
     *   sperren, nicht zoomen, keine Markierung waehlen; null = die aktive Datei wie bisher
     * @param dateiZaehler (Nummer, Anzahl) fuer die Fortschrittsanzeige beim Lauf ueber alle Dateien
     * @return Job des Scans; null, wenn er gar nicht startete (Ausgang steht dann in [letzterAusgang])
     */
    private fun scanBirdNetInternal(
        regionAnnotationId: String?,
        ganzeDatei: Boolean = false,
        vorgabe: ScanQuelle? = null,
        dateiZaehler: Pair<Int, Int>? = null
    ): Job? {
        val quelle = vorgabe ?: aktiveQuelle()
        val imHintergrund = vorgabe != null
        val audioFile = quelle.audioFile
        val segment = quelle.audioSegment
        if (audioFile == null && segment == null) {
            onStatusUpdate("Kein Audio -- zuerst Datei importieren", null)
            letzterAusgang = ScanAusgang(0, "kein Audio geladen")
            return null
        }

        if (!onnxClassifier.isAvailable() && !BirdNetBridge.isAvailable()) {
            logger.debug("[FullScan] Kein Classifier verfuegbar (weder ONNX noch Python-Bridge)")
            val grund = onnxClassifier.pruefen() ?: "Modell nicht verfügbar"
            onStatusUpdate("BirdNET nicht verfügbar ($grund) — ONNX-Modell mit Labels in den Modellordner legen oder Python + birdnetlib installieren", null)
            letzterAusgang = ScanAusgang(0, "Modell nicht verfügbar: $grund", modellFehlt = true)
            return null
        }

        // Laufenden Hintergrund-Scan abbrechen
        backgroundScanJob?.cancel()
        backgroundScanJob = null
        _isBackgroundScanning.value = false

        // Scan-Bereich bestimmen
        val annotations = audioData.annotations()
        val totalDurationSec = quelle.dauerSek
        val scanStart: Float?
        val scanEnd: Float?
        if (regionAnnotationId != null) {
            val ann = annotations.find { it.id == regionAnnotationId } ?: return null
            val annDuration = ann.endTimeSec - ann.startTimeSec
            if (annDuration >= 3f) {
                scanStart = ann.startTimeSec
                scanEnd = ann.endTimeSec
            } else {
                val pad = (3f - annDuration) / 2f
                scanStart = (ann.startTimeSec - pad).coerceAtLeast(0f)
                scanEnd = (ann.endTimeSec + pad).coerceAtMost(totalDurationSec)
            }
            annotationManager.selectAnnotation(regionAnnotationId)
        } else {
            val activeAnn = if (ganzeDatei || imHintergrund) null else audioData.activeAnnotation()
            scanStart = activeAnn?.startTimeSec
            scanEnd = activeAnn?.endTimeSec
        }

        val sm = quelle.sliceManager
        logger.debug("[FullScan] Start: file={}, slices={}, duration={}s", audioFile?.name, sm?.sliceCount, totalDurationSec)

        // Ersetzt werden nur offene Erkennungen desselben Modells in dieser Datei (ScanHerkunft)
        val dateiId = quelle.dateiId
        // Die gescannte Datei ist (noch) die angezeigte: nur dann Zoom, Auswahl und Messwerte aus der Ansicht
        fun istAngezeigt() = audioData.activeAudioFileId() == dateiId
        fun messDaten() = if (istAngezeigt()) audioData.messwertDaten() else null
        fun zeigen() = !imHintergrund && istAngezeigt()
        // Oberflaeche nur sperren und freigeben, wenn dieser Scan sie gesperrt hat
        fun oberflaeche(gesperrt: Boolean) { if (!imHintergrund) onProcessingChanged(gesperrt) }
        val scanArt = if (onnxClassifier.isAvailable()) onnxClassifier.adapter.art
            else ch.etasystems.amsel.core.classifier.ModellAdapterTabelle.ART_BIRDNET_PYTHON
        val auchAeltere = ersetzeAeltereScans
        ersetzeAeltereScans = true
        val ersetzbar = { a: Annotation ->
            ch.etasystems.amsel.core.classifier.ScanHerkunft.ersetzbar(a, dateiId, audioData.activeAudioFileId(), scanArt, auchAeltere)
        }
        // Schon gerechnete Abschnitte. Zwischenstaende ersetzen alte offene Erkennungen nur dort:
        // bricht man einen erneuten Scan ab, bleiben die des frueheren Scans in den uebrigen Abschnitten
        // (vorher waren sie nach Phase 1 in der ganzen Datei weg)
        val gerechnet = java.util.concurrent.CopyOnWriteArrayList<Pair<Float, Float>>()
        fun nichtGerechnet(a: Annotation) = gerechnet.none { (von, bis) -> a.startTimeSec < bis && a.endTimeSec > von }
        fun ohneDoppelte(neu: List<Annotation>): List<Annotation> =
            ch.etasystems.amsel.core.classifier.ScanHerkunft.ohneDoppelte(
                neu, annotationManager.state.value.annotations.filterNot(ersetzbar), dateiId, audioData.activeAudioFileId(), scanArt
            )

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val scanStartNano = System.nanoTime()
            // Ein neuer Scan oder reset() ersetzt backgroundScanJob: danach schreibt dieser (alte) Job
            // weder Fortschritt noch Ausgang noch "Oberflaeche frei" (sonst landete das im neuen Scan)
            val eigenerJob = coroutineContext[Job]
            fun aktuell() = backgroundScanJob === eigenerJob
            fun ausgang(a: ScanAusgang) { if (aktuell()) letzterAusgang = a }
            var ergebnisUebernommen = false
            PerformanceLog.eintrag(
                "Scan beginnt: ${audioFile?.name}, ${PerformanceLog.f1(totalDurationSec.toDouble())} s, " +
                    "Slices ${sm?.sliceCount ?: 1}, Bereich ${if (scanStart != null) "$scanStart-$scanEnd s" else "ganze Datei"}, " +
                    "Modell ${onnxClassifier.name}"
            )
            oberflaeche(true)
            onStatusUpdate("BirdNET analysiert...", null)
            // Fortschritt: ueber Abschnitte, sonst der gewaehlte Bereich in einem Stueck
            val abschnittsScan = sm != null && !sm.isSingleSlice && scanStart == null
            _scanFortschritt.value = ch.etasystems.amsel.core.classifier.ScanFortschritt(
                datei = audioFile?.name.orEmpty(),
                dateiNr = dateiZaehler?.first ?: 0,
                dateien = dateiZaehler?.second ?: 0,
                gesamtSek = if (abschnittsScan) sm!!.slices.sumOf { (it.endSec - it.startSec).toDouble() }.toFloat()
                    else (scanEnd ?: totalDurationSec) - (scanStart ?: 0f),
                erledigtSek = 0f,
                abschnitt = 1,
                abschnitte = if (abschnittsScan) sm!!.slices.size else 1,
                treffer = 0,
                startNano = scanStartNano
            )
            fun fortschritt(aendern: (ch.etasystems.amsel.core.classifier.ScanFortschritt) -> ch.etasystems.amsel.core.classifier.ScanFortschritt) {
                // Nur den eigenen Stand aendern, in einem Schritt (ein neuer Scan kann ihn gerade ersetzen)
                _scanFortschritt.update { f -> if (f != null && f.startNano == scanStartNano) aendern(f).copy(jetztNano = System.nanoTime()) else f }
            }

            try {
                val settings = SettingsStore.load()
                val filterConfig = audioData.filterConfig()
                val useFiltered = settings.birdnetUseFiltered && filterConfig.isActive

                val allResults = mutableListOf<ClassifierResult>()

                if (sm != null && !sm.isSingleSlice && scanStart == null) {
                    // ============================================================
                    // Zwei-Phasen Viewport-First Scan
                    // ============================================================

                    // Viewport-Position ermitteln
                    // (nur wenn die Datei angezeigt ist; sonst der erste Abschnitt)
                    val viewStart = if (zeigen()) audioData.viewStartSec() else -1f
                    val viewEnd = if (zeigen()) audioData.viewEndSec() else -1f

                    // Phase 1: Slice finden der den Viewport enthaelt
                    val viewportSliceIndex = sm.slices.indexOfFirst { slice ->
                        slice.startSec < viewEnd && slice.endSec > viewStart
                    }
                    val priorityIndex = if (viewportSliceIndex >= 0) viewportSliceIndex else 0

                    // Phase 1: Priority-Slice zuerst scannen
                    val prioritySlice = sm.slices[priorityIndex]
                    onStatusUpdate(
                        "BirdNET: ${prioritySlice.displayLabel()} (Viewport)...",
                        "Viewport-Slice..."
                    )
                    _scanDetectionCount.value = 0
                    logger.debug("[FullScan] Phase 1: Viewport-Slice {} ({}-{}s)", priorityIndex, prioritySlice.startSec, prioritySlice.endSec)

                    val priorityResults = analyzeAudioRange(
                        quelle,
                        settings, useFiltered, filterConfig,
                        prioritySlice.startSec, prioritySlice.endSec
                    )
                    ensureActive()
                    gerechnet += prioritySlice.startSec to prioritySlice.endSec
                    allResults.addAll(priorityResults)
                    _scanDetectionCount.value = priorityResults.size
                    fortschritt { it.copy(erledigtSek = prioritySlice.endSec - prioritySlice.startSec, treffer = allResults.size) }

                    // Phase 1: Sofort Ergebnisse anzeigen + UI freigeben
                    if (priorityResults.isNotEmpty()) {
                        val t0 = System.nanoTime()
                        val tempAnnotations = ohneDoppelte(createAnnotationsFromResultsQuick(priorityResults, allResults, quelle))
                        val anlegenMs = PerformanceLog.msSeit(t0)
                        annotationManager.mergeAnnotations(
                            keep = { ann -> !ersetzbar(ann) || nichtGerechnet(ann) },
                            newAnnotations = tempAnnotations,
                            activeId = if (zeigen()) tempAnnotations.firstOrNull()?.id else null,
                            spectrogramData = messDaten()
                        )
                        val uebernehmenMs = PerformanceLog.msSeit(t0) - anlegenMs
                        // Zoom auf erste Detektion (Liste kann nach Artenset und Doppelten leer sein)
                        tempAnnotations.firstOrNull()?.takeIf { zeigen() }?.let { first ->
                            val margin = (first.endTimeSec - first.startTimeSec) * 0.5f
                            onZoomToRange(
                                (first.startTimeSec - margin).coerceAtLeast(0f),
                                (first.endTimeSec + margin).coerceAtMost(totalDurationSec)
                            )
                        }
                        PerformanceLog.eintrag(
                            "  sichtbarer Slice: ${tempAnnotations.size} Annotationen anlegen ${PerformanceLog.f1(anlegenMs)} ms, " +
                                "uebernehmen mit Messwerten ${PerformanceLog.f1(uebernehmenMs)} ms, " +
                                "Zoom ausloesen ${PerformanceLog.f1(PerformanceLog.msSeit(t0) - anlegenMs - uebernehmenMs)} ms"
                        )
                    }
                    val t1 = System.nanoTime()
                    oberflaeche(false)  // UI FREIGEBEN nach Phase 1
                    PerformanceLog.eintrag("  Oberflaeche freigeben ${PerformanceLog.f1(PerformanceLog.msSeit(t1))} ms")
                    _isBackgroundScanning.value = true
                    logger.debug("[FullScan] Phase 1 fertig: {} Detektionen, UI freigegeben", priorityResults.size)
                    PerformanceLog.eintrag("Scan: sichtbarer Slice fertig und angezeigt nach ${PerformanceLog.f1(PerformanceLog.msSeit(scanStartNano))} ms")

                    // Phase 2: Restliche Slices im Hintergrund
                    val remainingSlices = sm.slices.filterIndexed { idx, _ -> idx != priorityIndex }
                    // Zwischenstand in der Liste nicht nach jedem Abschnitt: bei vielen Stunden Audio baut
                    // das jedes Mal alle Erkennungen neu auf und die Oberflaeche wird zaeh
                    var letzterZwischenstand = System.nanoTime()
                    for ((i, slice) in remainingSlices.withIndex()) {
                        // Coroutine-Cancellation pruefen
                        ensureActive()

                        onStatusUpdate(
                            "BirdNET (Hintergrund): ${_scanDetectionCount.value} Events, ${slice.displayLabel()} (${i + 1}/${remainingSlices.size})",
                            null
                        )
                        logger.debug("[FullScan] Phase 2: Slice {}: {}-{}s", slice.index, slice.startSec, slice.endSec)
                        fortschritt { it.copy(abschnitt = i + 2) }

                        val sliceResults = analyzeAudioRange(
                        quelle,
                            settings, useFiltered, filterConfig,
                            slice.startSec, slice.endSec
                        )
                        gerechnet += slice.startSec to slice.endSec
                        allResults.addAll(sliceResults)
                        _scanDetectionCount.value = allResults.size
                        fortschritt { it.copy(erledigtSek = it.erledigtSek + (slice.endSec - slice.startSec), treffer = allResults.size) }

                        // Zwischenstand: Annotationen aktualisieren, hoechstens alle ZWISCHENSTAND_NS
                        val letzter = i == remainingSlices.size - 1
                        if (sliceResults.isNotEmpty() && !letzter && System.nanoTime() - letzterZwischenstand >= ZWISCHENSTAND_NS) {
                            letzterZwischenstand = System.nanoTime()
                            val dedupSoFar = deduplicateOverlapDetections(allResults, sm.overlapSec)
                            val filteredSoFar = applyRegionFilter(dedupSoFar, settings, quelle.aufnahmeBeginn)
                            val candidateMap = buildCandidateMap(dedupSoFar)
                            val (progressiveAnnotations, _, _) = createAnnotationsFromResults(
                                filteredSoFar, candidateMap, dateiId
                            )
                            annotationManager.mergeAnnotations(
                                keep = { ann -> !ersetzbar(ann) || nichtGerechnet(ann) },
                                newAnnotations = ohneDoppelte(progressiveAnnotations),
                                activeId = null,  // Aktive Annotation nicht aendern
                                spectrogramData = messDaten()
                            )
                        }
                    }

                    _isBackgroundScanning.value = false

                    // Finale Deduplizierung
                    val deduplicated = deduplicateOverlapDetections(allResults, sm.overlapSec)
                    logger.debug("[FullScan] Dedupliziert: {} → {}", allResults.size, deduplicated.size)
                    allResults.clear()
                    allResults.addAll(deduplicated)
                } else {
                    // Einzel-Verarbeitung (Zone oder gesamte kurze Datei)
                    val rangeStart = scanStart ?: 0f
                    val rangeEnd = scanEnd ?: totalDurationSec
                    val scanRegion = if (scanStart != null) " (Region ${scanStart}s-${scanEnd}s)" else " (gesamt)"
                    onStatusUpdate("BirdNET analysiert$scanRegion...", null)

                    val results = analyzeAudioRange(
                        quelle,
                        settings, useFiltered, filterConfig,
                        rangeStart, rangeEnd
                    )
                    ensureActive()
                    allResults.addAll(results)
                }

                ensureActive()
                logger.debug("[FullScan] Gesamt: {} Detektionen", allResults.size)
                fortschritt { it.copy(erledigtSek = it.gesamtSek, treffer = allResults.size, nachbearbeitung = true) }
                val gerechnetMs = PerformanceLog.msSeit(scanStartNano)
                PerformanceLog.eintrag("Scan: alle Abschnitte gerechnet nach ${PerformanceLog.f1(gerechnetMs)} ms, ${allResults.size} Treffer")

                if (allResults.isEmpty()) {
                    oberflaeche(false)
                    onStatusUpdate("BirdNET: Keine Arten erkannt — min. Konfidenz: ${settings.birdnetMinConf}", "")
                    ausgang(ScanAusgang(0, null, hinweis = "keine Arten über der Mindest-Konfidenz"))
                    return@launch
                }

                // Post-Filter: Artenset auf BirdNET-Ergebnisse anwenden
                val filteredResults = applyRegionFilter(allResults, settings, quelle.aufnahmeBeginn)

                logger.debug("[FullScan] Post-Filter ({}): {} → {} Detektionen",
                    settings.activeRegionSet, allResults.size, filteredResults.size)

                if (filteredResults.isEmpty() && allResults.isNotEmpty()) {
                    oberflaeche(false)
                    onStatusUpdate(
                        "BirdNET: ${allResults.size} Detektionen, aber keine im aktiven Artenset — Filter prüfen?",
                        ""
                    )
                    ausgang(ScanAusgang(0, null, hinweis = "${allResults.size} Treffer, aber keiner im Artenset"))
                    return@launch
                }

                // Kandidatenliste pro Slice aufbauen (Top-10 nach Konfidenz, ALLE Arten inkl. ausserhalb Set)
                val sliceCandidatesMap = buildCandidateMap(allResults)

                // Ergebnisse zu Annotationen konvertieren (nur gefilterte Arten)
                val (alleNeuen, speciesColorMap, speciesCounts) = createAnnotationsFromResults(filteredResults, sliceCandidatesMap, dateiId)
                val newAnnotations = ohneDoppelte(alleNeuen)
                ausgang(ScanAusgang(newAnnotations.size, null))

                onAuditEntry(
                    "BirdNET Scan",
                    "${if (onnxClassifier.isAvailable()) "${onnxClassifier.name} (ONNX)" else "BirdNET (Python)"} Scan: ${newAnnotations.size} Detektionen, " +
                        "${speciesColorMap.size} Arten" +
                        (if (speciesCounts.isNotEmpty()) " — " +
                            speciesCounts.entries.sortedByDescending { it.value }
                                .take(5).joinToString(", ") { "${it.key} (${it.value}x)" }
                        else "")
                )

                // Finale Annotations mergen (ueberschreibt progressive Zwischenstaende)
                annotationManager.mergeAnnotations(
                    keep = { ann ->
                        !ersetzbar(ann) || (scanStart != null && scanEnd != null &&
                            (ann.endTimeSec < scanStart || ann.startTimeSec > scanEnd))
                    },
                    newAnnotations = newAnnotations,
                    activeId = if (zeigen()) newAnnotations.firstOrNull()?.id else null,
                    spectrogramData = messDaten()
                )
                ergebnisUebernommen = true
                oberflaeche(false)
                onStatusUpdate(
                    "BirdNET: ${newAnnotations.size} Detektionen, " +
                        "${speciesColorMap.size} Arten — " +
                        speciesCounts.entries.sortedByDescending { it.value }
                            .take(5).joinToString(", ") { "${it.key} (${it.value}x)" },
                    ""
                )

                PerformanceLog.eintrag(
                    "Scan fertig nach ${PerformanceLog.f1(PerformanceLog.msSeit(scanStartNano))} ms " +
                        "(Nachbearbeitung ${PerformanceLog.f1(PerformanceLog.msSeit(scanStartNano) - gerechnetMs)} ms), " +
                        "${newAnnotations.size} Annotationen"
                )

                // Zoom auf erste Detektion + Referenz-Suche ausloesen
                if (newAnnotations.isNotEmpty() && zeigen()) {
                    val first = newAnnotations.first()
                    val margin = (first.endTimeSec - first.startTimeSec) * 0.5f
                    onZoomToRange(
                        (first.startTimeSec - margin).coerceAtLeast(0f),
                        (first.endTimeSec + margin).coerceAtMost(totalDurationSec)
                    )
                    // Referenz-Suche mit explizitem Artnamen (nicht von aktiver Annotation abhaengig)
                    val firstSpecies = first.label
                        .replace(Regex("\\s*\\(\\d+%\\)\\s*$"), "")
                        .substringBefore("_").trim()
                    if (firstSpecies.contains(" ")) {
                        searchSimilar(firstSpecies)
                    } else {
                        searchSimilar()
                    }
                }

                onDirtyChanged()

                // Zuletzt, bei bereits freigegebener Oberflaeche: die Zoom-Ansicht deckt nur
                // einen Teil der Aufnahme ab, die uebrigen Annotationen haetten keine Messwerte.
                audioData.messwerteNachScan(newAnnotations)
            } catch (e: CancellationException) {
                logger.debug("[FullScan] Scan abgebrochen")
                // Abgeloest durch einen neuen Scan oder reset(): dessen Zustand nicht anfassen
                if (aktuell()) {
                    _isBackgroundScanning.value = false
                    oberflaeche(false)
                    if (!ergebnisUebernommen) letzterAusgang = ScanAusgang(0, "abgebrochen")
                }
            } catch (e: Exception) {
                logger.debug("[FullScan] EXCEPTION", e)
                if (aktuell()) {
                    _isBackgroundScanning.value = false
                    oberflaeche(false)
                    onStatusUpdate("BirdNET Fehler: ${e.message}", "")
                }
                ausgang(ScanAusgang(0, "Fehler: ${e.message ?: e.javaClass.simpleName}"))
            } finally {
                // Nur den eigenen Stand loeschen (ein neuer Scan hat schon seinen angelegt)
                if (_scanFortschritt.value?.startNano == scanStartNano) _scanFortschritt.value = null
            }
        }
        // Erst eintragen, dann starten: der Job vergleicht sich mit backgroundScanJob
        backgroundScanJob = job
        job.start()
        return job
    }

    /**
     * Analysiert einen Zeitbereich mit BirdNET. Laedt Audio aus Segment oder PcmCache.
     */
    private suspend fun analyzeAudioRange(
        quelle: ScanQuelle,
        settings: AppSettings,
        useFiltered: Boolean,
        filterConfig: FilterConfig,
        startSec: Float,
        endSec: Float
    ): List<ClassifierResult> {
        val startNano = System.nanoTime()

        val pcmCache = quelle.pcmCache
        val audioSeg = if (pcmCache != null) {
            pcmCache.readRange(startSec, endSec)
        } else {
            val full = quelle.audioSegment ?: return emptyList()
            full.subRangeSec(startSec, endSec)
        }

        val sr = audioSeg.sampleRate
        // Mehrkanal-Scan: alle (nicht gestoerten) Kanaele aus der Quelldatei, nur wenn ihre Zeitachse
        // zum geladenen Audio passt (kurze Aufnahmen werden aufgefuellt: dann wie bisher ein Kanal)
        val kanalDaten = mehrkanalDaten(quelle, settings, startSec, endSec, sr, audioSeg.samples.size)
        val lesenMs = PerformanceLog.msSeit(startNano)

        // Lautstaerke-Kurve und Filter; nur klonen wenn in-place Modifikation noetig
        val needsVolumeEnvelope = audioData.volumeEnvelopeActive() && audioData.volumeEnvelope().isNotEmpty()
        val needsFilter = useFiltered
        val volumeEnvelope = audioData.volumeEnvelope()
        suspend fun vorbereiten(roh: FloatArray, eigen: Boolean): FloatArray {
            var samples = if ((needsVolumeEnvelope || needsFilter) && !eigen) roh.clone() else roh
            if (needsVolumeEnvelope) {
                for (i in samples.indices) {
                    val timeSec = startSec + i.toFloat() / sr
                    samples[i] *= gainDbToLinear(volumeEnvelope.gainAtTime(timeSec))
                }
            }
            if (useFiltered) {
                samples = ch.etasystems.amsel.core.audio.FilteredAudio.apply(AudioSegment(samples, sr), filterConfig, audioData.maxFreqHz())
            }
            return samples
        }
        val samples = vorbereiten(audioSeg.samples, eigen = false)
        val kanalSamples = kanalDaten?.map { vorbereiten(it, eigen = true) }

        val vorbereitenMs = PerformanceLog.msSeit(startNano) - lesenMs
        val klassStart = System.nanoTime()

        // ONNX-first: BirdNET V3.0 direkt, Python-Bridge als Fallback.
        // Das Modell bleibt fuer diesen Abschnitt fest, auch wenn die Auswahl inzwischen wechselt.
        var modell: OnnxBirdNetV3? = null
        val rawResults = try {
            mitKlassifikator { k ->
                modell = k
                if (k.isAvailable() && kanalSamples != null) {
                    val jeKanal = kanalSamples.map {
                        k.classify(samples = it, sampleRate = sr, overlap = ueberlappung(k, settings),
                            minConfidence = settings.birdnetMinConf, topN = 0)
                    }
                    // Profil mit eigener Mindestschwelle: wirksam ist die hoehere
                    ch.etasystems.amsel.core.classifier.KanalZusammenfuehrung.fuehreZusammen(
                        jeKanal, settings.mehrkanalMindestens, maxOf(settings.birdnetMinConf, k.adapter.profil?.minKonfidenz ?: 0f)
                    )
                } else if (k.isAvailable()) {
                    k.classify(
                        samples = samples,
                        sampleRate = sr,
                        overlap = ueberlappung(k, settings),
                        minConfidence = settings.birdnetMinConf,
                        topN = 0
                    )
                } else {
                    throw IllegalStateException("ONNX nicht verfügbar")
                }
            }
        } catch (e: CancellationException) {
            throw e  // Abbruch durchreichen, kein Fallback
        } catch (e: Exception) {
            val k = modell ?: onnxClassifier
            // Ein anderes Modell als BirdNET wird nicht still durch BirdNET ersetzt
            if (k.adapter !== ch.etasystems.amsel.core.classifier.ModellAdapterTabelle.BIRDNET_V3) throw e
            if (k.isAvailable()) {
                logger.warn("ONNX-Klassifikation fehlgeschlagen, Fallback auf Python-Bridge: {}", e.message)
            }
            if (BirdNetBridge.isAvailable()) {
                (BirdNetBridge.classify(
                    samples = samples,
                    sampleRate = sr,
                    topN = 0,
                    lat = settings.locationLat,
                    lon = settings.locationLon,
                    minConf = settings.birdnetMinConf
                ) ?: emptyList()).map {
                    it.copy(modell = ch.etasystems.amsel.core.classifier.ModellAdapterTabelle.ART_BIRDNET_PYTHON)
                }
            } else {
                // Nicht als "keine Treffer" enden lassen: der Aufrufer zeigt die Meldung in der Statuszeile.
                logger.error("Weder ONNX noch Python-Bridge verfuegbar")
                throw IllegalStateException("Weder BirdNET-ONNX-Modell noch Python-Bridge verfügbar (${e.message})", e)
            }
        }

        val elapsedMs = (System.nanoTime() - startNano) / 1_000_000.0
        val audioDurationSec = endSec - startSec
        val stats = (modell ?: onnxClassifier).lastClassifyStats
        PerformanceLog.summary(
            totalMs = elapsedMs,
            audioDurationSec = audioDurationSec,
            totalChunks = stats?.totalChunks ?: -1,
            skippedChunks = stats?.skippedChunks ?: -1,
            classifiedChunks = stats?.classifiedChunks ?: -1
        )
        PerformanceLog.eintrag(
            "  davon: Audio lesen ${PerformanceLog.f1(lesenMs)} ms, Lautstaerke/Filter ${PerformanceLog.f1(vorbereitenMs)} ms, " +
                "Klassifikation ${PerformanceLog.f1(PerformanceLog.msSeit(klassStart))} ms " +
                "(Umtakten ${PerformanceLog.f1(stats?.resampleMs ?: 0.0)} ms, Inferenz ${PerformanceLog.f1(stats?.inferenzMs ?: 0.0)} ms), " +
                "${rawResults.size} Treffer, Filter ${if (useFiltered) "an" else "aus"}" +
                (kanalSamples?.let { ", ${it.size} Kanäle einzeln, erkannt ab ${settings.mehrkanalMindestens}" } ?: "")
        )

        // Ueberlappende Fenster: Treffer derselben Art zu einer Erkennung zusammenfassen
        val zusammengefasst = if (settings.scanSchrittSek > 0f)
            ch.etasystems.amsel.core.classifier.FensterZusammenfassung.fasseZusammen(rawResults) else rawResults

        // Zeitstempel auf absolute Position verschieben
        return zusammengefasst.map { r ->
            r.copy(startTime = r.startTime + startSec, endTime = r.endTime + startSec)
        }
    }

    /**
     * Ueberlappung der Fenster aus der Schrittweite (Einstellung "Neues Fenster alle"):
     * Fensterlaenge minus Schritt; 0 = Fenster an Fenster.
     */
    private fun ueberlappung(k: OnnxBirdNetV3, settings: AppSettings): Float {
        val fenster = if (k.adapter.fensterFest) k.adapter.fensterSek else STANDARD_FENSTER_SEK
        val schritt = settings.scanSchrittSek
        return if (schritt > 0f && schritt < fenster) fenster - schritt else 0f
    }

    /**
     * Mehrkanal-Scan: die Kanaele der Quelldatei fuer [startSec]..[endSec], ohne die gestoerten.
     * @return null, wenn aus (Einstellung, Mono-Datei, weniger als 2 brauchbare Kanaele) oder die
     *   Quelldatei nicht zur geladenen Zeitachse passt (andere Rate, aufgefuellte kurze Aufnahme)
     */
    private fun mehrkanalDaten(quelle: ScanQuelle, settings: AppSettings, startSec: Float, endSec: Float, sr: Int, monoLaenge: Int): List<FloatArray>? {
        if (!settings.mehrkanalAlle || quelle.kanaele < 2) return null
        val datei = quelle.audioFile ?: return null
        return try {
            val (rate, kanaele) = ch.etasystems.amsel.core.audio.AudioDecoder.decodeRangeAlleKanaele(datei, startSec, endSec)
            val gestoert = quelle.gestoerteKanaele
            val genutzt = kanaele.indices.filter { (it + 1) !in gestoert }.map { kanaele[it] }
            val laenge = genutzt.firstOrNull()?.size ?: 0
            when {
                genutzt.size < 2 -> null
                rate != sr || kotlin.math.abs(laenge - monoLaenge) > sr / 10 -> {
                    logger.warn("Mehrkanal-Scan: Quelldatei passt nicht zur Zeitachse ({} Hz/{} Samples gegen {} Hz/{}), nehme den geladenen Kanal",
                        rate, laenge, sr, monoLaenge)
                    null
                }
                else -> genutzt
            }
        } catch (e: Exception) {
            logger.warn("Mehrkanal-Scan: Kanaele nicht lesbar ({}), nehme den geladenen Kanal", e.message)
            null
        }
    }

    /**
     * Dedupliziert BirdNET-Detektionen aus Overlap-Zonen.
     * Gleiche Art + ueberlappende Zeitbereiche → nur die mit hoechster Konfidenz behalten.
     */
    private fun deduplicateOverlapDetections(
        results: List<ClassifierResult>,
        overlapSec: Float
    ): List<ClassifierResult> {
        if (overlapSec <= 0f) return results

        val bySpecies = results.groupBy { it.species.ifEmpty { it.scientificName } }
        val deduplicated = mutableListOf<ClassifierResult>()

        for ((_, speciesResults) in bySpecies) {
            val sorted = speciesResults.sortedBy { it.startTime }
            val kept = mutableListOf<ClassifierResult>()

            for (result in sorted) {
                val last = kept.lastOrNull()
                if (last != null && result.startTime < last.endTime + overlapSec) {
                    if (result.confidence > last.confidence) {
                        kept[kept.lastIndex] = result
                    }
                } else {
                    kept.add(result)
                }
            }
            deduplicated.addAll(kept)
        }

        return deduplicated.sortedBy { it.startTime }
    }

    /**
     * Konvertiert ClassifierResults in Annotationen mit Farbzuweisung pro Art.
     */
    private fun createAnnotationsFromResults(
        results: List<ClassifierResult>,
        sliceCandidates: Map<Pair<Float, Float>, List<SpeciesCandidate>> = emptyMap(),
        dateiId: String = audioData.activeAudioFileId()
    ): Triple<List<Annotation>, Map<String, Int>, Map<String, Int>> {
        val speciesColorMap = mutableMapOf<String, Int>()
        var colorIdx = 0
        val newAnnotations = mutableListOf<Annotation>()
        val speciesCounts = mutableMapOf<String, Int>()

        for (result in results) {
            val species = result.species.ifEmpty { result.scientificName }
            if (species.isBlank()) continue

            val color = speciesColorMap.getOrPut(species) {
                val c = colorIdx % 8
                colorIdx++
                c
            }

            val count = (speciesCounts[species] ?: 0) + 1
            speciesCounts[species] = count

            val (lowHz, highHz) = estimateFreqRange(species)

            val ann = Annotation(
                label = "${species} (${(result.confidence * 100).toInt()}%)",
                isBirdNetDetection = true,
                startTimeSec = result.startTime,
                endTimeSec = result.endTime,
                lowFreqHz = lowHz,
                highFreqHz = highHz,
                colorIndex = color,
                candidates = sliceCandidates[Pair(result.startTime, result.endTime)] ?: emptyList(),
                audioFileId = dateiId
            )
            newAnnotations.add(ann)
        }

        return Triple(newAnnotations, speciesColorMap, speciesCounts)
    }

    /**
     * Post-Filter: Artenset auf BirdNET-Ergebnisse anwenden.
     * Gibt ungefilterte Liste zurueck wenn regionSetId == "all".
     */
    private fun applyRegionFilter(
        results: List<ClassifierResult>,
        settings: AppSettings,
        aufnahmeBeginn: java.time.LocalDateTime?
    ): List<ClassifierResult> {
        val regionSetId = settings.activeRegionSet
        if (regionSetId == "all") return results
        // Saison der Liste: Kalenderdatum je Erkennung aus dem Beginn der Aufnahme (unbekannt = ganzjaehrig)
        val beginn = if (settings.saisonBeachten && RegionSetRegistry.getSet(regionSetId)?.saison?.isNotEmpty() == true)
            aufnahmeBeginn else null
        return results.filter { result ->
            val sciName = result.scientificName.ifBlank {
                result.species.substringBefore("_").trim()
            }
            RegionSetRegistry.isSpeciesPlausible(regionSetId, sciName,
                ch.etasystems.amsel.data.ListenSaison.monatTag(beginn, result.startTime.toDouble()))
        }
    }

    /**
     * Kandidatenliste pro Zeitslot aufbauen (Top-10 nach Konfidenz, ALLE Arten inkl. ausserhalb Set).
     */
    private fun buildCandidateMap(
        results: List<ClassifierResult>
    ): Map<Pair<Float, Float>, List<SpeciesCandidate>> {
        return results
            .groupBy { Pair(it.startTime, it.endTime) }
            .mapValues { (_, sliceResults) ->
                sliceResults.sortedByDescending { it.confidence }
                    .take(10)
                    .map { r ->
                        SpeciesCandidate(
                            species = r.species,
                            scientificName = r.scientificName,
                            confidence = r.confidence,
                            modell = r.modell
                        )
                    }
            }
    }

    /**
     * Schnelle Annotation-Erstellung fuer Phase-1-Ergebnisse (Viewport-Slice).
     * Nutzt die bestehende createAnnotationsFromResults() mit einer temporaeren Kandidaten-Map.
     */
    private fun createAnnotationsFromResultsQuick(
        priorityResults: List<ClassifierResult>,
        allResults: List<ClassifierResult>,
        quelle: ScanQuelle
    ): List<Annotation> {
        val candidateMap = buildCandidateMap(allResults)
        val settings = SettingsStore.load()
        val filtered = applyRegionFilter(priorityResults, settings, quelle.aufnahmeBeginn)
        val (annotations, _, _) = createAnnotationsFromResults(filtered, candidateMap, quelle.dateiId)
        return annotations
    }

    /** Frequenzbereich fuer eine Art schaetzen (grob nach Vogelgruppe) */
    private fun estimateFreqRange(species: String): Pair<Float, Float> {
        val lower = species.lowercase()
        return when {
            lower.contains("owl") || lower.contains("eagle") || lower.contains("heron") ||
            lower.contains("pigeon") || lower.contains("dove") || lower.contains("bittern") ||
            lower.contains("kauz") || lower.contains("eule") || lower.contains("uhu") ->
                Pair(200f, 3000f)
            lower.contains("bat") || lower.contains("pipistrelle") || lower.contains("myotis") ->
                Pair(15000f, 80000f)
            lower.contains("goldcrest") || lower.contains("firecrest") || lower.contains("treecreeper") ||
            lower.contains("goldhaehnchen") ->
                Pair(5000f, 10000f)
            else -> Pair(1500f, 8000f)
        }
    }

    // ====================================================================
    // Kandidat uebernehmen
    // ====================================================================

    /**
     * Uebernimmt einen Alternativ-Kandidaten als Label fuer eine bestehende Annotation.
     * Aktualisiert das Label und loest eine Referenz-Suche fuer die neue Art aus.
     */
    fun adoptCandidate(annotationId: String, candidate: SpeciesCandidate) {
        val newLabel = "${candidate.species} (${(candidate.confidence * 100).toInt()}%)"
        annotationManager.updateAnnotationLabel(annotationId, newLabel)
        onDirtyChanged()
        // Referenz-Sonogramme fuer die neue Art laden
        searchSimilar(candidate.scientificName)
    }

    /** Verifiziert einen Kandidaten UND laedt passende Referenz-Sonogramme. */
    fun verifyCandidateAndSearch(annotationId: String, candidate: SpeciesCandidate) {
        annotationManager.verifyCandidateInAnnotation(annotationId, candidate.species)
        onDirtyChanged()
        searchSimilar(candidate.scientificName)
    }

    // ====================================================================
    // Event-Detection (Energie-basiert)
    // ====================================================================

    /**
     * Schnelle Event-Erkennung: Energie-Profil pro Zeitfenster.
     * Kein Flood-Fill, kein Tracking — einfach Zeitfenster mit hoher Energie finden.
     */
    fun detectEvents() {
        val data = audioData.zoomedSpectrogramData() ?: run {
            onStatusUpdate("Kein Spektrogramm -- zuerst Audio importieren", null)
            return
        }
        val viewStartSec = audioData.viewStartSec()
        val viewEndSec = audioData.viewEndSec()

        scope.launch {
            onProcessingChanged(true)
            onStatusUpdate("Erkenne Events...", null)

            try {
                val nMels = data.nMels
                val nFrames = data.nFrames
                val minVal = data.minValue
                val maxVal = data.maxValue
                val viewDuration = viewEndSec - viewStartSec
                val melMin = MelFilterbank.hzToMel(data.fMin)
                val melMax = MelFilterbank.hzToMel(data.fMax)

                val step = maxOf(1, nFrames / 1000)
                val aFrames = nFrames / step

                val gateFloor = minVal + 0.02f * (maxVal - minVal)
                val energy = FloatArray(aFrames)
                val freqLow = IntArray(aFrames) { nMels }
                val freqHigh = IntArray(aFrames) { 0 }

                for (af in 0 until aFrames) {
                    val srcFrame = (af * step).coerceIn(0, nFrames - 1)
                    var sum = 0f
                    for (mel in 0 until nMels) {
                        val v = data.valueAt(mel, srcFrame)
                        if (v > gateFloor) {
                            sum += (v - gateFloor)
                            if (mel < freqLow[af]) freqLow[af] = mel
                            if (mel > freqHigh[af]) freqHigh[af] = mel
                        }
                    }
                    energy[af] = sum
                }

                val nonZeroArray = energy.filter { it > 0f }.toFloatArray()
                if (nonZeroArray.isEmpty()) {
                    onProcessingChanged(false)
                    onStatusUpdate("Kein Signal erkannt", null)
                    return@launch
                }
                nonZeroArray.sort()
                val energyMedian = nonZeroArray[nonZeroArray.size / 2]
                val energyThreshold = energyMedian * 0.5f

                data class RawEvent(var startAF: Int, var endAF: Int, var lowMel: Int, var highMel: Int)
                val events = mutableListOf<RawEvent>()
                var inEvent = false
                var currentEvent: RawEvent? = null
                val mergeGap = maxOf(1, (0.5f / (viewDuration / aFrames)).toInt())

                for (af in 0 until aFrames) {
                    if (energy[af] > energyThreshold) {
                        if (!inEvent) {
                            val last = events.lastOrNull()
                            if (last != null && af - last.endAF <= mergeGap) {
                                currentEvent = last
                                events.removeAt(events.size - 1)
                            } else {
                                currentEvent = RawEvent(af, af, freqLow[af], freqHigh[af])
                            }
                            inEvent = true
                        }
                        currentEvent!!.endAF = af
                        if (freqLow[af] < currentEvent!!.lowMel) currentEvent!!.lowMel = freqLow[af]
                        if (freqHigh[af] > currentEvent!!.highMel) currentEvent!!.highMel = freqHigh[af]
                    } else {
                        if (inEvent) {
                            events.add(currentEvent!!)
                            inEvent = false
                        }
                    }
                }
                if (inEvent && currentEvent != null) events.add(currentEvent!!)

                logger.debug("[EVENT] {} rohe Events, threshold={}, median={}, mergeGap={}", events.size, energyThreshold, energyMedian, mergeGap)

                val minDurAF = maxOf(1, (0.1f / (viewDuration / aFrames)).toInt())
                val filtered = events.filter { it.endAF - it.startAF >= minDurAF }

                logger.debug("[EVENT] {} Events nach Filter (minDur={} AF)", filtered.size, minDurAF)

                if (filtered.isEmpty()) {
                    val fallback = Annotation(
                        label = "Markierung_${audioData.annotations().size + 1}",
                        startTimeSec = viewStartSec, endTimeSec = viewEndSec,
                        lowFreqHz = data.fMin, highFreqHz = data.fMax,
                        colorIndex = annotationManager.allocateColor(),
                        audioFileId = audioData.activeAudioFileId()
                    )
                    annotationManager.addAnnotation(fallback, spectrogramData = data)
                    onProcessingChanged(false)
                    onStatusUpdate("Gleichmässiges Signal -- gesamter Bereich markiert", null)
                    return@launch
                }

                val capped = if (filtered.size > 30) filtered.sortedByDescending { it.endAF - it.startAF }.take(30) else filtered

                val categoryCounts = mutableMapOf<String, Int>()
                val startColor = annotationManager.allocateColors(capped.size)
                val newAnnotations = capped.mapIndexed { index, ev ->
                    val startSec = viewStartSec + (ev.startAF.toFloat() * step / nFrames) * viewDuration
                    val endSec = viewStartSec + ((ev.endAF + 1).toFloat() * step / nFrames) * viewDuration
                    val lowHz = melBinToHz(ev.lowMel, nMels, melMin, melMax)
                    val highHz = melBinToHz(ev.highMel, nMels, melMin, melMax)
                    val centerHz = (lowHz + highHz) / 2f
                    val freqRange = highHz - lowHz

                    val category = when {
                        freqRange > 10000f -> "Breitband"
                        centerHz > 15000f -> "Fledermaus"
                        centerHz > 10000f -> "Insekt"
                        centerHz < 800f -> "Amphibie"
                        centerHz < 1500f -> "Grossvogel"
                        else -> "Singvogel"
                    }
                    val count = categoryCounts.getOrDefault(category, 0) + 1
                    categoryCounts[category] = count

                    Annotation(
                        label = "${category}_$count",
                        startTimeSec = startSec, endTimeSec = endSec,
                        lowFreqHz = lowHz.coerceAtLeast(data.fMin),
                        highFreqHz = highHz.coerceAtMost(data.fMax),
                        colorIndex = (startColor + index) % 8,
                        audioFileId = audioData.activeAudioFileId()
                    )
                }

                val summary = categoryCounts.entries.joinToString(", ") { "${it.value} ${it.key}" }
                annotationManager.addAnnotations(newAnnotations, activeId = newAnnotations.firstOrNull()?.id, spectrogramData = data)
                onProcessingChanged(false)
                onStatusUpdate("${capped.size} Events: $summary", null)

            } catch (e: Exception) {
                onProcessingChanged(false)
                onStatusUpdate("Detection-Fehler: ${e.message}", null)
            }
        }
    }

    private fun melBinToHz(melBin: Int, nMels: Int, melMin: Float, melMax: Float): Float {
        val melVal = melMin + (melBin.toFloat() / (nMels - 1).coerceAtLeast(1).toFloat()) * (melMax - melMin)
        return MelFilterbank.melToHz(melVal)
    }

    // ====================================================================
    // API-Key Verwaltung
    // ====================================================================

    fun showApiKeyDialog() {
        _state.update { it.copy(showApiKeyDialog = true) }
        onStateChanged()
    }

    fun dismissApiKeyDialog() {
        _state.update { it.copy(showApiKeyDialog = false) }
        onStateChanged()
    }

    fun saveApiKey(key: String) {
        xenoCantoApi.apiKey = key
        val existing = SettingsStore.load()
        SettingsStore.save(existing.copy(xenoCantoApiKey = key))
        _state.update { it.copy(showApiKeyDialog = false, hasApiKey = key.isNotBlank()) }
        onStateChanged()
    }

    fun getApiKey(): String = xenoCantoApi.apiKey

    // ====================================================================
    // Download-Verwaltung
    // ====================================================================

    fun showDownloadDialog() {
        _state.update { it.copy(showDownloadDialog = true) }
        onStateChanged()
    }

    fun dismissDownloadDialog() {
        _state.update { it.copy(showDownloadDialog = false) }
        onStateChanged()
    }

    fun startDownload(speciesList: List<String>, maxPerSpecies: Int) {
        if (!xenoCantoApi.hasApiKey()) {
            _state.update { it.copy(showApiKeyDialog = true) }
            onStateChanged()
            onStatusUpdate("API-Key benötigt für Download", null)
            return
        }
        referenceDownloader.startDownload(speciesList, maxPerSpecies)
    }

    fun cancelDownload() {
        referenceDownloader.cancelDownload()
    }

    // ====================================================================
    // Lifecycle
    // ====================================================================

    /** Bricht laufende Suche ab (z.B. wenn Label-Editing beginnt). */
    fun stopSearching() {
        _state.update { it.copy(isSearching = false) }
    }

    fun reset() {
        alleJob?.cancel()
        alleJob = null
        backgroundScanJob?.cancel()
        backgroundScanJob = null
        _isBackgroundScanning.value = false
        _scanDetectionCount.value = 0
        _scanFortschritt.value = null
        _state.update { State() }
        // hasApiKey aus Settings wiederherstellen
        val settings = SettingsStore.load()
        if (settings.xenoCantoApiKey.isNotBlank()) {
            _state.update { it.copy(hasApiKey = true) }
        }
        onStateChanged()
    }

    fun dispose() {
        alleJob?.cancel()
        backgroundScanJob?.cancel()
        synchronized(klassifikatorSperre) { klassifikator?.let { schliessenWennFrei(it) }; klassifikator = null }
        referenceDownloader.dispose()
        scope.cancel()
        xenoCantoApi.close()
    }
}

/**
 * Ausgang eines Scans: [erkennungen] angelegt; [fehler] = gescheitert (dann ohne Ergebnis),
 * [modellFehlt] = kein Modell rechnet (jede weitere Datei scheitert gleich), [hinweis] = gelaufen, aber leer.
 */
data class ScanAusgang(
    val erkennungen: Int,
    val fehler: String?,
    val modellFehlt: Boolean = false,
    val hinweis: String? = null
)

/** Zwischenstand der Erkennungen waehrend des Scans hoechstens so oft (Nanosekunden). */
private const val ZWISCHENSTAND_NS = 4_000_000_000L

/** Fensterlaenge, mit der der Scan Modelle ohne festen Eingang aufruft (Vorgabe von AudioClassifier.classify). */
private const val STANDARD_FENSTER_SEK = 3.0f
