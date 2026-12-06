package ch.etasystems.amsel.data

import ch.etasystems.amsel.core.filter.ExpanderGate
import ch.etasystems.amsel.core.filter.FilterConfig
import ch.etasystems.amsel.core.spectrogram.FftSize
import ch.etasystems.amsel.core.spectrogram.HopFraction
import ch.etasystems.amsel.core.spectrogram.WindowFunction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Ein gespeichertes Filter-Preset (Job).
 * Enthaelt alle FilterConfig-Parameter als serialisierbare Felder.
 */
@Serializable
data class FilterPreset(
    val name: String,
    // Globaler Bypass
    val bypass: Boolean = false,
    // Noise-Filter
    val noiseFilter: Boolean = false,
    val noiseFilterPercent: Float = 30f,
    // Legacy Kontrast
    val spectralSubtraction: Boolean = false,
    val spectralSubtractionAlpha: Float = 1.5f,
    val noiseEstimationFrames: Int = 10,
    // Expander/Gate
    val expanderGate: Boolean = false,
    val expanderThreshold: Float = 0f,
    val expanderRatio: Float = 2f,
    val expanderModeGate: Boolean = false,  // true = GATE, false = EXPANDER
    val expanderRangeDb: Float = -80f,
    val expanderKneeDb: Float = 0f,
    val expanderHysteresisDb: Float = 0f,
    val expanderAttackFrames: Int = 0,
    val expanderReleaseFrames: Int = 0,
    val expanderHoldFrames: Int = 0,
    // Limiter
    val limiter: Boolean = false,
    val limiterThresholdDb: Float = 0f,
    // Bandpass
    val bandpass: Boolean = false,
    val bandpassLowHz: Float = 1000f,
    val bandpassHighHz: Float = 16000f,
    // Median
    val medianFilter: Boolean = false,
    val medianKernelSize: Int = 3,
    // Spectral Gating
    val spectralGating: Boolean = false,
    val spectralGatingSensitivity: Float = 1.5f,
    val spectralGatingThresholdDb: Float = -30f,
    val spectralGatingSoftness: Float = 2f,
    // Normalisierung
    val normalize: Boolean = false,
    val normalizeGainLog10: Float = 0f
) {
    /** Konvertiert Preset in FilterConfig */
    fun toFilterConfig(): FilterConfig = FilterConfig(
        bypass = bypass,
        noiseFilter = noiseFilter,
        noiseFilterPercent = noiseFilterPercent,
        spectralSubtraction = spectralSubtraction,
        spectralSubtractionAlpha = spectralSubtractionAlpha,
        noiseEstimationFrames = noiseEstimationFrames,
        expanderGate = expanderGate,
        expanderThreshold = expanderThreshold,
        expanderRatio = expanderRatio,
        expanderMode = if (expanderModeGate) ExpanderGate.Mode.GATE else ExpanderGate.Mode.EXPANDER,
        expanderRangeDb = expanderRangeDb,
        expanderKneeDb = expanderKneeDb,
        expanderHysteresisDb = expanderHysteresisDb,
        expanderAttackFrames = expanderAttackFrames,
        expanderReleaseFrames = expanderReleaseFrames,
        expanderHoldFrames = expanderHoldFrames,
        limiter = limiter,
        limiterThresholdDb = limiterThresholdDb,
        bandpass = bandpass,
        bandpassLowHz = bandpassLowHz,
        bandpassHighHz = bandpassHighHz,
        medianFilter = medianFilter,
        medianKernelSize = medianKernelSize,
        spectralGating = spectralGating,
        spectralGatingSensitivity = spectralGatingSensitivity,
        spectralGatingThresholdDb = spectralGatingThresholdDb,
        spectralGatingSoftness = spectralGatingSoftness,
        normalize = normalize,
        normalizeGainLog10 = normalizeGainLog10
    )

    companion object {
        /** Erstellt Preset aus aktuellem FilterConfig */
        fun fromFilterConfig(name: String, config: FilterConfig): FilterPreset = FilterPreset(
            name = name,
            bypass = config.bypass,
            noiseFilter = config.noiseFilter,
            noiseFilterPercent = config.noiseFilterPercent,
            spectralSubtraction = config.spectralSubtraction,
            spectralSubtractionAlpha = config.spectralSubtractionAlpha,
            noiseEstimationFrames = config.noiseEstimationFrames,
            expanderGate = config.expanderGate,
            expanderThreshold = config.expanderThreshold,
            expanderRatio = config.expanderRatio,
            expanderModeGate = config.expanderMode == ExpanderGate.Mode.GATE,
            expanderRangeDb = config.expanderRangeDb,
            expanderKneeDb = config.expanderKneeDb,
            expanderHysteresisDb = config.expanderHysteresisDb,
            expanderAttackFrames = config.expanderAttackFrames,
            expanderReleaseFrames = config.expanderReleaseFrames,
            expanderHoldFrames = config.expanderHoldFrames,
            limiter = config.limiter,
            limiterThresholdDb = config.limiterThresholdDb,
            bandpass = config.bandpass,
            bandpassLowHz = config.bandpassLowHz,
            bandpassHighHz = config.bandpassHighHz,
            medianFilter = config.medianFilter,
            medianKernelSize = config.medianKernelSize,
            spectralGating = config.spectralGating,
            spectralGatingSensitivity = config.spectralGatingSensitivity,
            spectralGatingThresholdDb = config.spectralGatingThresholdDb,
            spectralGatingSoftness = config.spectralGatingSoftness,
            normalize = config.normalize,
            normalizeGainLog10 = config.normalizeGainLog10
        )
    }
}

/**
 * Vergleichs-Algorithmus fuer die Aehnlichkeitssuche.
 */
@Serializable
enum class ComparisonAlgorithm {
    MFCC_BASIC,        // Aktuell: 26-dim summary + cosine (schnell)
    MFCC_DTW,          // Enhanced: Frame-Level MFCC+Delta, DTW (genauer)
    ONNX_EFFICIENTNET, // EfficientNet mel-spectrogram
    EMBEDDING,         // BirdNET-Embedding oder MFCC-Pseudo-Embedding + Vektor-Suche
    BIRDNET,           // BirdNET V2.4 via Python-Bridge (6000+ Arten, TFLite)
    BIRDNET_V3         // BirdNET V3.0 via ONNX Runtime (11000+ Arten, 32kHz)
}

/**
 * Persistente App-Einstellungen.
 * Wird als JSON in %APPDATA%/AMSEL/settings.json gespeichert.
 */
@Serializable
data class AppSettings(
    val xenoCantoApiKey: String = "",
    val filterPresets: List<FilterPreset> = emptyList(),
    /** Maximale Frequenz fuer Vogel-Spektrogramme in Hz (Standard 16000) */
    val maxFrequencyHz: Int = 16000,
    /** Export: Untere Grenzfrequenz in Hz (Standard 0) */
    val exportFreqMinHz: Int = 0,
    /** Export: Obere Grenzfrequenz in Hz (Standard 16000) */
    val exportFreqMaxHz: Int = 16000,
    /** Export: Schrittweite Frequenz-Achse in Hz (Standard 2000 = 2kHz pro cm) */
    val exportFreqStepHz: Int = 2000,
    /** Export: Sekunden pro cm auf der Zeitachse (Standard ~1.82 = 55mm/sec) */
    val exportSecPerCm: Float = 1.818f,
    /** Export: Zeilenlaenge in cm (Standard 19.25 = 3.5sec bei 5.5cm/sec) */
    val exportRowLengthCm: Float = 19.25f,
    /** Vergleichs-Algorithmus fuer Aehnlichkeitssuche */
    val comparisonAlgorithm: ComparisonAlgorithm = ComparisonAlgorithm.MFCC_BASIC,
    /** Globaler Standort: Breitengrad (-1 = deaktiviert) */
    val locationLat: Float = 47.4f,
    /** Globaler Standort: Laengengrad (-1 = deaktiviert) */
    val locationLon: Float = 8.5f,
    /** Globaler Standort: Ortsbezeichnung (nur zur Anzeige) */
    val locationName: String = "Schweiz",
    /** BirdNET: Minimale Konfidenz (0.0-1.0) */
    val birdnetMinConf: Float = 0.1f,
    /** BirdNET: Bearbeitetes Material analysieren (Filter + Volume Envelope angewendet) */
    val birdnetUseFiltered: Boolean = true,
    /** Lautstaerke-Kurve (Export) auch im Sonogramm zeigen. Aus = Sonogramm zeigt das Original. */
    val kurveImSonogramm: Boolean = false,
    /** Lautstaerke-Kurve (Export) auch vor dem Scan anwenden. Aus = Modell bekommt das Original. */
    val kurveInAnalyse: Boolean = false,
    /** BirdNET: Fenster unter -50 dBFS ueberspringen. Aus = alle Fenster rechnen (noetig fuer leise Feldaufnahmen). */
    val birdnetSkipSilence: Boolean = false,
    /** Scan: alle wieviel Sekunden ein neues Fenster startet. 0 = Fensterlaenge (kein Ueberlappen). */
    val scanSchrittSek: Float = 0f,
    /** Erkennung: Vorfilter wie PIROL (Hochpass 200 Hz, Fenster auf Spitze 0.95). Nur die Kopie fuer das Modell. */
    val erkennungsVorfilter: Boolean = true,
    /** Artfilter: Saison der Artenliste beachten (Art ausserhalb ihrer Zeitraeume wird ausgefiltert). */
    val saisonBeachten: Boolean = true,
    /** Ordner mit Artenlisten von PIROL (Ordner `lists/` oder Listen-Repo), im Listeneditor direkt bearbeitet; leer = keiner */
    val pirolListenOrdner: String = "",
    /** Artenerkennung auf der NVIDIA-Grafikkarte (CUDA). Ohne Karte, GPU-Paket oder Bibliotheken: CPU. */
    val gpuInferenz: Boolean = false,
    /** Ordner mit cuDNN (und auf Wunsch CUDA) fuer die GPU. Leer = nur CUDA_PATH und PATH. */
    val gpuBibliothekOrdner: String = "",
    /** Mehrkanal-Aufnahmen: jeden Kanal einzeln klassifizieren statt nur des geladenen (Kosten: x Kanalzahl). */
    val mehrkanalAlle: Boolean = false,
    /** Mehrkanal-Scan: Art gilt als erkannt, wenn so viele Kanaele sie im selben Fenster ueber der Schwelle haben. */
    val mehrkanalMindestens: Int = 2,
    /** Scan im Hintergrund: Artenerkennung auf der CPU mit halb so vielen Threads und tiefer Prioritaet. */
    val scanImHintergrund: Boolean = false,
    /** Event-Klick: Vorlauf in Sekunden (wie viel vor dem Event angezeigt wird) */
    val eventPrerollSec: Float = 10f,
    /** Event-Klick: Nachlauf in Sekunden (wie viel nach dem Event angezeigt wird) */
    val eventPostrollSec: Float = 20f,
    /** Solo-Modus: Vorlauf in Sekunden */
    val soloPrerollSec: Float = 5f,
    /** Solo-Modus: Nachlauf in Sekunden */
    val soloPostrollSec: Float = 5f,
    /** Sprache fuer Art-Namen: EN (Englisch), DE (Deutsch), SCIENTIFIC (Latein) */
    val speciesLanguage: String = "DE",
    /** Wissenschaftliche Namen IMMER anzeigen (default: true — wissenschaftlicher Standard) */
    val showScientificNames: Boolean = true,
    /** Bearbeiter-Name fuer Export-Metadaten (PNG tEXt-Chunk AMSEL:Operator) */
    val operatorName: String = "",
    /** Aufnahmegeraet fuer Export-Metadaten (PNG tEXt-Chunk AMSEL:Device) */
    val deviceName: String = "",
    /** Kurze Aufnahmen: Mindestanzeigedauer in Sekunden (Anzeige wird auf diese Laenge gestreckt) */
    val minDisplayDurationSec: Float = 10f,
    /** Kurze Aufnahmen: Mindestexportdauer in Sekunden */
    val minExportDurationSec: Float = 10f,
    /** Kurze Aufnahmen: Startposition der Datei im Fenster (0.0=links, 0.5=mitte, 1.0=rechts) */
    val shortFileStartPct: Float = 0.1f,
    /**
     * Kanalwahl beim Import von Mehrkanal-Aufnahmen: 0 = automatisch (mehr als 2 Kanaele: lautester,
     * sonst Mittelwert), -1 = Mittelwert, -2 = lautester Kanal, 1..n = dieser Kanal.
     */
    val importKanal: Int = 0,
    /** UI: Seitenleisten-Breite in dp */
    val sidebarWidth: Float = 280f,
    /** UI: Galerie-Hoehe in dp */
    val galleryHeight: Float = 250f,
    /** UI: Fenster-Breite in dp (0 = Standard 1400) */
    val windowWidth: Int = 0,
    /** UI: Fenster-Hoehe in dp (0 = Standard 900) */
    val windowHeight: Int = 0,
    /** UI: Fenster X-Position (-1 = System-Standard) */
    val windowX: Int = -1,
    /** UI: Fenster Y-Position (-1 = System-Standard) */
    val windowY: Int = -1,
    /** Slice-Laenge fuer grosse Dateien in Minuten (Standard 10) */
    val sliceLengthMin: Float = 10f,
    /** Slice-Ueberlappung in Sekunden (Standard 5) */
    val sliceOverlapSec: Float = 5f,
    /** Zuletzt geoeffnetes Projekt (Pfad zur .amsel.json, leer = keins) */
    val lastProjectPath: String = "",
    /** Aktives ONNX-Modell (Dateiname im models/-Ordner) */
    val activeModelFilename: String = "birdnet_v3.onnx",
    /** Aktives Artenset fuer Download und Klassifikation (ID aus region_sets.json) */
    val activeRegionSet: String = "all",
    /** Minimale Qualitaet fuer XC-Downloads (A=beste, E=schlechteste) */
    val referenceMinQualityDownload: String = "B",
    /** Minimale Qualitaet fuer Referenzanzeige */
    val referenceMinQualityDisplay: String = "C",
    /** Ordner fuer importierte Audio-Dateien (leer = ~/Documents/AMSEL/audio/) */
    val audioImportDir: String = "",
    /** Ordner fuer Projekt-Dateien (leer = neben Audio-Datei, bisheriges Verhalten) */
    val projectDir: String = "",
    /** Standard-Sortierung fuer Multi-Audio-Reports */
    val reportSortOrder: ReportSortOrder = ReportSortOrder.CHRONOLOGICAL,
    /** Ordner fuer Exporte (leer = System-Desktop) */
    val exportDir: String = "",
    /** Ordner fuer ONNX-Modelle + Python-Skripte (leer = ~/Documents/AMSEL/models/) */
    val modelDir: String = "",
    /** Setup-Assistent wurde abgeschlossen */
    val setupComplete: Boolean = false,
    /** Spektrogramm: Fenster-Funktion (Default HANN) */
    val specWindowType: WindowFunction = WindowFunction.HANN,
    /** Spektrogramm: FFT-Groesse (Default 4096 = Voegel-Qualitaet) */
    val specFftSize: FftSize = FftSize.FFT_4096,
    /** Spektrogramm: Hop als Bruch von FFT-Size (Default 1/32 = Ornitho-Qualitaet, feine Zeitaufloesung) */
    val specHopFraction: HopFraction = HopFraction.HOP_1_32
)

/** Gibt den aufgeloesten Modell-Ordner zurueck (Setting oder Default). */
fun AppSettings.resolvedModelDir(): File {
    return if (modelDir.isNotBlank()) File(modelDir)
    else File(System.getProperty("user.home"), "Documents/AMSEL/models")
}

/** Gibt den aufgeloesten Audio-Import-Ordner zurueck (Setting oder Default). */
fun AppSettings.resolvedAudioImportDir(): File {
    return if (audioImportDir.isNotBlank()) File(audioImportDir)
    else File(System.getProperty("user.home"), "Documents/AMSEL/audio")
}

/** Gibt den aufgeloesten Projekt-Ordner zurueck, oder null (= neben Audio-Datei). */
fun AppSettings.resolvedProjectDir(): File? {
    return if (projectDir.isNotBlank()) File(projectDir) else null
}

/** Gibt den aufgeloesten Export-Ordner zurueck, oder null (= System-Standard). */
fun AppSettings.resolvedExportDir(): File? {
    return if (exportDir.isNotBlank()) File(exportDir) else null
}

object SettingsStore {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val settingsDir: File by lazy {
        // Sichtbarer Ordner in Dokumente (nicht verstecktes AppData)
        val userHome = System.getProperty("user.home")
        File(userHome, "Documents/AMSEL").also { it.mkdirs() }
    }

    private val settingsFile: File get() = File(settingsDir, "settings.json")

    // In-Memory-Cache: load() wird an ~50 Stellen aufgerufen (u.a. bei jedem Zoom).
    // AppSettings ist unveraenderlich → die Instanz kann gefahrlos geteilt werden.
    // Aenderungszeit der Datei wird geprueft, damit externe Bearbeitungen weiterhin greifen.
    private class Cached(val settings: AppSettings, val lastModified: Long)

    @Volatile
    private var cache: Cached? = null

    /** Laden und Speichern nacheinander: sonst las ein Thread eine halb geschriebene Datei. */
    private val sperre = Any()

    fun load(): AppSettings = synchronized(sperre) {
        val file = settingsFile
        val lastModified = file.lastModified()  // 0 wenn Datei fehlt
        cache?.let { if (it.lastModified == lastModified) return it.settings }

        val settings = try {
            if (lastModified != 0L) {
                json.decodeFromString<AppSettings>(file.readText())
            } else {
                AppSettings()
            }
        } catch (_: Exception) {
            // Datei nicht lesbar (z.B. Tippfehler beim Bearbeiten von Hand): Kopie ablegen, bevor das
            // naechste save() sie ueberschreibt, und mit dem letzten guten Stand weiterarbeiten.
            // Vorher wurden still die Vorgaben genommen und spaeter gespeichert: alles samt API-Key weg.
            try {
                file.copyTo(File(file.parentFile, file.name + ".defekt"), overwrite = true)
            } catch (_: Exception) { }
            cache?.settings ?: AppSettings()
        }
        cache = Cached(settings, lastModified)
        return settings
    }

    fun save(settings: AppSettings) = synchronized(sperre) {
        try {
            val file = settingsFile
            // Erst in eine Zwischendatei, dann ersetzen: eine abgebrochene Schreibung hinterlaesst keine halbe Datei
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(AppSettings.serializer(), settings))
            try {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            cache = Cached(settings, file.lastModified())
        } catch (_: Exception) {
            // Stille Fehlerbehandlung — Settings sind nicht kritisch
        }
    }

    // ================================================================
    // Preset-Komfort-Methoden
    // ================================================================

    fun loadPresets(): List<FilterPreset> = load().filterPresets

    fun savePreset(preset: FilterPreset) {
        val settings = load()
        // Vorhandenes Preset mit gleichem Namen ersetzen
        val updated = settings.filterPresets.filter { it.name != preset.name } + preset
        save(settings.copy(filterPresets = updated))
    }

    fun deletePreset(name: String) {
        val settings = load()
        save(settings.copy(filterPresets = settings.filterPresets.filter { it.name != name }))
    }
}
