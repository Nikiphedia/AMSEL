package ch.etasystems.amsel.core.classifier

import ch.etasystems.amsel.core.filter.ErkennungsVorfilter
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import ch.etasystems.amsel.core.audio.AudioResampler
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.data.SpeciesRegistry
import ch.etasystems.amsel.data.resolvedModelDir
import ch.etasystems.amsel.core.audio.SilenceDetector
import ch.etasystems.amsel.core.AmselDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs

/**
 * ONNX-Classifier fuer Roh-Audio-Modelle (kein Mel-Spektrogramm noetig).
 * Der Klassenname ist historisch: was das Modell erwartet (Rate, Fensterlaenge, Normierung,
 * Umrechnung, Label-Format), steht im [ModellAdapter]. BirdNET V3 ist die Vorgabe, Perch v2
 * die zweite Zeile der Tabelle.
 *
 * BirdNET V3 erwartet:
 * - Input: [batch, samples] Float32, 32 kHz Mono
 * - Output: (embeddings, predictions) — predictions [batch, 11560]
 *
 * Standard-Modellpfad: ~/Documents/AMSEL/models/birdnet_v3.onnx
 * Labels: ~/Documents/AMSEL/models/birdnet_v3_labels.csv (Semikolon-CSV)
 */
/** Statistik eines classify()-Aufrufs (Chunk-Zaehler). */
data class ClassifyStats(
    val totalChunks: Int,
    val skippedChunks: Int,
    val classifiedChunks: Int,
    /** Dauer des Umtaktens auf die Modellrate */
    val resampleMs: Double = 0.0,
    /** Dauer der Inferenz ueber alle Fenster (Wanduhr) */
    val inferenzMs: Double = 0.0
)

class OnnxBirdNetV3(
    modelPath: String? = null,
    labelsPath: String? = null,
    val adapter: ModellAdapter = ModellAdapterTabelle.BIRDNET_V3,
    /** GPU oder CPU; null = aus den Einstellungen (beim ersten Laden der Session gelesen) */
    private val inferenzWunsch: InferenzWunsch? = null
) : AudioClassifier {

    companion object {
        private val logger = LoggerFactory.getLogger(OnnxBirdNetV3::class.java)

        /** Fenster je run() auf der GPU. Gemessen RTX 5060 Ti: 16 und 64 gleich schnell, 1 etwa 4x langsamer. */
        private const val GPU_STAPEL = 16

        /** Standard-Modellverzeichnis */
        private fun defaultModelsDir(): File {
            return SettingsStore.load().resolvedModelDir().also { it.mkdirs() }
        }

        /** Modellordner aus den Einstellungen. */
        fun modellOrdner(): File = defaultModelsDir()

        /** Sucht das V3-Modell im Standard-Verzeichnis */
        fun findModel(): File? {
            val dir = defaultModelsDir()
            return listOf(
                "birdnet_v3.onnx",
                "BirdNET+_V3.0-preview3_Global_11K_FP16.onnx",
                "BirdNET+_V3.0-preview3_Global_11K_FP32.onnx"
            ).map { File(dir, it) }.firstOrNull { it.exists() }
        }

        /**
         * Klassifikator fuer eine ONNX-Datei im Modellordner. Die Modellart ergibt sich aus dem
         * Dateinamen, die Labels aus "<Name>_labels.csv" (bei BirdNET ersatzweise die bekannten Namen).
         * @return null wenn die Datei fehlt oder keine ONNX-Datei ist
         */
        fun fuerDatei(dateiname: String, ordner: File = defaultModelsDir(), inferenzWunsch: InferenzWunsch? = null): OnnxBirdNetV3? {
            val datei = File(ordner, dateiname)
            if (!datei.isFile || datei.extension.lowercase() != "onnx") return null
            val adapter = ModellAdapterTabelle.fuerDatei(dateiname, ordner)
            val eigeneLabels = File(ordner, datei.nameWithoutExtension + "_labels.csv")
            val labels = when {
                adapter.profil != null -> File(ordner, adapter.profil.labels.datei).absolutePath
                eigeneLabels.exists() || adapter !== ModellAdapterTabelle.BIRDNET_V3 -> eigeneLabels.absolutePath
                // BirdNET: bekannte Label-Dateien im selben Ordner suchen
                else -> (findLabels(ordner) ?: File(ordner, "birdnet_v3_labels.csv")).absolutePath
            }
            return OnnxBirdNetV3(datei.absolutePath, labels, adapter, inferenzWunsch)
        }

        /**
         * Klassifikator fuer die Auswahl aus dem Modell-Dialog. Unbekannte, fehlende oder
         * unvollstaendige Auswahl: BirdNET wie bisher, nie ein Absturz.
         */
        fun fuerAuswahl(dateiname: String, ordner: File = defaultModelsDir()): OnnxBirdNetV3 {
            val gewaehlt = fuerDatei(dateiname, ordner)
            val brauchbar = gewaehlt != null && gewaehlt.isAvailable() &&
                (gewaehlt.adapter !== ModellAdapterTabelle.BIRDNET_V3 || dateiname.contains("birdnet", ignoreCase = true))
            if (brauchbar) return gewaehlt!!
            if (dateiname != "_python_bridge" && gewaehlt?.isAvailable() != true) {
                logger.warn("Gewaehltes Modell {} nicht verwendbar (Datei oder Labels fehlen) - nehme BirdNET", dateiname)
            }
            return OnnxBirdNetV3()
        }

        /**
         * Selbstpruefung fuer die Auswahl im Modell-Dialog.
         * @return null wenn das Modell aktiviert werden darf, sonst der Grund in Worten
         */
        fun pruefeAuswahl(dateiname: String, ordner: File = defaultModelsDir()): String? {
            if (dateiname == "_python_bridge") return null
            // Fehlerhaftes Profil daneben: den Grund nennen, nicht still als BirdNET pruefen
            ModellProfil.fehler(File(ordner, dateiname))?.let { return "Modellprofil fehlerhaft: $it" }
            val klassifikator = fuerDatei(dateiname, ordner) ?: return "Modelldatei fehlt: $dateiname"
            return try { klassifikator.pruefen() } finally { klassifikator.close() }
        }

        /**
         * Sucht die V3-Labels im Ordner: zuerst die bekannten Namen, dann jede CSV mit
         * "BirdNET", "V3" und "Label" im Namen (andere Vorabversion, Kopie mit anderem Namen).
         */
        fun findLabels(dir: File = defaultModelsDir()): File? {
            val bekannt = listOf(
                "birdnet_v3_labels.csv",
                "BirdNET+_V3.0-preview3_Global_11K_Labels.csv"
            ).map { File(dir, it) }.firstOrNull { it.isFile }
            if (bekannt != null) return bekannt
            return dir.listFiles { f ->
                val n = f.name.lowercase()
                f.isFile && n.endsWith(".csv") && "birdnet" in n && "v3" in n && "label" in n
            }?.minByOrNull { it.name }
        }

        /** Hinweis fuer die Meldung "Label-Datei fehlt", damit klar ist, was wohin gehoert. */
        internal const val BIRDNET_LABEL_HINWEIS =
            "BirdNET V3 braucht die Label-CSV zum Modell (z.B. BirdNET+_V3.0-preview3_Global_11K_Labels.csv) im selben Ordner"
    }

    override val name: String = adapter.name
    override val version: String = adapter.version
    override val inputSampleRate: Int = adapter.sampleRate

    private val modelFile: File
    private val labelsFile: File

    private var ortSession: OrtSession? = null
    /** Name des Eingangs und des Prediction-Ausgangs, einmal beim Laden bestimmt. */
    private var inputName: String = ""
    private var predictionOutput: String? = null
    /** Eingang ohne Stapel-Dimension ([Samples] statt [n, Samples], z.B. Nighthawk): je run() ein Fenster */
    private var eingangEinDim = false
    private var sessionFailed = false
    /** Session rechnet mit CUDA (dann mehrere Fenster je run()) */
    @Volatile private var aufGpu = false
    /** GPU-Session mit der DFT als Matrix: dann braucht es kaum CPU-Threads (siehe [OnnxDftUmbau]) */
    @Volatile private var dftAufGpu = false
    private var ladeFehler: String? = null
    private var labels = ModellLabels(emptyList(), emptyList(), BooleanArray(0))

    override val speciesCount: Int
        get() = labels.istArt.count { it }

    /** Statistik des letzten classify()-Aufrufs (Chunk-Zaehler fuer PerformanceLog). */
    var lastClassifyStats: ClassifyStats? = null
        private set

    init {
        modelFile = if (modelPath != null) File(modelPath) else (findModel() ?: File(defaultModelsDir(), "birdnet_v3.onnx"))
        labelsFile = if (labelsPath != null) File(labelsPath) else (findLabels() ?: File(defaultModelsDir(), "birdnet_v3_labels.csv"))
    }

    override fun isAvailable(): Boolean = modelFile.exists() && labelsFile.exists()

    override suspend fun classify(
        samples: FloatArray,
        sampleRate: Int,
        chunkDurationSec: Float,
        overlap: Float,
        minConfidence: Float,
        topN: Int
    ): List<ClassifierResult> {
        if (samples.isEmpty()) return emptyList()
        val zielRate = adapter.sampleRate
        // Modelle mit festem Eingang bestimmen die Fensterlaenge selbst
        @Suppress("NAME_SHADOWING")
        val chunkDurationSec = if (adapter.fensterFest) adapter.fensterSek else chunkDurationSec

        // Fehler werden nach aussen gegeben (nicht als leere Liste): sonst sieht ein defektes
        // Modell aus wie "keine Voegel", und der Aufrufer kann nicht auf die Python-Bridge ausweichen.
        if (!isAvailable()) {
            throw IllegalStateException(
                "${adapter.name}-Modell oder Labels nicht gefunden: ${modelFile.absolutePath}, ${labelsFile.absolutePath}"
            )
        }

        // Ultraschall-Modell: eine Quelle mit kleinerer Rate wird nicht hochgerechnet (wie PIROL)
        adapter.profil?.minQuellrate?.let { mindestens ->
            if (sampleRate < mindestens) throw IllegalStateException(
                "${adapter.name} braucht Aufnahmen mit mindestens $mindestens Hz, diese hat $sampleRate Hz"
            )
        }

        val session = ensureSession()
            ?: throw IllegalStateException("${adapter.name}-Modell konnte nicht geladen werden: ${modelFile.absolutePath}")

        return try {
            // 1. Resample auf 32 kHz
            val resampleStart = System.nanoTime()
            val einstellungen = SettingsStore.load()
            // Vorfilter wie PIROL: Hochpass 200 Hz auf die ganze Strecke, Spitze je Fenster (unten)
            val vorfilter = einstellungen.erkennungsVorfilter
            val resampled = (if (sampleRate != zielRate) {
                AudioResampler.resample(samples, sampleRate, zielRate, adapter.resamplerUmNyquist)
            } else {
                samples
            }).let { r ->
                if (!vorfilter) r
                else (if (r === samples) r.copyOf() else r).also { ErkennungsVorfilter.hochpass(it, zielRate) }
            }

            val resampleMs = (System.nanoTime() - resampleStart) / 1_000_000.0

            // 2. Chunk-Ranges berechnen (keine Kopien)
            // gerundet wie PIROL (round(sampleRate * windowSec)); bei ganzzahligem Produkt gleich wie bisher
            val chunkSamples = Math.round(zielRate * chunkDurationSec.toDouble()).toInt()
            val hopSamples = if (overlap > 0f) {
                (chunkSamples - (zielRate * overlap).toInt()).coerceAtLeast(1)
            } else {
                chunkSamples
            }
            val chunkRanges = splitIntoChunkRanges(resampled.size, chunkSamples, hopSamples)

            // 2b. Stille-Detektion: Chunks unter Schwelle ueberspringen (nur wenn in den Einstellungen aktiviert)
            val skipSilence = einstellungen.birdnetSkipSilence
            var skippedChunks = 0
            val activeRanges = chunkRanges.mapIndexedNotNull { index, range ->
                if (skipSilence && SilenceDetector.isSilent(resampled, range.first, range.last - range.first + 1)) {
                    skippedChunks++
                    null
                } else {
                    IndexedValue(index, range)
                }
            }

            lastClassifyStats = ClassifyStats(
                totalChunks = chunkRanges.size,
                skippedChunks = skippedChunks,
                classifiedChunks = chunkRanges.size - skippedChunks,
                resampleMs = resampleMs
            )

            if (skippedChunks > 0) {
                logger.info("Stille-Skip: {} von {} Chunks uebersprungen ({} %)",
                    skippedChunks, chunkRanges.size, (skippedChunks * 100 / chunkRanges.size))
            }

            // 3. Parallel klassifizieren (nur aktive Chunks)
            // Jede Coroutine kopiert ihren Chunk lokal — vermeidet shared-buffer Konflikte
            // Auf der GPU mehrere Fenster je run() (gemessen: Stapel 16 ~4x schneller als einzeln),
            // auf der CPU einzeln wie bisher (Stapel brachte dort nichts, siehe Messung B3)
            val stapel = if (aufGpu && predictionOutput != null && !eingangEinDim) GPU_STAPEL else 1
            // Rechnet die DFT auf der GPU, reichen 4 Laeufe (gemessen gleich schnell wie 11): weniger CPU-Last
            // Im Hintergrund (Einstellung): halbe Threads, tiefe Prioritaet; gilt ab dem naechsten Abschnitt
            val dispatcher = when {
                aufGpu && dftAufGpu -> AmselDispatchers.InferenceGpu
                aufGpu -> AmselDispatchers.Inference  // GPU ohne Umbau: "im Hintergrund" gilt nur fuer die CPU
                // Systemeigenschaft amsel.hintergrund nur fuer Messlaeufe (Benchmark --hintergrund)
                System.getProperty("amsel.hintergrund")?.toBoolean() ?: einstellungen.scanImHintergrund ->
                    AmselDispatchers.InferenceHintergrund
                else -> AmselDispatchers.Inference
            }
            val inferenzStart = System.nanoTime()
            val allResults = coroutineScope {
                activeRanges.chunked(stapel).map { gruppe ->
                    async(dispatcher) {
                        val chunks = gruppe.map { (_, range) ->
                            val chunk = FloatArray(chunkSamples)
                            val copyLen = range.last - range.first + 1
                            System.arraycopy(resampled, range.first, chunk, 0, copyLen)
                            // Rest bleibt 0 (Zero-Padding falls letzter Chunk kuerzer)
                            // Modelle mit eigener Spitze (Perch) behalten sie, sonst die des Vorfilters
                            val spitze = adapter.spitze ?: if (vorfilter) ErkennungsVorfilter.SPITZE else null
                            spitze?.let { aufSpitzeNormieren(chunk, it) }
                            chunk
                        }
                        // Letzte Gruppe mit Stille auffuellen: jede neue Stapelgroesse loest bei cuDNN eine
                        // teure Suche nach dem schnellsten Rechenweg aus. Die Fuellfenster werden verworfen.
                        val aufgefuellt = if (stapel > 1 && chunks.size < stapel) {
                            chunks + List(stapel - chunks.size) { FloatArray(chunkSamples) }
                        } else chunks
                        val roh = rohScores(session, aufgefuellt)
                        gruppe.indices.flatMap { i ->
                            val startTimeSec = gruppe[i].index * hopSamples.toFloat() / zielRate
                            kandidaten(roh[i], startTimeSec, chunkDurationSec, minConfidence)
                        }
                    }
                }.awaitAll().flatten()
            }

            lastClassifyStats = lastClassifyStats?.copy(inferenzMs = (System.nanoTime() - inferenzStart) / 1_000_000.0)

            // 4. Sortieren (Filterung passiert bereits in classifyChunk)
            val sorted = allResults.sortedByDescending { it.confidence }
            if (topN > 0) sorted.take(topN) else sorted
        } catch (e: CancellationException) {
            throw e  // Abbruch durchreichen, nicht als Fehler behandeln
        } catch (e: Exception) {
            logger.error("Klassifikation fehlgeschlagen", e)
            throw e
        }
    }

    /**
     * Klassifiziert einen einzelnen Audio-Chunk.
     */
    private fun classifyChunk(
        session: OrtSession,
        chunk: FloatArray,
        startTimeSec: Float,
        chunkDurationSec: Float,
        minConfidence: Float
    ): List<ClassifierResult> =
        kandidaten(rohScores(session, listOf(chunk))[0], startTimeSec, chunkDurationSec, minConfidence)

    /**
     * Rohe Modellausgaben fuer gleich lange Fenster, ein run() fuer alle (Eingang [n, samples]).
     * Mehr als ein Fenster nur mit bekanntem Prediction-Ausgang.
     */
    private fun rohScores(session: OrtSession, chunks: List<FloatArray>): List<FloatArray> {
        val env = OrtEnvironment.getEnvironment()
        val laenge = chunks[0].size
        val eingabe = if (chunks.size == 1) chunks[0] else FloatArray(chunks.size * laenge).also { alle ->
            chunks.forEachIndexed { i, c -> System.arraycopy(c, 0, alle, i * laenge, laenge) }
        }
        val form = if (eingangEinDim) {
            require(chunks.size == 1) { "Eingang ohne Stapel-Dimension: nur ein Fenster je Aufruf" }
            longArrayOf(laenge.toLong())
        } else longArrayOf(chunks.size.toLong(), laenge.toLong())
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(eingabe), form)

        return try {
            // Das Result haelt nativen Speicher und muss geschlossen werden; die Scores sind eine Java-Kopie.
            // Ist der Prediction-Ausgang bekannt, wird nur er angefordert (keine Kopie der Embeddings).
            val predName = predictionOutput
            if (predName != null) {
                session.run(mapOf(inputName to tensor), setOf(predName)).use { result ->
                    zeilen(result[0].value, chunks.size)
                }
            } else {
                session.run(mapOf(inputName to tensor)).use { result ->
                    listOf(extractPredictions(result, session))
                }
            }
        } finally {
            tensor.close()
        }
    }

    /** Ausgang [n, klassen] als n Zeilen; fehlt etwas, leere Zeilen (dann keine Kandidaten). */
    private fun zeilen(output: Any?, n: Int): List<FloatArray> {
        @Suppress("UNCHECKED_CAST")
        val z = (output as? Array<FloatArray>)?.toList() ?: listOfNotNull(flattenOutput(output))
        return List(n) { z.getOrNull(it) ?: FloatArray(0) }
    }

    /** Kandidaten eines Fensters aus den rohen Modellausgaben. */
    private fun kandidaten(
        roh: FloatArray,
        startTimeSec: Float,
        chunkDurationSec: Float,
        minConfidence: Float
    ): List<ClassifierResult> {
        val endTimeSec = startTimeSec + chunkDurationSec
        // Profil mit eigener Mindestschwelle: es gilt die hoehere (wie PIROL)
        val schwelle = maxOf(minConfidence, adapter.profil?.minKonfidenz ?: 0f)
        // Softmax ueber alle Klassen des Fensters (Profil), sonst Wert je Klasse
        val softmax = if (adapter.profil?.softmax == true) softmax(roh) else null

        // Alle Arten mit Index sammeln (Geraeuschklassen auslassen), Modellausgang in Wert 0..1
        // umrechnen und absteigend sortieren
        val scoredIndices = roh.indices
            .filter { it < labels.anzahl && labels.istArt[it] }
            .map { Pair(it, softmax?.get(it) ?: adapter.wert(roh[it])) }
            .sortedByDescending { it.second }

        // Mindestens 3 Kandidaten, aber alle ueber der Schwelle
        val aboveThreshold = scoredIndices.filter { it.second >= schwelle }
        val candidates = if (aboveThreshold.size >= 3 || adapter.profil != null) {
            // Profil-Modelle (PIROL, z.B. Nighthawk): nichts unter der Schwelle auffuellen (PIROL: Schwelle hart).
            // Sonst entstehen ohne eigene Profil-Schwelle je Fenster 3 Treffer, auch unter 0.01.
            aboveThreshold.take(10)
        } else {
            // Unter 3 ueber Schwelle: auffuellen mit naechstbesten
            scoredIndices.take(3.coerceAtLeast(aboveThreshold.size).coerceAtMost(10))
        }

        return candidates.map { (index, score) ->
            val sciName = labels.wissenschaftlich[index]
            // Ohne Trivialname im Label (Perch): englischer Name aus dem Artenregister, damit dieselbe
            // Art bei beiden Modellen gleich beschriftet ist; sonst den wissenschaftlichen Namen wiederholen
            val comName = labels.trivial[index].ifEmpty {
                SpeciesRegistry.getSpecies(sciName)?.commonNames?.get("en") ?: sciName
            }
            ClassifierResult(
                species = "${sciName}_${comName}",
                confidence = score,
                startTime = startTimeSec,
                endTime = endTimeSec,
                scientificName = sciName,
                modell = adapter.art
            )
        }
    }

    /**
     * Extrahiert die Predictions aus dem ONNX-Output.
     * V3.0 hat 2 Outputs: (embeddings, predictions).
     * Wir nehmen den Tensor mit der passenden Label-Anzahl, oder den letzten.
     */
    private fun extractPredictions(result: OrtSession.Result, session: OrtSession): FloatArray {
        val outputNames = session.outputNames.toList()

        // Bei 2 Outputs: predictions ist der zweite (Index 1)
        // Bei 1 Output: predictions ist der einzige
        val predIndex = if (outputNames.size >= 2) 1 else 0

        // Alternativ: den Output suchen dessen Dimension zur Label-Anzahl passt
        for (i in outputNames.indices) {
            val output = result[i].value
            val scores = flattenOutput(output)
            if (scores != null && (labels.anzahl == 0 || scores.size == labels.anzahl)) {
                return scores
            }
        }

        // Fallback: letzten Output nehmen
        val output = result[predIndex].value
        return flattenOutput(output) ?: FloatArray(0)
    }

    /**
     * Konvertiert ONNX-Output in ein flaches FloatArray.
     */
    private fun flattenOutput(output: Any?): FloatArray? {
        return when (output) {
            is Array<*> -> {
                // [batch, classes] → erste Batch-Zeile
                @Suppress("UNCHECKED_CAST")
                (output as? Array<FloatArray>)?.firstOrNull()
            }
            is FloatArray -> output
            else -> {
                logger.warn("Unbekanntes Output-Format: {}", output?.javaClass)
                null
            }
        }
    }

    /** Softmax ueber ein Fenster (numerisch stabil). */
    private fun softmax(roh: FloatArray): FloatArray {
        if (roh.isEmpty()) return roh
        val max = roh.max()
        val e = DoubleArray(roh.size) { kotlin.math.exp((roh[it] - max).toDouble()) }
        val summe = e.sum()
        return FloatArray(roh.size) { (e[it] / summe).toFloat() }
    }

    /** Skaliert das Fenster so, dass der groesste Betrag [spitze] ist. Reine Stille bleibt unveraendert. */
    private fun aufSpitzeNormieren(chunk: FloatArray, spitze: Float) {
        var max = 0f
        for (v in chunk) max = maxOf(max, abs(v))
        if (max <= 0f) return
        val faktor = spitze / max
        for (i in chunk.indices) chunk[i] *= faktor
    }

    /**
     * Audio in Chunk-Ranges aufteilen. Gibt Paare von (offset, length) zurueck
     * statt kopierte Arrays — die Daten werden direkt aus dem Quell-Array gelesen.
     */
    private fun splitIntoChunkRanges(
        totalSamples: Int,
        chunkSamples: Int,
        hopSamples: Int
    ): List<IntRange> {
        if (totalSamples <= 0) return emptyList()

        val ranges = mutableListOf<IntRange>()
        var offset = 0

        while (offset < totalSamples) {
            val end = minOf(offset + chunkSamples, totalSamples)
            ranges.add(offset until end)
            // Ueberlappende Fenster: sobald eines das Ende erreicht, sind die weiteren nur noch Teilstuecke davon
            if (end >= totalSamples) break
            offset += hopSamples
        }

        return ranges
    }

    /**
     * ONNX Session initialisieren (lazy) + Labels laden.
     */
    @Synchronized
    private fun ensureSession(): OrtSession? {
        if (ortSession != null) return ortSession
        if (sessionFailed) return null

        return try {
            val env = OrtEnvironment.getEnvironment()
            val wunsch = inferenzWunsch
                ?: SettingsStore.load().let { InferenzWunsch(it.gpuInferenz, it.gpuBibliothekOrdner) }
            val gpu = if (wunsch.gpu) gpuSession(env, wunsch) else null
            aufGpu = gpu != null
            val session = gpu ?: run {
                if (!wunsch.gpu) GpuInferenz.setzeZustand("CPU")
                env.createSession(modelFile.absolutePath, sessionOptionen())
            }
            ortSession = session

            // Labels laden
            loadLabels()

            // Eingang und Prediction-Ausgang einmal bestimmen: der Ausgang, dessen letzte
            // Dimension zur Label-Anzahl passt. Nicht eindeutig -> null, dann wird je Fenster gesucht.
            inputName = session.inputNames.first()
            eingangEinDim = (session.inputInfo[inputName]?.info as? TensorInfo)?.shape?.size == 1
            // Profil: der genannte Ausgang (Nighthawk hat vier); sonst nach der Label-Anzahl
            predictionOutput = adapter.profil?.ausgang?.takeIf { it in session.outputNames }
                ?: session.outputInfo.entries.filter { (_, node) ->
                    val shape = (node.info as? TensorInfo)?.shape
                    shape != null && shape.isNotEmpty() && shape.last() == labels.anzahl.toLong()
                }.map { it.key }.singleOrNull()

            // Modell-Info loggen
            logger.info("{} geladen: {}", adapter.name, modelFile.name)
            logger.info("  Input: {}", session.inputInfo.entries.joinToString { "${it.key}: ${it.value.info}" })
            logger.info("  Output: {}", session.outputInfo.entries.joinToString { "${it.key}: ${it.value.info}" })

            session
        } catch (e: Exception) {
            logger.error("Modell konnte nicht geladen werden: {}", modelFile.absolutePath, e)
            sessionFailed = true
            ladeFehler = e.message
            ortSession?.close()
            ortSession = null
            null
        }
    }

    private fun sessionOptionen() = OrtSession.SessionOptions().apply {
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        // Ein Thread je run(): die Parallelitaet kommt aus AmselDispatchers.Inference (viele Fenster
        // gleichzeitig). Gemessen in B3: schneller als wenige run() mit internem Thread-Pool.
        // Mit CUDA gilt das ebenso: die DFT des Modells laeuft auf der CPU, je run() ein Thread.
        setIntraOpNumThreads(1)
    }

    /**
     * Session mit CUDA, gepruefte mit einem Fenster Stille: fehlt cuDNN, scheitert erst der erste run().
     * @return null wenn die GPU nicht nutzbar ist (Grund in [GpuInferenz.zustand]), dann rechnet die CPU
     */
    private fun gpuSession(env: OrtEnvironment, wunsch: InferenzWunsch): OrtSession? {
        val opts = sessionOptionen()
        GpuInferenz.cudaAnmelden(opts, wunsch).use { anmeldung ->
            anmeldung.grund?.let {
                GpuInferenz.setzeZustand("CPU ($it)")
                logger.warn("GPU nicht nutzbar, rechne auf der CPU: {}", it)
                return null
            }
            // Fassung mit der DFT als Matrix (laeuft dann ganz auf der GPU); ohne passendes Muster das Original
            val gpuDatei = try { OnnxDftUmbau.gpuFassung(modelFile) } catch (e: Exception) { null }
            if (gpuDatei != null) {
                val umgebaut = try { env.createSession(gpuDatei.absolutePath, opts) } catch (e: Exception) {
                    logger.warn("GPU-Fassung nicht ladbar, nehme das Original: {}", e.message); null
                }
                if (umgebaut != null) {
                    val fehler = probe(env, umgebaut)
                    if (fehler == null) { dftAufGpu = true; return gpuBereit(umgebaut) }
                    umgebaut.close()
                    logger.warn("GPU-Fassung rechnet nicht ({}), versuche das Original auf der GPU", fehler.message)
                }
            }
            // Original auf der GPU (DFT dann auf der CPU)
            dftAufGpu = false
            val original = try { env.createSession(modelFile.absolutePath, opts) } catch (e: Exception) {
                GpuInferenz.setzeZustand("CPU (Modell lässt sich mit CUDA nicht laden: ${e.message})")
                logger.warn("Modell mit CUDA nicht ladbar, rechne auf der CPU", e)
                return null
            }
            val fehler = probe(env, original)
            if (fehler != null) {
                original.close()
                GpuInferenz.setzeZustand("CPU (GPU-Proberechnung fehlgeschlagen: ${fehler.message})")
                logger.warn("GPU-Proberechnung fehlgeschlagen, rechne auf der CPU", fehler)
                return null
            }
            // Das Original rechnet auf der GPU, die umgebaute Fassung nicht: sie ist fehlerhaft, nicht wieder nehmen
            if (gpuDatei != null) OnnxDftUmbau.verwerfen(modelFile)
            return gpuBereit(original)
        }
    }

    /**
     * Probe gleich in der Stapelgroesse des Scans (waermt cuDNN fuer genau diese Form vor).
     * @return null wenn sie rechnet, sonst der Fehler (z.B. fehlendes cuDNN, das erst beim ersten run() auffaellt)
     */
    private fun probe(env: OrtEnvironment, session: OrtSession): Exception? = try {
        val fenster = Math.round(adapter.sampleRate * adapter.fensterSek.toDouble()).toInt()
        val start = System.nanoTime()
        // Eingang ohne Stapel-Dimension: ein Fenster, sonst gleich der Stapel des Scans
        val einDim = (session.inputInfo[session.inputNames.first()]?.info as? TensorInfo)?.shape?.size == 1
        val form = if (einDim) longArrayOf(fenster.toLong()) else longArrayOf(GPU_STAPEL.toLong(), fenster.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(form.fold(1L) { a, b -> a * b }.toInt())), form).use { t ->
            session.run(mapOf(session.inputNames.first() to t)).close()
        }
        logger.info("{} rechnet auf der GPU (CUDA), Proberechnung {} ms", adapter.name, (System.nanoTime() - start) / 1_000_000)
        null
    } catch (e: Exception) { e }

    private fun gpuBereit(session: OrtSession): OrtSession {
        GpuInferenz.setzeZustand(if (dftAufGpu) "GPU (CUDA, Spektrogramm im Modell ebenfalls auf der GPU)" else "GPU (CUDA)")
        return session
    }

    /** Labels im Format der Modellart laden. Fehler bleiben nicht still: ohne Labels ist das Modell unbrauchbar. */
    private fun loadLabels() {
        adapter.profil?.let { p ->
            labels = ModellProfil.labelsLesen(labelsFile, p.labels, p.ignorieren)
            logger.info("Labels geladen (Profil {}): {} Klassen, davon {} gemeldet", p.id, labels.anzahl, labels.istArt.count { it })
            return
        }
        val synonyme = if (adapter.labelFormat == LabelFormat.NAMENSLISTE) ModellAdapterTabelle.perchSynonyme else emptyMap()
        labels = ModellAdapterTabelle.labelsLesen(labelsFile, adapter.labelFormat, synonyme)
        logger.info("Labels geladen: {} Klassen, davon {} Arten", labels.anzahl, labels.istArt.count { it })
    }

    /**
     * Selbstpruefung beim Aktivieren eines Modells: laden, Eingang und Ausgang gegen Modellart und
     * Labels pruefen, ein Fenster Stille rechnen.
     * @return null wenn alles passt, sonst der Grund in Worten
     */
    fun pruefen(): String? {
        if (!modelFile.exists()) return "Modelldatei fehlt: ${modelFile.name}"
        if (!labelsFile.exists()) {
            return "Label-Datei fehlt: ${labelsFile.name} in ${labelsFile.parent}" +
                (if (adapter === ModellAdapterTabelle.BIRDNET_V3) ". $BIRDNET_LABEL_HINWEIS." else "")
        }
        // Profil: Pruefsummen wie beim Import in PIROL (falsche oder halb kopierte Datei)
        adapter.profil?.let { p ->
            if (ModellProfil.sha256(modelFile) != p.modellSha256) return "Prüfsumme von ${modelFile.name} stimmt nicht mit dem Profil überein"
            val labelSumme = p.labels.sha256?.lowercase()
            if (labelSumme != null && ModellProfil.sha256(labelsFile) != labelSumme) return "Prüfsumme von ${labelsFile.name} stimmt nicht mit dem Profil überein"
        }
        val session = ensureSession() ?: return "Modell lässt sich nicht laden: ${ladeFehler ?: modelFile.name}"
        if (labels.anzahl == 0) return "Label-Datei ${labelsFile.name} enthaelt keine Namen"

        val fenster = Math.round(adapter.sampleRate * adapter.fensterSek.toDouble()).toInt()
        val eingang = (session.inputInfo[inputName]?.info as? TensorInfo)?.shape
        val fest = eingang?.lastOrNull()?.takeIf { it > 0 }
        if (fest != null && fest != fenster.toLong()) {
            return "Modell erwartet $fest Samples je Fenster, ${adapter.name} rechnet mit $fenster"
        }
        adapter.profil?.let { p ->
            if (p.ausgang !in session.outputNames) return "Ausgang \"${p.ausgang}\" aus dem Profil fehlt im Modell"
            val form = (session.outputInfo[p.ausgang]?.info as? TensorInfo)?.shape
            if (form != null && form.last() > 0 && form.last() != labels.anzahl.toLong()) {
                return "Ausgang ${p.ausgang} hat ${form.last()} Werte, ${labelsFile.name} nennt ${labels.anzahl} Namen"
            }
        }
        if (predictionOutput == null) {
            return "Kein Ausgang des Modells hat ${labels.anzahl} Werte (so viele Namen stehen in ${labelsFile.name})"
        }
        return try {
            val start = System.nanoTime()
            classifyChunk(session, FloatArray(fenster), 0f, adapter.fensterSek, 0f)
            logger.info("Selbstpruefung {}: ein Fenster in {} ms", modelFile.name, (System.nanoTime() - start) / 1_000_000)
            null
        } catch (e: Exception) {
            "Proberechnung fehlgeschlagen: ${e.message}"
        }
    }

    override fun close() {
        try {
            ortSession?.close()
            ortSession = null
            aufGpu = false
            dftAufGpu = false
        } catch (e: Exception) {
            logger.error("Fehler beim Schliessen der ONNX-Session", e)
        }
    }
}
