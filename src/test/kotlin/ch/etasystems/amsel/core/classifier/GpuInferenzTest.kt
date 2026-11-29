package ch.etasystems.amsel.core.classifier

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Suche der CUDA- und cuDNN-Bibliotheken, mit leeren Platzhalter-Dateien. */
class GpuInferenzTest {

    private fun File.datei(pfad: String): File = File(this, pfad).apply { parentFile.mkdirs(); writeText("") }

    @Test
    fun `cuDNN fuer CUDA 13 vor CUDA 12, sonst nichts`() {
        val w = Files.createTempDirectory("amsel-cudnn").toFile().apply { deleteOnExit() }
        assertNull(GpuInferenz.cudnnOrdner(w))
        w.datei("v9.28/bin/12.9/x64/cudnn64_9.dll")
        w.datei("v9.28/bin/13.1/x64/cudnn64_9.dll")
        assertEquals(File(w, "v9.28/bin/13.1/x64").path, GpuInferenz.cudnnOrdner(w)?.path)
    }

    @Test
    fun `Reihenfolge der Ordner und nur passende Bibliotheken`() {
        val w = Files.createTempDirectory("amsel-gpu").toFile().apply { deleteOnExit() }
        val eigener = File(w, "eigen").apply { datei("cudnn64_9.dll"); datei("cudnn_ops64_9.dll"); datei("anderes.dll") }
        val cuda = File(w, "cuda").apply { datei("bin/cudart64_13.dll"); datei("bin/cublas64_13.dll"); datei("bin/nppc64_13.dll"); datei("bin/cudnn64_9.dll") }

        val ordner = GpuInferenz.suchOrdner(eigener.path, cuda.path, cudnnWurzel = null)
        assertEquals(listOf(eigener.path, File(cuda, "bin").path), ordner.map { it.path })

        val namen = GpuInferenz.bibliotheken(ordner).map { it.parentFile.name + "/" + it.name }
        // cudnn64_9 nur einmal, aus dem eigenen Ordner; nppc und anderes nicht
        assertEquals(listOf("eigen/cudnn64_9.dll", "eigen/cudnn_ops64_9.dll", "bin/cublas64_13.dll", "bin/cudart64_13.dll"), namen)
    }
}
