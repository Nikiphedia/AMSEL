package ch.etasystems.amsel.core.classifier

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.OrtCUDAProviderOptions
import org.slf4j.LoggerFactory
import java.io.File

/** Wunsch fuer die Inferenz, aus den Einstellungen. */
data class InferenzWunsch(val gpu: Boolean, val bibliothekOrdner: String = "")

/**
 * GPU-Inferenz ueber den CUDA-Provider von ONNX Runtime (nur NVIDIA).
 *
 * Gemessen (2026-11-29, RTX 5060 Ti, BirdNET V3): die DFT im Modell hat keinen CUDA-Kern und laeuft
 * weiter auf der CPU, das Netz auf der GPU. Mit vielen parallelen run() etwa 4.5x schneller als CPU.
 *
 * Der CUDA-Provider laedt cuDNN und CUDA per Name (`cudnn64_9.dll`, `cublas64_13.dll`, ...). Liegen
 * sie nicht im PATH, laedt [vorladen] sie vorab mit vollem Pfad: Windows findet bereits geladene
 * DLLs per Name, auch fuer die Unterbibliotheken von cuDNN.
 */
object GpuInferenz {

    private val logger = LoggerFactory.getLogger(GpuInferenz::class.java)

    /** Was die letzte Session tatsaechlich nutzt, fuer Anzeige und Log. */
    @Volatile
    var zustand: String = "CPU"
        private set

    internal fun setzeZustand(text: String) { zustand = text }

    /** Namensanfaenge der Bibliotheken, die der CUDA-Provider braucht (cuDNN braucht nvrtc fuer Laufzeit-Kerne). */
    private val PRAEFIXE = listOf("cudart", "cublas", "cufft", "curand", "nvrtc", "nvjitlink", "cudnn")

    private val geladen = HashSet<String>()

    /**
     * Ordner, in denen gesucht wird: eigener Ordner (auch bin und bin/x64), dann die cuDNN-Installation
     * von NVIDIA (neueste Version, so bleibt ein NVIDIA-Update ohne neue Einstellung wirksam), dann CUDA_PATH.
     */
    internal fun suchOrdner(eigener: String, cudaPfad: String?, cudnnWurzel: File? = standardCudnnWurzel()): List<File> = buildList {
        if (eigener.isNotBlank()) {
            add(File(eigener)); add(File(eigener, "bin")); add(File(eigener, "bin/x64"))
        }
        if (cudnnWurzel != null) cudnnOrdner(cudnnWurzel)?.let { add(it) }
        // CUDA_PATH fehlt in Prozessen, die vor der CUDA-Installation gestartet wurden: dann Standardordner
        val cuda = cudaPfad?.takeIf { it.isNotBlank() } ?: standardCudaOrdner()?.path
        if (cuda != null) {
            add(File(cuda, "bin")); add(File(cuda, "bin/x64"))
        }
    }.filter { it.isDirectory }.distinctBy { it.absolutePath.lowercase() }

    /** Neueste CUDA-13-Installation unter `Program Files\NVIDIA GPU Computing Toolkit\CUDA`. */
    private fun standardCudaOrdner(): File? =
        System.getenv("ProgramFiles")?.let { File(it, "NVIDIA GPU Computing Toolkit/CUDA") }
            ?.listFiles { f -> f.isDirectory && f.name.startsWith("v13") }
            ?.maxByOrNull { it.name.removePrefix("v").split('.').map { t -> t.toIntOrNull() ?: 0 }.let { (it.getOrElse(0) { 0 } * 1000) + it.getOrElse(1) { 0 } } }

    private fun standardCudnnWurzel(): File? =
        System.getenv("ProgramFiles")?.let { File(it, "NVIDIA/CUDNN") }?.takeIf { it.isDirectory }

    /**
     * Ordner mit `cudnn64_9.dll` unter [wurzel] (Installer von NVIDIA, z.B. `v9.x\bin\13.x\x64`).
     * Mehrere: der Pfad fuer CUDA 13 vor anderen, dann die neueste Datei.
     */
    internal fun cudnnOrdner(wurzel: File): File? =
        wurzel.walkTopDown().maxDepth(5)
            .filter { it.isFile && it.name.equals("cudnn64_9.dll", ignoreCase = true) }
            .map { it.parentFile }
            .sortedWith(compareByDescending<File> { Regex("""[\\/]13(\.\d+)?[\\/]""").containsMatchIn(it.path) }
                .thenByDescending { File(it, "cudnn64_9.dll").lastModified() })
            .firstOrNull()

    /** Bibliotheksdateien in [ordner], die zum CUDA-Provider gehoeren. */
    internal fun bibliotheken(ordner: List<File>): List<File> = ordner.flatMap { o ->
        o.listFiles().orEmpty().filter { f ->
            val n = f.name.lowercase()
            f.isFile && n.endsWith(".dll") && PRAEFIXE.any { n.startsWith(it) }
        }.sortedBy { it.name.lowercase() }
    }.distinctBy { it.name.lowercase() }  // gleicher Name zweimal: der erste Ordner gewinnt

    /**
     * Laedt die Bibliotheken vorab. Die Reihenfolge ist unbekannt (Abhaengigkeiten untereinander),
     * darum wird wiederholt, bis keine weitere mehr dazukommt.
     * @return Namen, die sich nicht laden liessen
     */
    @Synchronized
    private fun vorladen(dateien: List<File>): List<String> {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return emptyList()
        var offen = dateien.filter { it.name.lowercase() !in geladen }
        while (offen.isNotEmpty()) {
            val fehlgeschlagen = offen.filter { f ->
                try {
                    System.load(f.absolutePath); geladen += f.name.lowercase(); false
                } catch (_: Throwable) { true }
            }
            if (fehlgeschlagen.size == offen.size) return fehlgeschlagen.map { it.name }
            offen = fehlgeschlagen
        }
        return emptyList()
    }

    /**
     * Ergebnis von [cudaAnmelden].
     * @param grund null wenn CUDA angemeldet ist, sonst warum nicht (dann rechnet die Session auf der CPU)
     * @param optionen nach dem Anlegen der Session schliessen
     */
    class Anmeldung(val grund: String?, private val optionen: AutoCloseable?) : AutoCloseable {
        override fun close() { try { optionen?.close() } catch (_: Exception) { } }
    }

    /** Meldet CUDA in [opts] an. */
    fun cudaAnmelden(opts: OrtSession.SessionOptions, wunsch: InferenzWunsch): Anmeldung {
        if (OrtProvider.CUDA !in OrtEnvironment.getAvailableProviders()) {
            return Anmeldung("Dieser Build enthaelt kein GPU-Paket von ONNX Runtime", null)
        }
        val dateien = bibliotheken(suchOrdner(wunsch.bibliothekOrdner, System.getenv("CUDA_PATH")))
        if (dateien.none { it.name.lowercase().startsWith("cudnn64_") } && wunsch.bibliothekOrdner.isNotBlank()) {
            logger.warn("Kein cudnn64_*.dll in {} gefunden", wunsch.bibliothekOrdner)
        }
        val nichtGeladen = vorladen(dateien)
        if (nichtGeladen.isNotEmpty()) logger.warn("GPU-Bibliotheken nicht geladen: {}", nichtGeladen)
        var cuda: OrtCUDAProviderOptions? = null
        return try {
            cuda = OrtCUDAProviderOptions(0)
            // TF32 aus: sonst weichen die Konfidenzen spuerbar von der CPU ab (gemessen bis 0.013)
            cuda.add("use_tf32", "0")
            opts.addCUDA(cuda)
            Anmeldung(null, cuda)
        } catch (e: Exception) {
            cuda?.close()
            Anmeldung("CUDA laesst sich nicht anmelden: ${e.message}", null)
        }
    }
}
