package ch.etasystems.amsel.core.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.ZipFile

/** Ein einzelner Arbeitsschritt eines Imports; die Oberflaeche fuehrt die Schritte der Reihe nach aus. */
sealed interface ImportSchritt {
    val datei: File

    /** AMSEL-Projekt oeffnen (laedt dessen Audiodateien und Annotationen). */
    data class ProjektOeffnen(override val datei: File) : ImportSchritt
    /** Audiodatei laden. */
    data class AudioLaden(override val datei: File) : ImportSchritt
    /** Sonogramm-Bild laden (ohne Audio). */
    data class BildLaden(override val datei: File) : ImportSchritt
    /** Raven Selection Table als Annotationen einlesen (auch Sitta und PIROL). */
    data class RavenTabelle(override val datei: File) : ImportSchritt
    /** GPX-Tracklog den geladenen Aufnahmen zuordnen. */
    data class GpxTrack(override val datei: File) : ImportSchritt
    /** ZIP-Archiv nach [ziel] entpacken; die folgenden Schritte lesen von dort. */
    data class Entpacken(override val datei: File, val ziel: File) : ImportSchritt
}

/**
 * Was ein Import tun wird: von welchem Modul erkannt, in Worten, und als Schritte.
 * [hinweise] nennt, was nicht uebernommen wird oder was der Nutzer wissen muss.
 */
data class ImportPlan(
    val modul: String,
    val beschreibung: String,
    val schritte: List<ImportSchritt>,
    val hinweise: List<String> = emptyList(),
    /**
     * Tabellen, zwischen denen der Nutzer waehlen kann (PIROL: Original und Rescan-Varianten),
     * die vorgeschlagene zuerst; sie steht in [schritte]. Leer oder eine = nichts zu waehlen.
     */
    val varianten: List<TabellenVariante> = emptyList()
) {
    /** Derselbe Plan mit [variante] statt der vorgeschlagenen Tabelle. */
    fun mitTabelle(variante: TabellenVariante): ImportPlan {
        val vorgeschlagen = varianten.firstOrNull()?.tabelle ?: return this
        if (variante.tabelle == vorgeschlagen) return this
        return copy(
            beschreibung = beschreibung + ", Tabelle: ${variante.titel}",
            schritte = schritte.map { s ->
                if (s is ImportSchritt.RavenTabelle && s.datei == vorgeschlagen) ImportSchritt.RavenTabelle(variante.tabelle) else s
            }
        )
    }
}

/**
 * Ein Import-Modul erkennt eine Quelle (Datei oder Ordner) und sagt, wie sie zu laden ist.
 * Ein neues Format (weiteres Geraet, weitere App) ist ein neues Modul in [ImportRegister.module];
 * an der Oberflaeche und am ViewModel aendert sich dafuer nichts.
 */
interface ImportModul {
    /** Name fuer die Oberflaeche, z.B. "PIROL-Session". */
    val name: String
    /** Was das Modul annimmt, in einem Satz. */
    val nimmtAn: String
    /** Plan fuer [pfad], oder null wenn das Modul nicht zustaendig ist. Liest hoechstens Kopfdaten. */
    fun plane(pfad: File): ImportPlan?
}

internal val AUDIO_ENDUNGEN = setOf("wav", "mp3", "flac", "ogg", "m4a", "aac")
private val BILD_ENDUNGEN = setOf("png", "jpg", "jpeg")

private fun File.endung(): String = extension.lowercase()

/** Audiodateien eines Ordners (ohne Unterordner), nach Name sortiert. */
private fun audioDateienIn(ordner: File): List<File> =
    ordner.listFiles { f -> f.isFile && f.endung() in AUDIO_ENDUNGEN }?.sortedBy { it.name.lowercase() }.orEmpty()

/** true, wenn die erste Zeile die Pflichtspalten einer Raven Selection Table nennt. */
internal fun istRavenTabelle(datei: File): Boolean = try {
    val kopf = datei.bufferedReader(Charsets.UTF_8).use { it.readLine() }.orEmpty().split('\t')
    "Begin Time (s)" in kopf && "End Time (s)" in kopf
} catch (_: Exception) { false }

/** AMSEL-Projektdatei (*.amsel.json). */
object AmselProjektModul : ImportModul {
    override val name = "AMSEL-Projekt"
    override val nimmtAn = "Projektdatei *.amsel.json"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isFile || !pfad.name.lowercase().endsWith(".amsel.json")) return null
        return ImportPlan(name, "Projekt ${pfad.name} oeffnen", listOf(ImportSchritt.ProjektOeffnen(pfad)))
    }
}

/**
 * Session der Android-App PIROL: Ordner mit `session.json` (oder diese Datei selbst), oder das
 * Session-ZIP. Geladen werden alle Aufnahme-Segmente und die Raven-Tabelle der Session; dort
 * sind Verifikation, Korrektur und Position bereits angewandt.
 */
object PirolSessionModul : ImportModul {
    override val name = "PIROL-Session"
    override val nimmtAn = "Session-Ordner mit session.json, oder Session-ZIP"

    private const val SESSION = "session.json"
    private const val TABELLE = "recording.selections.txt"
    private const val TRACK = "track.gpx"
    private const val MEMOS = "memos.jsonl"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override fun plane(pfad: File): ImportPlan? = when {
        pfad.isDirectory && File(pfad, SESSION).isFile -> planeOrdner(
            pfad, File(pfad, SESSION).readText(), pfad.list()?.toList().orEmpty(), emptyList()
        ) { name -> File(pfad, name).takeIf { it.isFile }?.readText(Charsets.UTF_8) }
        pfad.isFile && pfad.name == SESSION -> plane(pfad.absoluteFile.parentFile)
        pfad.isFile && pfad.endung() == "zip" -> planeZip(pfad)
        else -> null
    }

    private fun planeZip(zip: File): ImportPlan? {
        // Gelesen werden nur session.json, memos.jsonl und die Beschreibungen der Rescan-Varianten
        val (namen, texte) = try {
            ZipFile(zip).use { z ->
                if (z.getEntry(SESSION) == null) return null
                val alle = z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
                val lesen = alle.filter { it == SESSION || it == MEMOS || (it.startsWith("rescan-") && it.endsWith(".json")) }
                alle to lesen.associateWith { name ->
                    z.getInputStream(z.getEntry(name)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
            }
        } catch (_: Exception) { return null }
        val sessionText = texte[SESSION] ?: return null
        // Entpackt wird neben das Archiv, in einen Ordner mit dessen Namen
        val ziel = File(zip.absoluteFile.parentFile, zip.nameWithoutExtension)
        val schonDa = File(ziel, SESSION).isFile
        // Schon entpackt: was im Ordner liegt, gilt (er kann seither Dateien dazubekommen oder verloren haben)
        if (schonDa) {
            val plan = plane(ziel) ?: return null
            return plan.copy(hinweise = listOf("Schon entpackt in ${ziel.path}: dieser Ordner wird verwendet") + plan.hinweise)
        }
        val vorab = listOf(ImportSchritt.Entpacken(zip, ziel))
        // Dateien direkt im Archiv; der Unterordner memos/ zaehlt als Eintrag "memos"
        val oben = namen.filter { '/' !in it && '\\' !in it } +
            listOfNotNull("memos".takeIf { namen.any { n -> n.startsWith("memos/") } })
        val plan = planeOrdner(ziel, sessionText, oben, vorab) { name -> texte[name] } ?: return null
        return plan.copy(hinweise = listOf("Wird entpackt nach ${ziel.path}") + plan.hinweise)
    }

    /**
     * [dateien]: Namen der Dateien direkt im Session-Ordner (beim ZIP: im Archiv).
     * [lies]: Text einer kleinen Datei der Session (rescan-<id>.json, memos.jsonl), null = fehlt.
     */
    private fun planeOrdner(
        ordner: File, sessionText: String, dateien: List<String>, vorab: List<ImportSchritt>,
        lies: (String) -> String?
    ): ImportPlan? {
        val segmente = segmentNamen(sessionText, dateien)
        if (segmente.isEmpty()) return null
        val vorhanden = dateien.toSet()
        val fehlend = segmente.filter { it !in vorhanden }
        val hinweise = ArrayList<String>()
        if (fehlend.isNotEmpty()) hinweise += "Segment fehlt: ${fehlend.joinToString(", ")}"
        val schritte = ArrayList<ImportSchritt>(vorab)
        segmente.filter { it in vorhanden }.forEach { schritte += ImportSchritt.AudioLaden(File(ordner, it)) }
        // Original und Rescan-Varianten: vorgeschlagen ist das Original (vom Nutzer verifiziert). Fehlt es,
        // die juengste fertige Variante (sonst die juengste ueberhaupt)
        val varianten = PirolRescan.varianten(ordner, dateien, lies)
        val vorschlag = varianten.firstOrNull { it.id == null } ?: varianten.firstOrNull { !it.abgebrochen } ?: varianten.firstOrNull()
        val angeboten = if (vorschlag != null) listOf(vorschlag) + (varianten - vorschlag) else emptyList()
        if (vorschlag != null) schritte += ImportSchritt.RavenTabelle(vorschlag.tabelle)
        else hinweise += "Keine Tabelle $TABELLE: es kommen nur die Aufnahmen"
        if (vorschlag != null && vorschlag.id != null) hinweise += "Keine Tabelle $TABELLE: vorgeschlagen ist ${vorschlag.titel}"
        // Track nach der Tabelle: er braucht Datum und Startzeit der Aufnahmen, die die Tabelle setzt
        if (TRACK in vorhanden) {
            schritte += ImportSchritt.GpxTrack(File(ordner, TRACK))
            hinweise += "Position der Aufnahmen aus $TRACK (Trackpunkt zur Startzeit)"
        }
        val anzahlVarianten = varianten.count { it.id != null }
        if (anzahlVarianten > 0 && vorschlag?.id == null) hinweise += "$anzahlVarianten Rescan-Variante(n) vorhanden: vorgeschlagen ist das Original"
        if ("memos" in vorhanden) hinweise += "Sprach-Memos: abspielen ueber den Knopf Memo in der Annotationsliste"
        // Session-Memos ohne Lage auf der Aufnahme (keine Aufnahme lief) schreibt PIROL nicht in die Tabelle
        val ohneZeit = memosOhneZeit(lies(MEMOS))
        if (ohneZeit > 0) hinweise += "$ohneZeit Session-Memo(s) ohne Zeitbezug: nicht in der Tabelle, die Dateien liegen im Ordner memos"
        if ("detections.jsonl" in vorhanden) hinweise += "Weitere Kandidaten und GPS-Genauigkeit aus detections.jsonl"
        val anzahl = segmente.count { it in vorhanden }
        return ImportPlan(
            name,
            "PIROL-Session ${ordner.name}: $anzahl Aufnahme-Segment(e)" + if (TABELLE in vorhanden) ", Erkennungen mit Verifikation" else "",
            schritte, hinweise,
            varianten = angeboten
        )
    }

    /** Eintraege in `memos.jsonl` ohne `startSec` (Memo ohne laufende Aufnahme); ohne Datei 0. */
    internal fun memosOhneZeit(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        return text.lineSequence().filter { it.isNotBlank() }.count { zeile ->
            try {
                val o = json.parseToJsonElement(zeile).jsonObject
                o["file"] != null && (o["startSec"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() == null
            } catch (_: Exception) { false }
        }
    }

    /** Segmente in Aufnahmereihenfolge: aus `recordingSegments`, sonst `recording*.wav` nach Name. */
    internal fun segmentNamen(sessionText: String, dateien: List<String>): List<String> {
        val ausSession = try {
            json.parseToJsonElement(sessionText).jsonObject["recordingSegments"]?.jsonArray
                ?.mapNotNull { it.jsonObject["fileName"]?.jsonPrimitive?.content }.orEmpty()
        } catch (_: Exception) { emptyList() }
        if (ausSession.isNotEmpty()) return ausSession
        // Ohne Angabe (Session mit einem Segment): recording.wav, recording-002.wav, ...
        return dateien.filter { it.startsWith("recording") && it.substringAfterLast('.').lowercase() in AUDIO_ENDUNGEN }
            .sortedBy { it.lowercase().replace("recording.", "recording-000.") }
    }
}

/** Raven Selection Table (auch aus Sitta, PIROL oder AMSEL): Annotationen zu den geladenen Aufnahmen. */
object RavenTabellenModul : ImportModul {
    override val name = "Raven-Tabelle"
    override val nimmtAn = "Raven Selection Table *.txt (auch Sitta, PIROL)"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isFile || pfad.endung() !in setOf("txt", "tsv") || !istRavenTabelle(pfad)) return null
        return ImportPlan(
            name, "Annotationen aus ${pfad.name} einlesen", listOf(ImportSchritt.RavenTabelle(pfad)),
            listOf("Die zugehoerigen Aufnahmen muessen geladen sein")
        )
    }
}

/** GPX-Tracklog: Position der geladenen Aufnahmen nach Zeit. */
object GpxModul : ImportModul {
    override val name = "GPX-Tracklog"
    override val nimmtAn = "GPX-Datei *.gpx"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isFile || pfad.endung() != "gpx") return null
        return ImportPlan(
            name, "Positionen aus ${pfad.name} den Aufnahmen zuordnen", listOf(ImportSchritt.GpxTrack(pfad)),
            listOf("Die Aufnahmen brauchen Datum und Startzeit")
        )
    }
}

/** Einzelne Audiodatei. */
object AudioDateiModul : ImportModul {
    override val name = "Audiodatei"
    override val nimmtAn = "WAV, MP3, FLAC, OGG, M4A"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isFile || pfad.endung() !in AUDIO_ENDUNGEN) return null
        return ImportPlan(name, "Aufnahme ${pfad.name} laden", listOf(ImportSchritt.AudioLaden(pfad)))
    }
}

/** Sonogramm-Bild (ohne Audio). */
object BildModul : ImportModul {
    override val name = "Sonogramm-Bild"
    override val nimmtAn = "PNG, JPG"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isFile || pfad.endung() !in BILD_ENDUNGEN) return null
        return ImportPlan(name, "Sonogramm-Bild ${pfad.name} laden", listOf(ImportSchritt.BildLaden(pfad)))
    }
}

/**
 * Ordner mit Aufnahmen: liegt genau ein AMSEL-Projekt darin, wird es geoeffnet; sonst werden
 * alle Audiodateien geladen und danach die Raven-Tabellen des Ordners eingelesen (z.B. Sitta).
 */
object AudioOrdnerModul : ImportModul {
    override val name = "Ordner"
    override val nimmtAn = "Ordner mit Aufnahmen, Tabellen oder einem AMSEL-Projekt"
    override fun plane(pfad: File): ImportPlan? {
        if (!pfad.isDirectory) return null
        val projekte = pfad.listFiles { f -> f.isFile && f.name.lowercase().endsWith(".amsel.json") }.orEmpty()
        if (projekte.size == 1) {
            return ImportPlan(name, "Projekt ${projekte[0].name} im Ordner oeffnen", listOf(ImportSchritt.ProjektOeffnen(projekte[0])))
        }
        val audio = audioDateienIn(pfad)
        if (audio.isEmpty()) return null
        val tabellen = pfad.listFiles { f -> f.isFile && f.endung() == "txt" && istRavenTabelle(f) }?.sortedBy { it.name.lowercase() }.orEmpty()
        val hinweise = buildList {
            if (projekte.size > 1) add("${projekte.size} AMSEL-Projekte im Ordner: keines wird geoeffnet, die Aufnahmen werden neu geladen")
            if (audio.size > 20) add("${audio.size} Aufnahmen: das Laden dauert")
        }
        return ImportPlan(
            name,
            "${audio.size} Aufnahme(n) aus ${pfad.name} laden" + if (tabellen.isNotEmpty()) ", ${tabellen.size} Tabelle(n) einlesen" else "",
            audio.map { ImportSchritt.AudioLaden(it) } + tabellen.map { ImportSchritt.RavenTabelle(it) },
            hinweise
        )
    }
}

/** Alle Import-Module; das erste zustaendige gewinnt (spezielle vor allgemeinen). */
object ImportRegister {

    val module: List<ImportModul> = listOf(
        AmselProjektModul, PirolSessionModul, RavenTabellenModul, GpxModul, BildModul, AudioDateiModul, AudioOrdnerModul
    )

    fun plane(pfad: File): ImportPlan? = module.firstNotNullOfOrNull { it.plane(pfad) }

    /**
     * Macht aus einer eingetippten oder eingefuegten Angabe einen Pfad, wie die Adresszeile des
     * Explorers: Anfuehrungszeichen ("Als Pfad kopieren") und Leerraum weg, `file:`-Adressen,
     * `~` und Umgebungsvariablen wie `%USERPROFILE%` aufgeloest. null = leere Eingabe.
     */
    fun pfadAusEingabe(eingabe: String): File? {
        var text = eingabe.trim().trim('"', '\'').trim()
        if (text.isEmpty()) return null
        if (text.startsWith("file:")) {
            try { return File(java.net.URI(text)) } catch (_: Exception) { text = text.removePrefix("file:").trimStart('/') }
        }
        text = Regex("%([A-Za-z_][A-Za-z0-9_()]*)%").replace(text) { m -> System.getenv(m.groupValues[1]) ?: m.value }
        if (text == "~" || text.startsWith("~/") || text.startsWith("~\\")) {
            text = System.getProperty("user.home") + text.substring(1)
        }
        return File(text)
    }
}
