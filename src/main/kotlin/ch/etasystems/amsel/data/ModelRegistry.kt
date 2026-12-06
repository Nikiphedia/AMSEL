package ch.etasystems.amsel.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File

@Serializable
data class ModelEntry(
    val filename: String,
    val labelsFilename: String? = null,
    val name: String,
    val version: String = "",
    val type: String,
    val speciesCount: Int? = null,
    val fileSizeMB: Long? = null
)

@Serializable
data class ModelsConfig(
    val activeModel: String = "birdnet_v3.onnx",
    val models: List<ModelEntry> = emptyList()
)

/**
 * Ein bekanntes Modell das heruntergeladen werden kann.
 */
data class DownloadableModel(
    val id: String,
    val name: String,
    val description: String,
    val downloadUrl: String,
    val labelsUrl: String? = null,
    val expectedFilename: String,
    val labelsFilename: String? = null,
    val expectedSizeMB: Long,
    val type: String
)

/** Bekannte Modelle die heruntergeladen werden koennen. */
val KNOWN_MODELS = listOf(
    DownloadableModel(
        id = "birdnet_v3",
        name = "BirdNET V3.0 (ONNX)",
        description = "11560 Arten, 32kHz, ~50 MB",
        downloadUrl = "",  // TODO: Korrekte ONNX-V3-URL eintragen (Modell manuell kopieren)
        labelsUrl = null,
        expectedFilename = "birdnet_v3.onnx",
        labelsFilename = "birdnet_v3_labels.csv",
        expectedSizeMB = 50,
        type = "birdnet_v3"
    ),
    DownloadableModel(
        id = "efficientnet_embedding",
        name = "EfficientNet Embedding (ONNX)",
        description = "Audio-Embeddings für Ähnlichkeitssuche — manuell kopieren (kein Download verfügbar)",
        downloadUrl = "",
        expectedFilename = "efficientnet_embedding.onnx",
        expectedSizeMB = 25,
        type = "embedding"
    )
)

class ModelRegistry(
    private val modelsDir: File = defaultModelsDir()
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val configFile get() = File(modelsDir, "models.json")

    companion object {
        private fun defaultModelsDir(): File {
            return SettingsStore.load().resolvedModelDir().also { it.mkdirs() }
        }
    }

    fun load(): ModelsConfig {
        modelsDir.mkdirs()
        return try {
            if (configFile.exists()) {
                val config = json.decodeFromString<ModelsConfig>(configFile.readText())
                // Ergaenze ggf. fehlende Modelle aus Ordner-Scan
                val scanned = scanModels()
                val knownFilenames = config.models.map { it.filename }.toSet()
                val newModels = scanned.filter { it.filename !in knownFilenames }
                if (newModels.isNotEmpty()) {
                    val updated = config.copy(models = config.models + newModels)
                    save(updated)
                    updated
                } else {
                    config
                }
            } else {
                val scanned = scanModels()
                val config = ModelsConfig(models = scanned)
                save(config)
                config
            }
        } catch (e: Exception) {
            logger.warn("models.json lesen fehlgeschlagen: {}", e.message)
            val scanned = scanModels()
            ModelsConfig(models = scanned)
        }
    }

    fun save(config: ModelsConfig) {
        try {
            modelsDir.mkdirs()
            configFile.writeText(json.encodeToString(ModelsConfig.serializer(), config))
        } catch (e: Exception) {
            logger.warn("models.json schreiben fehlgeschlagen: {}", e.message)
        }
    }

    fun scanModels(): List<ModelEntry> {
        if (!modelsDir.exists()) return emptyList()

        val entries = mutableListOf<ModelEntry>()

        val onnxFiles = modelsDir.listFiles { f -> f.extension.lowercase() == "onnx" } ?: emptyArray()
        for (onnxFile in onnxFiles) {
            val entry = classifyModel(onnxFile)
            entries.add(entry)
        }

        // Virtueller Eintrag fuer Python-Bridge (BirdNET V2.4)
        entries.add(
            ModelEntry(
                filename = "_python_bridge",
                name = "BirdNET V2.4 (Python)",
                version = "2.4",
                type = "birdnet_v2",
                speciesCount = 6362,
                fileSizeMB = null
            )
        )

        return entries
    }

    fun addModel(sourceFile: File, labelsFile: File?): ModelEntry {
        modelsDir.mkdirs()
        val targetOnnx = File(modelsDir, sourceFile.name)
        kopieren(sourceFile, targetOnnx)

        // Modellprofil daneben (pirol-model/1, z.B. Nighthawk aus PIROL): Profil und die Label-Dateien,
        // die es nennt, mitnehmen. Pruefsummen, Eingang und Ausgang prueft AMSEL beim Aktivieren.
        val profil = ch.etasystems.amsel.core.classifier.ModellProfil.profilDatei(sourceFile).takeIf { it.isFile }
        if (profil != null) {
            kopieren(profil, File(modelsDir, profil.name))
            for (name in ch.etasystems.amsel.core.classifier.ModellProfil.labelDateien(profil.readText(Charsets.UTF_8))) {
                val quelle = File(sourceFile.absoluteFile.parentFile, name)
                if (quelle.isFile) kopieren(quelle, File(modelsDir, name))
            }
        }

        val targetLabels = if (labelsFile != null) {
            val lf = File(modelsDir, labelsFile.name)
            kopieren(labelsFile, lf)
            lf
        } else null

        val gefunden = classifyModel(targetOnnx)
        val entry = gefunden.copy(
            labelsFilename = targetLabels?.name ?: gefunden.labelsFilename
        )

        val config = load()
        val updated = config.copy(
            models = config.models.filter { it.filename != entry.filename } + entry
        )
        save(updated)

        return entry
    }

    /** Kopieren; liegt die Datei schon im Modellordner, nichts tun (copyTo loeschte sie sonst vorher). */
    private fun kopieren(quelle: File, ziel: File) {
        if (quelle.canonicalFile == ziel.canonicalFile) return
        quelle.copyTo(ziel, overwrite = true)
    }

    fun removeModel(filename: String) {
        val config = load()
        val model = config.models.find { it.filename == filename } ?: return

        // BirdNET-Modelle nicht loeschen
        if (model.type == "birdnet_v3" || model.type == "birdnet_v2") return

        File(modelsDir, filename).delete()
        // Label-Datei nur loeschen, wenn kein anderes Modell sie nennt (z.B. FP16 und FP32 mit gemeinsamen Labels)
        val nochGebraucht = config.models.filter { it.filename != filename }.mapNotNull { it.labelsFilename }.toSet()
        if (model.labelsFilename != null && model.labelsFilename !in nochGebraucht) {
            File(modelsDir, model.labelsFilename).delete()
        }
        // Modellprofil daneben (pirol-model/1) samt den weiteren Label-Dateien, die es nennt
        // (z.B. Nebenausgaenge), soweit kein anderes Modell sie braucht
        val profil = File(modelsDir, File(filename).nameWithoutExtension + ch.etasystems.amsel.core.classifier.ModellProfil.ENDUNG)
        if (profil.isFile) {
            val genannt = try {
                ch.etasystems.amsel.core.classifier.ModellProfil.labelDateien(profil.readText(Charsets.UTF_8))
            } catch (_: Exception) { emptyList() }
            for (name in genannt) if (name !in nochGebraucht) File(modelsDir, name).delete()
            profil.delete()
        }

        val updated = config.copy(
            models = config.models.filter { it.filename != filename },
            activeModel = if (config.activeModel == filename) "birdnet_v3.onnx" else config.activeModel
        )
        save(updated)
    }

    /** Prueft ob ein bekanntes Modell bereits im models-Ordner liegt. */
    fun isModelInstalled(model: DownloadableModel): Boolean {
        return File(modelsDir, model.expectedFilename).exists()
    }

    fun isModelAvailable(filename: String): Boolean {
        if (filename == "_python_bridge") return true
        return File(modelsDir, filename).exists()
    }

    private fun classifyModel(onnxFile: File): ModelEntry {
        val name = onnxFile.nameWithoutExtension
        val sizeMB = onnxFile.length() / (1024 * 1024)

        // Eigenes Modell mit Profil (pirol-model/1, z.B. Nighthawk aus PIROL)
        ch.etasystems.amsel.core.classifier.ModellProfil.fuerModell(onnxFile)?.let { p ->
            val lf = File(modelsDir, p.labels.datei)
            return ModelEntry(
                filename = onnxFile.name,
                labelsFilename = lf.name.takeIf { lf.exists() },
                name = p.name,
                version = "",
                type = "custom",
                speciesCount = if (lf.exists()) countCsvLines(lf) else null,
                fileSizeMB = sizeMB
            )
        }

        // Labels-Datei suchen (gleicher Name mit .csv)
        val labelsFile = File(modelsDir, "${onnxFile.nameWithoutExtension}_labels.csv").takeIf { it.exists() }
            ?: ch.etasystems.amsel.core.classifier.OnnxBirdNetV3.findLabels(modelsDir)

        val labelsCount = labelsFile?.let { countCsvLines(it) }

        return when {
            name.contains("birdnet_v3", ignoreCase = true) ||
            name.contains("BirdNET+_V3", ignoreCase = true) -> ModelEntry(
                filename = onnxFile.name,
                labelsFilename = labelsFile?.name,
                name = "BirdNET V3.0",
                version = "preview3",
                type = "birdnet_v3",
                speciesCount = labelsCount ?: 11560,
                fileSizeMB = sizeMB
            )
            name.contains("perch", ignoreCase = true) -> ModelEntry(
                filename = onnxFile.name,
                labelsFilename = File(modelsDir, "${onnxFile.nameWithoutExtension}_labels.csv").takeIf { it.exists() }?.name,
                name = "Perch",
                version = "2.0",
                type = "custom",
                speciesCount = File(modelsDir, "${onnxFile.nameWithoutExtension}_labels.csv").takeIf { it.exists() }?.let { countCsvLines(it) },
                fileSizeMB = sizeMB
            )
            name.contains("efficientnet", ignoreCase = true) -> ModelEntry(
                filename = onnxFile.name,
                labelsFilename = labelsFile?.name,
                name = "EfficientNet Bird",
                version = "",
                type = "custom",
                speciesCount = labelsCount,
                fileSizeMB = sizeMB
            )
            else -> ModelEntry(
                filename = onnxFile.name,
                labelsFilename = labelsFile?.name,
                name = name,
                version = "",
                type = "custom",
                speciesCount = labelsCount,
                fileSizeMB = sizeMB
            )
        }
    }

    private fun countCsvLines(file: File): Int? {
        return try {
            val lines = file.readLines()
            if (lines.size > 1) lines.size - 1 else null
        } catch (_: Exception) {
            null
        }
    }
}
