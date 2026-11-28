package ch.etasystems.amsel.core.importer

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** Entpackt ein ZIP-Archiv in einen Ordner. */
object ZipEntpacker {

    /**
     * Entpackt alle Dateien von [zip] nach [ziel] (wird angelegt). Vorhandene Dateien gleichen
     * Namens werden nicht ueberschrieben. Eintraege, die aus [ziel] herausfuehren wuerden
     * ("../"), brechen das Entpacken ab.
     *
     * @return Anzahl geschriebener Dateien
     */
    fun entpacke(zip: File, ziel: File): Int {
        val wurzel = ziel.canonicalFile
        if (!wurzel.isDirectory && !wurzel.mkdirs()) throw IOException("Ordner nicht anlegbar: ${wurzel.path}")
        var geschrieben = 0
        ZipFile(zip).use { z ->
            for (eintrag in z.entries()) {
                val datei = File(wurzel, eintrag.name).canonicalFile
                if (!datei.path.startsWith(wurzel.path + File.separator)) {
                    throw IOException("Archiv-Eintrag ausserhalb des Zielordners: ${eintrag.name}")
                }
                if (eintrag.isDirectory) {
                    datei.mkdirs()
                    continue
                }
                if (datei.exists()) continue
                datei.parentFile.mkdirs()
                z.getInputStream(eintrag).use { ein -> datei.outputStream().use { aus -> ein.copyTo(aus) } }
                geschrieben++
            }
        }
        return geschrieben
    }
}
