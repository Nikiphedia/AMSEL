package ch.etasystems.amsel.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Saison-Zeitraum einer Art in einer Artenliste (Format v4, gemeinsam mit PIROL, siehe
 * PIROL tools/SPECIES_LIST_FORMAT.md Abschnitt 3.3 und 4). [von] und [bis] wie in der Datei:
 * "MM" oder "MM-DD", beide Grenzen inklusiv, ohne Jahr. "MM" als [bis] = letzter Tag des Monats.
 * Von nach bis ueber den Jahreswechsel (z.B. "11" bis "02") ist erlaubt.
 */
data class Zeitraum(val von: String, val bis: String) {
    /** Anzeige: "04-20 bis 08-31" bzw. "Mai" fuer einen ganzen Monat. */
    fun text(): String = if (von == bis && von.length == 2) ListenSaison.monatsName(von.toInt()) else "$von bis $bis"
}

/** Saison-Logik der Artenlisten v4 (wie PIROL `ListSeason`). */
object ListenSaison {

    private val MONATSLAENGE = intArrayOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    private val MONATE = listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez")

    fun monatsName(m: Int): String = MONATE.getOrElse(m - 1) { m.toString() }

    /** "MM" oder "MM-DD" zu (Monat, Tag); [ende]: "MM" = letzter Tag. null = ungueltig. */
    fun grenze(text: String?, ende: Boolean): Pair<Int, Int>? {
        val t = text?.trim() ?: return null
        val m = Regex("""^(\d{2})(?:-(\d{2}))?$""").matchEntire(t) ?: return null
        val monat = m.groupValues[1].toInt()
        if (monat !in 1..12) return null
        val tagText = m.groupValues[2]
        val tag = if (tagText.isEmpty()) (if (ende) MONATSLAENGE[monat - 1] else 1) else tagText.toInt()
        if (tag !in 1..MONATSLAENGE[monat - 1]) return null
        return monat to tag
    }

    fun gueltig(z: Zeitraum): Boolean = grenze(z.von, false) != null && grenze(z.bis, true) != null

    /** Liegt (Monat, Tag) im Zeitraum? Ungueltiger Zeitraum: nein. */
    fun enthaelt(z: Zeitraum, monat: Int, tag: Int): Boolean {
        val v = grenze(z.von, false) ?: return false
        val b = grenze(z.bis, true) ?: return false
        val d = monat * 100 + tag
        val f = v.first * 100 + v.second
        val t = b.first * 100 + b.second
        return if (f <= t) d in f..t else d >= f || d <= t
    }

    /**
     * Saison-Pruefung: keine (gueltigen) Zeitraeume = ganzjaehrig; Datum unbekannt = nicht auswerten.
     * Sonst die Vereinigung aller Zeitraeume.
     */
    fun inSaison(zeitraeume: List<Zeitraum>?, monatTag: Pair<Int, Int>?): Boolean {
        val gueltige = zeitraeume?.filter { gueltig(it) }.orEmpty()
        if (gueltige.isEmpty() || monatTag == null) return true
        return gueltige.any { enthaelt(it, monatTag.first, monatTag.second) }
    }

    /** Ganze Monate (1..12) zu Zeitraeumen: zusammenhaengende Monate als ein Zeitraum, ueber den Jahreswechsel. */
    fun ausMonaten(monate: Set<Int>): List<Zeitraum> {
        val m = monate.filter { it in 1..12 }.toSortedSet()
        if (m.isEmpty() || m.size == 12) return emptyList()
        val laeufe = mutableListOf<MutableList<Int>>()
        for (x in m) {
            if (laeufe.isNotEmpty() && laeufe.last().last() == x - 1) laeufe.last() += x else laeufe += mutableListOf(x)
        }
        // Dezember und Januar verbinden
        if (laeufe.size > 1 && laeufe.first().first() == 1 && laeufe.last().last() == 12) {
            val erster = laeufe.removeAt(0)
            laeufe.last().addAll(erster)
        }
        fun mm(x: Int) = x.toString().padStart(2, '0')
        return laeufe.map { Zeitraum(mm(it.first()), mm(it.last())) }
    }

    /** Monate (1..12), die ein Zeitraum ganz oder teilweise beruehrt (fuer die Monatsleiste). */
    fun monate(zeitraeume: List<Zeitraum>): Set<Int> =
        (1..12).filter { monat ->
            zeitraeume.any { z -> (1..MONATSLAENGE[monat - 1]).any { tag -> enthaelt(z, monat, tag) } }
        }.toSet()

    /**
     * Text der Saisonzeile zu Zeitraeumen: "04-20..08-31, 11..02". Leer = ganzjaehrig.
     * @return Zeitraeume oder null mit dem ersten ungueltigen Teil
     */
    fun lesen(text: String): Pair<List<Zeitraum>?, String?> {
        val teile = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val ergebnis = mutableListOf<Zeitraum>()
        for (t in teile) {
            val grenzen = t.split("..", " bis ").map { it.trim() }
            val z = when (grenzen.size) {
                1 -> Zeitraum(grenzen[0], grenzen[0])
                2 -> Zeitraum(grenzen[0], grenzen[1])
                else -> return null to t
            }
            if (!gueltig(z)) return null to t
            ergebnis += z
        }
        return ergebnis to null
    }

    fun schreiben(zeitraeume: List<Zeitraum>): String =
        zeitraeume.joinToString(", ") { if (it.von == it.bis) it.von else "${it.von}..${it.bis}" }

    /** Beginn einer Aufnahme aus den Metadaten (Datum "YYYY-MM-DD", Zeit "HH:MM[:SS]"); null = unbekannt. */
    fun beginn(meta: RecordingMetadata?): LocalDateTime? {
        val datum = meta?.date?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val tag = try { LocalDate.parse(datum.take(10)) } catch (_: Exception) { return null }
        val zeit = meta.time.trim().let { t ->
            try { if (t.isEmpty()) LocalTime.MIDNIGHT else LocalTime.parse(if (t.length == 5) "$t:00" else t.take(8)) }
            catch (_: Exception) { LocalTime.MIDNIGHT }
        }
        return LocalDateTime.of(tag, zeit)
    }

    /** (Monat, Tag) eines Zeitpunkts [sekunden] nach [beginn]; null bei unbekanntem Beginn. */
    fun monatTag(beginn: LocalDateTime?, sekunden: Double): Pair<Int, Int>? =
        beginn?.plusNanos((sekunden * 1e9).toLong())?.let { it.monthValue to it.dayOfMonth }
}
