package ch.etasystems.amsel.core.hilfe

/** Ein Stueck Text mit Auszeichnung (fett, Code); Links werden zu ihrem Text. */
data class TextTeil(val text: String, val fett: Boolean = false, val code: Boolean = false)

/** Ein Baustein der Anleitung, so wie das Hilfe-Fenster ihn zeichnet. */
sealed class Block {
    data class Ueberschrift(val ebene: Int, val text: String) : Block()
    data class Absatz(val teile: List<TextTeil>) : Block()
    /** Aufzaehlung; [marke] = "•" oder "1." usw., [tiefe] 0 = oberste Ebene */
    data class Punkt(val marke: String, val tiefe: Int, val teile: List<TextTeil>) : Block()
    data class Tabelle(val kopf: List<List<TextTeil>>, val zeilen: List<List<List<TextTeil>>>) : Block()
    data class Code(val text: String) : Block()
    object Trenner : Block()
}

/** Ein Kapitel (`##`) mit seinen Bausteinen; [nummer] ist die Position in der Liste. */
data class Kapitel(val nummer: Int, val titel: String, val bloecke: List<Block>) {
    /** Reiner Text fuer die Suche (klein geschrieben). */
    val suchtext: String by lazy {
        (listOf(titel) + bloecke.map { b ->
            when (b) {
                is Block.Ueberschrift -> b.text
                is Block.Absatz -> b.teile.joinToString("") { it.text }
                is Block.Punkt -> b.teile.joinToString("") { it.text }
                is Block.Tabelle -> (b.kopf + b.zeilen.flatten()).joinToString(" ") { z -> z.joinToString("") { it.text } }
                is Block.Code -> b.text
                Block.Trenner -> ""
            }
        }).joinToString("\n").lowercase()
    }
}

/**
 * Liest die Bedienungsanleitung (Markdown, wie sie im Repository steht) fuer das Hilfe-Fenster.
 * Nur was die Anleitung nutzt: Ueberschriften, Absaetze, Aufzaehlungen (auch nummeriert und
 * eingerueckt), Tabellen, Code-Bloecke, Trennlinien; im Text **fett**, `Code` und [Links](...).
 * Kein vollstaendiger Markdown-Leser, keine Bibliothek noetig.
 */
object Anleitung {

    /** Pfad der Ressourcen im Programm (vom Build aus dem Repository kopiert). */
    const val RESSOURCE_ANLEITUNG = "/hilfe/Bedienungsanleitung.md"
    const val RESSOURCE_AENDERUNGEN = "/hilfe/CHANGELOG.md"

    /** Online-Fassung (fuer Bilder und den neuesten Stand). */
    const val ONLINE = "https://github.com/Nikiphedia/AMSEL/blob/main/Bedienungsanleitung.md"
    const val RELEASES = "https://github.com/Nikiphedia/AMSEL/releases"

    /** Text einer mitgelieferten Ressource; null = fehlt (z.B. Entwicklungsstand ohne Build). */
    fun ressource(pfad: String): String? =
        Anleitung::class.java.getResourceAsStream(pfad)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }

    private val PUNKT = Regex("""^(\s*)([-*]|\d+\.)\s+(.*)$""")
    private val UEBERSCHRIFT = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val TABELLEN_TRENNER = Regex("""^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")

    /**
     * Zerlegt den Text in Kapitel. Was vor dem ersten `##` steht (Titel, Version), wird Kapitel 0
     * "Einleitung", falls es Inhalt hat.
     */
    fun kapitel(markdown: String): List<Kapitel> {
        val zeilen = markdown.replace("\r\n", "\n").removePrefix("﻿").split('\n')
        val kapitel = mutableListOf<Kapitel>()
        var titel = "Einleitung"
        var bloecke = mutableListOf<Block>()
        fun abschliessen() {
            if (bloecke.isNotEmpty() || titel != "Einleitung") kapitel += Kapitel(kapitel.size, titel, bloecke)
            bloecke = mutableListOf()
        }
        var i = 0
        val absatz = StringBuilder()
        fun absatzEnde() {
            if (absatz.isNotBlank()) bloecke += Block.Absatz(inline(absatz.toString().trim()))
            absatz.clear()
        }
        while (i < zeilen.size) {
            val z = zeilen[i]
            val t = z.trim()
            when {
                t.startsWith("```") -> {
                    absatzEnde()
                    val code = StringBuilder()
                    i++
                    while (i < zeilen.size && !zeilen[i].trim().startsWith("```")) { code.appendLine(zeilen[i]); i++ }
                    bloecke += Block.Code(code.toString().trimEnd())
                }
                UEBERSCHRIFT.matches(t) -> {
                    absatzEnde()
                    val m = UEBERSCHRIFT.matchEntire(t)!!
                    val ebene = m.groupValues[1].length
                    val text = textOhneAuszeichnung(m.groupValues[2])
                    if (ebene == 2) { abschliessen(); titel = text }
                    else if (ebene == 1 && kapitel.isEmpty() && bloecke.isEmpty()) { /* Dokumenttitel: ins Fenster, nicht in den Text */ }
                    else bloecke += Block.Ueberschrift(ebene, text)
                }
                t.matches(Regex("^-{3,}$|^\\*{3,}$")) -> { absatzEnde(); if (bloecke.isNotEmpty()) bloecke += Block.Trenner }
                t.startsWith("|") -> {
                    absatzEnde()
                    val tz = mutableListOf<String>()
                    while (i < zeilen.size && zeilen[i].trim().startsWith("|")) { tz += zeilen[i].trim(); i++ }
                    i--
                    val mitKopf = tz.size >= 2 && TABELLEN_TRENNER.matches(tz[1])
                    val zellen = tz.filterIndexed { k, _ -> !(mitKopf && k == 1) }.map { zeile ->
                        zeile.trim().removePrefix("|").removeSuffix("|").split('|').map { inline(it.trim()) }
                    }
                    bloecke += if (mitKopf) Block.Tabelle(zellen.first(), zellen.drop(1)) else Block.Tabelle(emptyList(), zellen)
                }
                PUNKT.matches(z) -> {
                    absatzEnde()
                    val m = PUNKT.matchEntire(z)!!
                    val tiefe = m.groupValues[1].replace("\t", "    ").length / 2
                    val marke = m.groupValues[2].let { if (it == "-" || it == "*") "•" else it }
                    // Fortsetzungszeilen (eingerueckt, kein neuer Punkt) gehoeren zum Punkt
                    val text = StringBuilder(m.groupValues[3])
                    while (i + 1 < zeilen.size && zeilen[i + 1].isNotBlank() && zeilen[i + 1].startsWith("  ") &&
                        !PUNKT.matches(zeilen[i + 1]) && !zeilen[i + 1].trim().startsWith("|")) {
                        text.append(' ').append(zeilen[i + 1].trim()); i++
                    }
                    bloecke += Block.Punkt(marke, tiefe, inline(text.toString()))
                }
                t.isEmpty() -> absatzEnde()
                else -> { if (absatz.isNotEmpty()) absatz.append(' '); absatz.append(t) }
            }
            i++
        }
        absatzEnde()
        abschliessen()
        return kapitel
    }

    /** Text ohne Auszeichnung (fuer Ueberschriften und Suche). */
    fun textOhneAuszeichnung(s: String): String = inline(s).joinToString("") { it.text }

    /** **fett**, `Code` und [Text](Ziel) im Fliesstext; alles andere bleibt wie geschrieben. */
    fun inline(s: String): List<TextTeil> {
        val teile = mutableListOf<TextTeil>()
        val sb = StringBuilder()
        var fett = false
        var i = 0
        fun weg() { if (sb.isNotEmpty()) { teile += TextTeil(sb.toString(), fett = fett); sb.clear() } }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '`' -> {
                    val ende = s.indexOf('`', i + 1)
                    if (ende < 0) { sb.append(c); i++; continue }
                    weg(); teile += TextTeil(s.substring(i + 1, ende), fett = fett, code = true); i = ende + 1; continue
                }
                c == '*' && i + 1 < s.length && s[i + 1] == '*' -> { weg(); fett = !fett; i += 2; continue }
                c == '[' -> {
                    val zu = s.indexOf(']', i + 1)
                    if (zu > 0 && zu + 1 < s.length && s[zu + 1] == '(') {
                        val klammer = s.indexOf(')', zu + 2)
                        if (klammer > 0) { sb.append(s, i + 1, zu); i = klammer + 1; continue }
                    }
                    sb.append(c)
                }
                else -> sb.append(c)
            }
            i++
        }
        weg()
        return teile
    }

    /** Kapitel, deren Text [suche] enthaelt (ohne Gross/Klein); leere Suche = alle. */
    fun suchen(kapitel: List<Kapitel>, suche: String): List<Kapitel> {
        val s = suche.trim().lowercase()
        return if (s.isEmpty()) kapitel else kapitel.filter { s in it.suchtext }
    }

    /** Abschnitt der Aenderungen zu [version] ("## [0.0.13] ..."), sonst der erste Versionsabschnitt. */
    fun aenderungenZu(changelog: String, version: String): String {
        val zeilen = changelog.replace("\r\n", "\n").split('\n')
        val starts = zeilen.indices.filter { zeilen[it].startsWith("## [") }
        if (starts.isEmpty()) return changelog
        val beginn = starts.firstOrNull { zeilen[it].startsWith("## [$version]") } ?: starts.first()
        val ende = starts.firstOrNull { it > beginn } ?: zeilen.size
        return zeilen.subList(beginn, ende).joinToString("\n").trim()
    }
}
