package ch.etasystems.amsel.core.importer

import java.io.File
import java.util.Locale

/**
 * Viele oder lange Aufnahmen auf einmal ins Hauptfenster laden ist ein Bedienfehler, der wie ein
 * Absturz aussieht: alle Aufnahmen bleiben geladen, Scan und Bearbeitung werden zaeh. Dafuer ist
 * die Stapelverarbeitung da (jede Aufnahme einzeln laden, scannen, Projekt daneben speichern).
 * Hier wird entschieden, wann AMSEL den Stapel vorschlaegt.
 */
object StapelVorschlag {

    /** Ab so vielen Aufnahmen auf einmal wird der Stapel vorgeschlagen. */
    const val AB_DATEIEN = 6

    /** Ab dieser Gesamtdauer (Stunden) wird der Stapel vorgeschlagen, auch bei wenigen Dateien. */
    const val AB_STUNDEN = 3.0

    /**
     * @param dateien Anzahl Aufnahmen
     * @param stunden Gesamtdauer der Aufnahmen, deren Dauer sich aus dem Kopf lesen liess; null = keine
     * @param ordner gemeinsamer Ordner der Aufnahmen (Startpunkt fuer den Stapel), null = verschiedene Laufwerke
     */
    data class Befund(val dateien: Int, val stunden: Double?, val ordner: File?, val auswahl: List<File>)

    /**
     * Befund, wenn der Stapel vorgeschlagen werden soll; sonst null.
     * @param dauerSek Dauer einer Aufnahme aus dem Dateikopf, null = unbekannt (dann zaehlt nur die Anzahl)
     */
    fun pruefe(aufnahmen: List<File>, dauerSek: (File) -> Double? = ::kopfDauerSek): Befund? {
        if (aufnahmen.size < 2) return null
        val dauern = aufnahmen.mapNotNull { dauerSek(it) }
        val stunden = if (dauern.isEmpty()) null else dauern.sum() / 3600.0
        val viele = aufnahmen.size >= AB_DATEIEN
        val lang = stunden != null && stunden >= AB_STUNDEN
        if (!viele && !lang) return null
        return Befund(aufnahmen.size, stunden, gemeinsamerOrdner(aufnahmen), aufnahmen)
    }

    /** Tiefster Ordner, unter dem alle [dateien] liegen; null bei verschiedenen Laufwerken. */
    internal fun gemeinsamerOrdner(dateien: List<File>): File? {
        var ordner: File? = dateien.firstOrNull()?.absoluteFile?.parentFile ?: return null
        for (d in dateien) {
            val pfad = d.absoluteFile.path
            while (ordner != null && !pfad.startsWith(ordner.path.trimEnd(File.separatorChar) + File.separator, ignoreCase = true)) ordner = ordner.parentFile
        }
        return ordner
    }

    /**
     * Aufnahmen, die ein Import-Plan laden wuerde. Ein Projekt zaehlt nicht (das oeffnet der Nutzer
     * bewusst), ein ZIP auch nicht (seine Aufnahmen gibt es erst nach dem Entpacken).
     */
    fun aufnahmenIn(plan: ImportPlan): List<File> =
        if (plan.schritte.any { it is ImportSchritt.ProjektOeffnen || it is ImportSchritt.Entpacken }) emptyList()
        else plan.schritte.filterIsInstance<ImportSchritt.AudioLaden>().map { it.datei }

    /** Ordner, in dem der Stapel eine Aufnahme sucht; bei PIROL ist das der Session-Ordner (Segmente liegen neben session.json). */
    internal fun stapelOrt(datei: File): File = datei.absoluteFile.parentFile ?: datei.absoluteFile

    /**
     * Stapel-Eintraege fuer genau diese Aufnahmen: je Ordner ohne Unterordner gesucht (nie ein ganzes
     * Laufwerk), dann auf die Auswahl beschraenkt. Eine PIROL-Session ist ein Eintrag (ihr Ordner),
     * wenn eine ihrer Aufnahmen gewaehlt ist. Ordner auf verschiedenen Laufwerken sind kein Problem.
     */
    fun eintraegeFuer(dateien: List<File>): List<StapelEintrag> {
        val gewaehlt = dateien.map { it.absoluteFile }.toSet()
        val ordner = gewaehlt.map { stapelOrt(it) }.distinct()
        return ordner.flatMap { StapelSuche.suche(it, unterordner = false) }
            .filter { e ->
                val pfad = e.pfad.absoluteFile
                pfad in gewaehlt || (e.art == StapelArt.PIROL_SESSION && pfad.isDirectory && gewaehlt.any { it.parentFile == pfad })
            }
            .distinctBy { it.pfad.absoluteFile }
    }

    /** Dauer aus dem Dateikopf (WAV und andere, die Java ohne Dekodieren kennt), sonst null. */
    fun kopfDauerSek(datei: File): Double? = try {
        val format = javax.sound.sampled.AudioSystem.getAudioFileFormat(datei)
        val frames = format.frameLength
        val rate = format.format.frameRate
        if (frames > 0 && rate > 0f) frames / rate.toDouble() else null
    } catch (_: Exception) { null }

    /** "14 Aufnahmen, zusammen etwa 50 h" */
    fun umfang(b: Befund): String {
        val dauer = b.stunden?.let { h ->
            if (h >= 1.0) String.format(Locale.US, ", zusammen etwa %.0f h", h)
            else String.format(Locale.US, ", zusammen etwa %.0f min", h * 60)
        }.orEmpty()
        return "${b.dateien} Aufnahmen$dauer"
    }
}
