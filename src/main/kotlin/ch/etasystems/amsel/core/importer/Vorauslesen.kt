package ch.etasystems.amsel.core.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/**
 * Stapel: liest die Dateien des naechsten Eintrags im Hintergrund einmal ganz von der Platte,
 * waehrend der aktuelle gescannt wird. Danach liegen sie im Datei-Cache des Systems, und der
 * Import liest sie aus dem Speicher statt von der (USB-)Festplatte.
 *
 * Gemessen (2026-11-29, Sitta-Chunk 989 MB, 4 Kanaele 24 Bit, USB-HDD 135 MB/s): Import von der
 * Platte 10.6 s, aus dem Cache 3.5 s. Die Bytes werden nicht ausgewertet, das Format ist egal.
 * Reicht der Speicher nicht, verdraengt das System die Daten wieder: dann ist nichts gewonnen, aber
 * auch nichts falsch.
 */
object Vorauslesen {

    private const val BLOCK = 8 shl 20  // 8 MB je read(); gemessen: Blockgroesse ohne Einfluss

    /** Dateien eines Eintrags: die Aufnahme bzw. alles im Session-Ordner, dazu die Sitta-Tabellen. */
    fun dateien(eintrag: StapelEintrag): List<File> = buildList {
        val p = eintrag.pfad
        if (p.isDirectory) addAll(p.walkTopDown().filter { it.isFile }.sortedBy { it.path.lowercase() })
        else if (p.isFile) add(p)
        addAll(eintrag.sittaTabellen.filter { it.isFile })
    }

    /**
     * Liest [dateien] ganz und verwirft die Bytes. Abbruch des Jobs wirkt zwischen zwei Bloecken.
     * Lesefehler werden ignoriert (der Import meldet sie spaeter selbst).
     * @return gelesene Bytes
     */
    suspend fun lese(dateien: List<File>): Long = withContext(Dispatchers.IO) {
        val puffer = ByteArray(BLOCK)
        var summe = 0L
        for (f in dateien) {
            try {
                FileInputStream(f).use { ein ->
                    while (true) {
                        ensureActive()
                        val n = ein.read(puffer)
                        if (n <= 0) break
                        summe += n
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Datei fehlt oder ist gesperrt: nicht vorauslesen
            }
        }
        summe
    }
}
