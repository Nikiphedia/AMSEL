package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.data.AudioReference
import ch.etasystems.amsel.data.ProjectStore
import ch.etasystems.amsel.data.RecordingMetadata
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Aufnahme-Metadaten (Datum, Zeit, Position) der geladenen Dateien.
 *
 * Steht eine Datei in der Projektdatei, wird jede Aenderung dort als ein Schritt geschrieben
 * (Lesen-Aendern-Schreiben unter der Sperre von [ProjectStore], kein Autosave dazwischen).
 * Sonst (kurze Datei ohne Projekt, Datei im Projekt noch nicht eingetragen, Projektdatei noch
 * nicht auf der Platte) bleibt die Aenderung hier, bis das Projekt gespeichert wird.
 */
class AufnahmeMetaSpeicher {

    private val logger = LoggerFactory.getLogger(AufnahmeMetaSpeicher::class.java)

    private val ausstehend = ConcurrentHashMap<String, RecordingMetadata>()

    /** Noch nicht gespeicherte Metadaten der Datei, sonst null. */
    fun ausstehend(id: String): RecordingMetadata? = ausstehend[id]

    /** Alles vergessen (Datei/Projekt geschlossen). */
    fun leeren() = ausstehend.clear()

    /**
     * Aendert die Metadaten der genannten Dateien.
     * @param projektDatei offene Projektdatei oder null
     * @param aenderungen je Datei-ID: bisherige Metadaten (oder null) -> neue
     */
    fun aendere(projektDatei: File?, aenderungen: Map<String, (RecordingMetadata?) -> RecordingMetadata>) {
        if (aenderungen.isEmpty()) return
        val pf = projektDatei?.takeIf { it.isFile }
        val inDatei = mutableSetOf<String>()
        if (pf != null) {
            try {
                synchronized(ProjectStore) {
                    val project = ProjectStore.load(pf)
                    val updatedFiles = project.audioFiles.map { ref ->
                        val aenderung = aenderungen[ref.id] ?: return@map ref
                        inDatei += ref.id
                        // Eine noch nicht gespeicherte Aenderung ist neuer als die Datei
                        ref.copy(recordingMeta = aenderung(ausstehend[ref.id] ?: ref.recordingMeta))
                    }
                    ProjectStore.save(project.copy(audioFiles = updatedFiles), pf)
                    inDatei.forEach { ausstehend.remove(it) }
                }
            } catch (e: Exception) {
                logger.error("Aufnahme-Metadaten speichern fehlgeschlagen: ${e.message}")
                inDatei.clear()
            }
        }
        for ((id, aenderung) in aenderungen) {
            if (id !in inDatei) ausstehend[id] = aenderung(ausstehend[id])
        }
    }

    /**
     * Nach dem Schreiben der Projektdatei: was mit diesen Werten gespeichert wurde, ist nicht mehr
     * ausstehend. Ein inzwischen neuerer Wert bleibt (Vergleich mit dem geschriebenen).
     */
    fun gespeichert(refs: List<AudioReference>) {
        for (ref in refs) ref.recordingMeta?.let { ausstehend.remove(ref.id, it) }
    }

    /**
     * Referenzen aus der Projektdatei mit den ausstehenden Metadaten ueberlagert. Dateien, die noch
     * nicht in der Projektdatei stehen, legt [neueReferenz] an (null: auslassen).
     */
    fun ueberlagere(
        ausDatei: Map<String, AudioReference>,
        neueReferenz: (String) -> AudioReference?
    ): Map<String, AudioReference> {
        val zusatz = ausstehend.mapNotNull { (id, meta) ->
            (ausDatei[id] ?: neueReferenz(id))?.let { id to it.copy(recordingMeta = meta) }
        }
        return ausDatei + zusatz
    }

    companion object {
        /**
         * Metadaten aus einer Raven-/PIROL-Tabelle uebernehmen: die Position aus der Tabelle ersetzt
         * die vorhandene, Datum und Uhrzeit nur, wo noch nichts eingetragen ist (Handeingabe bleibt).
         */
        fun ausTabelle(alt: RecordingMetadata?, neu: RecordingMetadata): RecordingMetadata {
            val existing = alt ?: RecordingMetadata()
            val hatGps = neu.latitude != 0.0 && neu.longitude != 0.0
            return existing.copy(
                date = existing.date.ifEmpty { neu.date },
                time = existing.time.ifEmpty { neu.time },
                isPirolFile = existing.isPirolFile || neu.isPirolFile,
                latitude = if (hatGps) neu.latitude else existing.latitude,
                longitude = if (hatGps) neu.longitude else existing.longitude,
                altitude = if (hatGps) neu.altitude else existing.altitude
            )
        }

        /** Nur die Position aus [neu] (GPX); Datum und Uhrzeit bleiben, wie sie inzwischen sind. */
        fun nurPosition(alt: RecordingMetadata?, neu: RecordingMetadata): RecordingMetadata =
            (alt ?: neu).copy(latitude = neu.latitude, longitude = neu.longitude, altitude = neu.altitude)
    }
}
