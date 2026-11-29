package ch.etasystems.amsel.ui.compare

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Oeffnen-Dialog von Windows in der heutigen Form (mit Adresszeile, in die man einen Pfad
 * eintippt oder einfuegt). `java.awt.FileDialog` zeigt unter Windows nur die alte Form ohne
 * Adresszeile, darum oeffnet AMSEL den Dialog ueber die .NET-Klasse `OpenFileDialog` in
 * Windows PowerShell, die zu jedem Windows gehoert. Elternfenster ist das AMSEL-Fenster.
 *
 * Ordner: Ist [ordnerErlaubt], steht im Feld "Dateiname" der Platzhalter [ORDNER_PLATZHALTER].
 * Wer in einen Ordner wechselt (Adresszeile) und "Oeffnen" drueckt, bekommt diesen Ordner.
 *
 * Laeuft PowerShell nicht, faellt AMSEL auf `java.awt.FileDialog` zurueck.
 */
object Dateidialog {
    private val logger = LoggerFactory.getLogger(Dateidialog::class.java)

    const val ORDNER_PLATZHALTER = "Diesen Ordner oeffnen"

    /** Ein Eintrag der Typ-Auswahl: Name und Endungen ohne Punkt (leer = alle Dateien). */
    data class Filter(val name: String, val endungen: List<String>)

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    // Parameter kommen ueber Umgebungsvariablen, damit Pfade mit Sonderzeichen nicht gequotet werden muessen
    private val skript = """
        ${'$'}ErrorActionPreference = 'Stop'
        [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
        Add-Type -AssemblyName System.Windows.Forms
        [System.Windows.Forms.Application]::EnableVisualStyles()
        ${'$'}d = New-Object System.Windows.Forms.OpenFileDialog
        ${'$'}d.Title = ${'$'}env:AMSEL_DLG_TITEL
        ${'$'}d.Filter = ${'$'}env:AMSEL_DLG_FILTER
        ${'$'}d.Multiselect = (${'$'}env:AMSEL_DLG_MEHRERE -eq '1')
        ${'$'}d.DereferenceLinks = ${'$'}true
        ${'$'}d.RestoreDirectory = ${'$'}true
        if (${'$'}env:AMSEL_DLG_ORDNER -eq '1') {
            ${'$'}d.CheckFileExists = ${'$'}false
            ${'$'}d.ValidateNames = ${'$'}false
            ${'$'}d.FileName = ${'$'}env:AMSEL_DLG_PLATZHALTER
        }
        if (${'$'}env:AMSEL_DLG_START -and (Test-Path -LiteralPath ${'$'}env:AMSEL_DLG_START -PathType Container)) {
            ${'$'}d.InitialDirectory = ${'$'}env:AMSEL_DLG_START
        }
        ${'$'}besitzer = ${'$'}null
        try {
            ${'$'}h = (Get-Process -Id ([int]${'$'}env:AMSEL_DLG_PID)).MainWindowHandle
            if (${'$'}h -ne [IntPtr]::Zero) {
                ${'$'}besitzer = New-Object System.Windows.Forms.NativeWindow
                ${'$'}besitzer.AssignHandle(${'$'}h)
            }
        } catch { }
        ${'$'}r = if (${'$'}besitzer) { ${'$'}d.ShowDialog(${'$'}besitzer) } else { ${'$'}d.ShowDialog() }
        if (${'$'}besitzer) { ${'$'}besitzer.ReleaseHandle() }
        if (${'$'}r -eq [System.Windows.Forms.DialogResult]::OK) {
            foreach (${'$'}f in ${'$'}d.FileNames) { [Console]::Out.WriteLine('P:' + ${'$'}f) }
        }
        [Console]::Out.WriteLine('ENDE')
    """.trimIndent()

    private fun filterText(filter: List<Filter>): String {
        val eintraege = filter.ifEmpty { listOf(Filter("Alle Dateien", emptyList())) }.map { f ->
            val muster = if (f.endungen.isEmpty()) "*.*" else f.endungen.joinToString(";") { "*.$it" }
            "${f.name}|$muster"
        }
        // "Alle Dateien" immer anbieten, damit jede Datei waehlbar bleibt
        return if (filter.any { it.endungen.isEmpty() }) eintraege.joinToString("|")
        else (eintraege + "Alle Dateien (*.*)|*.*").joinToString("|")
    }

    /**
     * Zeigt den Dialog und wartet, bis er geschlossen ist (im Hintergrund, blockiert die Oberflaeche nicht).
     * @return gewaehlte Dateien/Ordner; leer, wenn abgebrochen
     */
    suspend fun oeffnen(
        titel: String,
        startOrdner: File? = null,
        filter: List<Filter> = emptyList(),
        mehrere: Boolean = false,
        ordnerErlaubt: Boolean = false
    ): List<File> = withContext(Dispatchers.IO) {
        if (windows) {
            val ergebnis = try {
                ueberPowerShell(titel, startOrdner, filter, mehrere, ordnerErlaubt)
            } catch (e: Exception) {
                logger.warn("Windows-Dateidialog ueber PowerShell nicht verfuegbar: {}", e.message)
                null
            }
            if (ergebnis != null) return@withContext ergebnis
        }
        withContext(Dispatchers.Main) { ueberAwt(titel, startOrdner, mehrere) }
    }

    /** null = PowerShell lief nicht richtig (dann Rueckfall), sonst die Auswahl. */
    private fun ueberPowerShell(
        titel: String,
        startOrdner: File?,
        filter: List<Filter>,
        mehrere: Boolean,
        ordnerErlaubt: Boolean
    ): List<File>? {
        val kodiert = Base64.getEncoder().encodeToString(skript.toByteArray(Charsets.UTF_16LE))
        val pb = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-NonInteractive", "-STA",
            "-ExecutionPolicy", "Bypass", "-EncodedCommand", kodiert
        )
        pb.environment().apply {
            put("AMSEL_DLG_TITEL", titel)
            put("AMSEL_DLG_FILTER", filterText(filter))
            put("AMSEL_DLG_MEHRERE", if (mehrere) "1" else "0")
            put("AMSEL_DLG_ORDNER", if (ordnerErlaubt) "1" else "0")
            put("AMSEL_DLG_PLATZHALTER", ORDNER_PLATZHALTER)
            put("AMSEL_DLG_START", startOrdner?.takeIf { it.isDirectory }?.absolutePath.orEmpty())
            put("AMSEL_DLG_PID", ProcessHandle.current().pid().toString())
        }
        pb.redirectErrorStream(true)
        val prozess = pb.start()
        prozess.outputStream.close()
        val zeilen = prozess.inputStream.bufferedReader(Charsets.UTF_8).readLines()
        prozess.waitFor(10, TimeUnit.SECONDS)
        if (zeilen.none { it.trim() == "ENDE" }) {
            logger.warn("PowerShell-Dateidialog ohne Abschluss: {}", zeilen.take(5).joinToString(" | "))
            return null
        }
        return zeilen.filter { it.startsWith("P:") }.map { zeile ->
            val datei = File(zeile.removePrefix("P:").trim())
            // Platzhalter: der Nutzer wollte den Ordner selbst
            if (ordnerErlaubt && !datei.exists() && datei.name.equals(ORDNER_PLATZHALTER, ignoreCase = true)) {
                datei.parentFile ?: datei
            } else datei
        }.distinct()
    }

    /** Rueckfall (nicht Windows oder PowerShell fehlt): AWT-Dialog, waehlt keine Ordner. */
    private fun ueberAwt(titel: String, startOrdner: File?, mehrere: Boolean): List<File> {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, titel, java.awt.FileDialog.LOAD)
        dialog.isMultipleMode = mehrere
        startOrdner?.takeIf { it.isDirectory }?.let { dialog.directory = it.path }
        dialog.isVisible = true
        return dialog.files.orEmpty().toList()
    }
}
