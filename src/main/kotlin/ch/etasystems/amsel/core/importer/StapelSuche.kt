package ch.etasystems.amsel.core.importer

import java.io.File
import java.util.zip.ZipFile

/** Was der Stapel in einem Ordner gefunden hat. */
enum class StapelArt { PIROL_SESSION, SITTA_AUFNAHME, AUFNAHME }

/**
 * Ein Arbeitsschritt des Stapels.
 * @param sittaTabellen bei Sitta: Raven-Tabellen von Sitta im selben Ordner (Ortung, BirdNET)
 */
data class StapelEintrag(val pfad: File, val art: StapelArt, val sittaTabellen: List<File> = emptyList())

/**
 * Sucht in einem Ordner (auf Wunsch mit Unterordnern), was der Stapel verarbeiten kann:
 * PIROL-Sessions (Ordner mit `session.json` oder Session-ZIP), Sitta-Aufnahmen
 * (`<JJJJMMTT>T<hhmmss>Z-<Geraet>.wav`) und uebrige Aufnahmen.
 *
 * In einen Session-Ordner steigt die Suche nicht ab (Segmente und Memos gehoeren zur Session).
 * Ein ZIP, das schon daneben entpackt ist, zaehlt nicht doppelt.
 */
object StapelSuche {

    private val SITTA_NAME = Regex("""^\d{8}T\d{6}Z-.+\.wav$""", RegexOption.IGNORE_CASE)

    fun istSittaAufnahme(datei: File): Boolean = SITTA_NAME.matches(datei.name)

    private fun istPirolZip(datei: File): Boolean = datei.extension.equals("zip", ignoreCase = true) && try {
        ZipFile(datei).use { it.getEntry("session.json") != null }
    } catch (_: Exception) { false }

    /** Sitta-Tabelle: Raven-Tabelle mit `Begin File` und `File Offset (s)` (siehe RavenSelectionImporter). */
    private fun istSittaTabelle(datei: File): Boolean {
        if (!datei.isFile || !datei.name.endsWith(".txt", ignoreCase = true)) return false
        val kopf = try { datei.bufferedReader().use { it.readLine() }.orEmpty() } catch (_: Exception) { return false }
        val spalten = kopf.split('\t').map { it.trim() }
        return "Begin File" in spalten && "File Offset (s)" in spalten
    }

    fun suche(wurzel: File, unterordner: Boolean): List<StapelEintrag> {
        val ergebnis = ArrayList<StapelEintrag>()
        fun ordner(o: File) {
            if (File(o, "session.json").isFile) {
                ergebnis += StapelEintrag(o, StapelArt.PIROL_SESSION)
                return
            }
            val inhalt = o.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
            val sittaTabellen by lazy { inhalt.filter { istSittaTabelle(it) } }
            for (f in inhalt.filter { it.isFile }) {
                when {
                    f.extension.lowercase() in AUDIO_ENDUNGEN ->
                        ergebnis += if (istSittaAufnahme(f)) StapelEintrag(f, StapelArt.SITTA_AUFNAHME, sittaTabellen)
                        else StapelEintrag(f, StapelArt.AUFNAHME)
                    istPirolZip(f) && !File(File(o, f.nameWithoutExtension), "session.json").isFile ->
                        ergebnis += StapelEintrag(f, StapelArt.PIROL_SESSION)
                }
            }
            if (unterordner) inhalt.filter { it.isDirectory }.forEach { ordner(it) }
        }
        if (wurzel.isDirectory) ordner(wurzel)
        return ergebnis
    }
}
