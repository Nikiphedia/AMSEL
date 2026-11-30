package ch.etasystems.amsel.ui.compare

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Oeffnen- und Speichern-Dialog von Windows in der heutigen Form (mit Adresszeile, in die man
 * einen Pfad eintippt oder einfuegt). `java.awt.FileDialog` zeigt unter Windows nur die alte
 * Form ohne Adresszeile, `JFileChooser` ist kein Windows-Dialog. Darum oeffnet AMSEL den Dialog
 * ueber die .NET-Klassen `OpenFileDialog`/`SaveFileDialog` in Windows PowerShell, die zu jedem
 * Windows gehoert. Elternfenster ist das AMSEL-Fenster.
 *
 * Ordner: Ist beim Oeffnen `ordnerErlaubt`, steht im Feld "Dateiname" der Platzhalter
 * [ORDNER_PLATZHALTER]. Wer in einen Ordner wechselt (Adresszeile) und "Oeffnen" drueckt,
 * bekommt diesen Ordner.
 *
 * Laeuft PowerShell nicht, faellt AMSEL auf `java.awt.FileDialog` zurueck.
 */
object Dateidialog {
    private val logger = LoggerFactory.getLogger(Dateidialog::class.java)

    const val ORDNER_PLATZHALTER = "Diesen Ordner oeffnen"

    /** Ein Eintrag der Typ-Auswahl: Name und Endungen ohne Punkt (leer = alle Dateien). */
    data class Filter(val name: String, val endungen: List<String>)

    /** Ergebnis beim Speichern: gewaehlte Datei und Index des gewaehlten Typs (ab 0). */
    data class Speicherziel(val datei: File, val filterIndex: Int)

    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    /**
     * Quelltext des eigenen Dialogs (Ressource) und Ablage der uebersetzten DLL. Der Dateiname
     * traegt eine Pruefsumme des Quelltexts: aendert er sich, wird neu uebersetzt.
     */
    private val eigenerDialog: Pair<String, File>? by lazy {
        try {
            val quelle = Dateidialog::class.java.getResourceAsStream("/dateidialog/AmselDialog.cs")
                ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@lazy null
            val summe = java.security.MessageDigest.getInstance("SHA-256").digest(quelle.toByteArray())
                .take(6).joinToString("") { "%02x".format(it) }
            val basis = System.getenv("LOCALAPPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"))
            quelle to File(basis, "AMSEL/dateidialog/AmselDialog-$summe.dll")
        } catch (e: Exception) {
            logger.warn("Quelltext des Dateidialogs nicht lesbar: {}", e.message)
            null
        }
    }

    // Parameter kommen ueber Umgebungsvariablen, damit Pfade mit Sonderzeichen nicht gequotet werden muessen
    // Zuerst der eigene Dialog (AmselDialog.cs: Adresszeile, Ansicht "Liste"), einmal uebersetzt und
    // unter %LOCALAPPDATA%\AMSEL abgelegt; geht das nicht, die .NET-Klasse (Ansicht nicht einstellbar).
    private val skript = """
        ${'$'}ErrorActionPreference = 'Stop'
        [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
        ${'$'}h = [IntPtr]::Zero
        try { ${'$'}h = (Get-Process -Id ([int]${'$'}env:AMSEL_DLG_PID)).MainWindowHandle } catch { }
        ${'$'}direkt = ${'$'}false
        try {
            ${'$'}dll = ${'$'}env:AMSEL_DLG_DLL
            if (${'$'}dll -and ${'$'}env:AMSEL_DLG_CS) {
                if (-not (Test-Path -LiteralPath ${'$'}dll)) {
                    ${'$'}ordner = Split-Path -Parent ${'$'}dll
                    New-Item -ItemType Directory -Force -Path ${'$'}ordner | Out-Null
                    ${'$'}tmp = Join-Path ${'$'}ordner ([guid]::NewGuid().ToString() + '.dll')
                    Add-Type -TypeDefinition ${'$'}env:AMSEL_DLG_CS -OutputAssembly ${'$'}tmp -OutputType Library
                    try { Move-Item -LiteralPath ${'$'}tmp -Destination ${'$'}dll } catch { Remove-Item -LiteralPath ${'$'}tmp -ErrorAction SilentlyContinue }
                }
                Add-Type -Path ${'$'}dll
                ${'$'}idx = [int]${'$'}env:AMSEL_DLG_FILTERINDEX
                if (${'$'}env:AMSEL_DLG_ART -eq 'speichern') {
                    ${'$'}r = [AmselDialog.Dialog]::Speichern(${'$'}env:AMSEL_DLG_TITEL, ${'$'}env:AMSEL_DLG_FILTER, ${'$'}idx, ${'$'}env:AMSEL_DLG_START, ${'$'}env:AMSEL_DLG_NAME, ${'$'}h.ToInt64())
                } else {
                    ${'$'}r = [AmselDialog.Dialog]::Oeffnen(${'$'}env:AMSEL_DLG_TITEL, ${'$'}env:AMSEL_DLG_FILTER, ${'$'}idx, (${'$'}env:AMSEL_DLG_MEHRERE -eq '1'), (${'$'}env:AMSEL_DLG_ORDNER -eq '1'), ${'$'}env:AMSEL_DLG_PLATZHALTER, ${'$'}env:AMSEL_DLG_START, ${'$'}h.ToInt64())
                }
                ${'$'}direkt = ${'$'}true
                if (${'$'}r) {
                    [Console]::Out.WriteLine(${'$'}r[0])
                    for (${'$'}i = 1; ${'$'}i -lt ${'$'}r.Length; ${'$'}i++) { [Console]::Out.WriteLine('P:' + ${'$'}r[${'$'}i]) }
                }
            }
        } catch { [Console]::Out.WriteLine('W:' + ${'$'}_.Exception.Message) }
        if (${'$'}direkt) { [Console]::Out.WriteLine('ENDE'); exit 0 }
        Add-Type -AssemblyName System.Windows.Forms
        [System.Windows.Forms.Application]::EnableVisualStyles()
        if (${'$'}env:AMSEL_DLG_ART -eq 'speichern') {
            ${'$'}d = New-Object System.Windows.Forms.SaveFileDialog
            ${'$'}d.OverwritePrompt = ${'$'}true
            # Endung des gewaehlten Typs anhaengen (wie im eigenen Dialog), damit die Rueckfrage den echten Namen prueft
            ${'$'}d.AddExtension = ${'$'}true
            ${'$'}teile = ${'$'}env:AMSEL_DLG_FILTER.Split('|')
            ${'$'}wahl = [Math]::Max(1, [int]${'$'}env:AMSEL_DLG_FILTERINDEX)
            if (${'$'}teile.Length -ge (2 * ${'$'}wahl)) {
                ${'$'}m = ${'$'}teile[2 * ${'$'}wahl - 1].Split(';')[0]
                if (${'$'}m.StartsWith('*.') -and ${'$'}m.IndexOf('*', 1) -lt 0) { ${'$'}d.DefaultExt = ${'$'}m.Substring(2) }
            }
            ${'$'}d.FileName = ${'$'}env:AMSEL_DLG_NAME
        } else {
            ${'$'}d = New-Object System.Windows.Forms.OpenFileDialog
            ${'$'}d.Multiselect = (${'$'}env:AMSEL_DLG_MEHRERE -eq '1')
            if (${'$'}env:AMSEL_DLG_ORDNER -eq '1') {
                ${'$'}d.CheckFileExists = ${'$'}false
                ${'$'}d.ValidateNames = ${'$'}false
                ${'$'}d.FileName = ${'$'}env:AMSEL_DLG_PLATZHALTER
            }
        }
        ${'$'}d.Title = ${'$'}env:AMSEL_DLG_TITEL
        ${'$'}d.Filter = ${'$'}env:AMSEL_DLG_FILTER
        ${'$'}d.FilterIndex = [int]${'$'}env:AMSEL_DLG_FILTERINDEX
        ${'$'}d.DereferenceLinks = ${'$'}true
        ${'$'}d.RestoreDirectory = ${'$'}true
        if (${'$'}env:AMSEL_DLG_START -and (Test-Path -LiteralPath ${'$'}env:AMSEL_DLG_START -PathType Container)) {
            ${'$'}d.InitialDirectory = ${'$'}env:AMSEL_DLG_START
        }
        ${'$'}besitzer = ${'$'}null
        try {
            if (${'$'}h -ne [IntPtr]::Zero) {
                ${'$'}besitzer = New-Object System.Windows.Forms.NativeWindow
                ${'$'}besitzer.AssignHandle(${'$'}h)
            }
        } catch { }
        ${'$'}r = if (${'$'}besitzer) { ${'$'}d.ShowDialog(${'$'}besitzer) } else { ${'$'}d.ShowDialog() }
        if (${'$'}besitzer) { ${'$'}besitzer.ReleaseHandle() }
        if (${'$'}r -eq [System.Windows.Forms.DialogResult]::OK) {
            [Console]::Out.WriteLine('I:' + ${'$'}d.FilterIndex)
            foreach (${'$'}f in ${'$'}d.FileNames) { [Console]::Out.WriteLine('P:' + ${'$'}f) }
        }
        [Console]::Out.WriteLine('ENDE')
    """.trimIndent()

    private fun filterText(filter: List<Filter>, alleAnhaengen: Boolean): String {
        val eintraege = filter.ifEmpty { listOf(Filter("Alle Dateien", emptyList())) }.map { f ->
            val muster = if (f.endungen.isEmpty()) "*.*" else f.endungen.joinToString(";") { "*.$it" }
            "${f.name}|$muster"
        }
        // Beim Oeffnen "Alle Dateien" immer anbieten, damit jede Datei waehlbar bleibt
        return if (!alleAnhaengen || filter.isEmpty() || filter.any { it.endungen.isEmpty() }) eintraege.joinToString("|")
        else (eintraege + "Alle Dateien (*.*)|*.*").joinToString("|")
    }

    /**
     * Oeffnen-Dialog; wartet, bis er geschlossen ist (im Hintergrund, blockiert die Oberflaeche nicht).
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
                ueberPowerShell(
                    mapOf(
                        "AMSEL_DLG_ART" to "oeffnen",
                        "AMSEL_DLG_TITEL" to titel,
                        "AMSEL_DLG_FILTER" to filterText(filter, alleAnhaengen = true),
                        "AMSEL_DLG_FILTERINDEX" to "1",
                        "AMSEL_DLG_MEHRERE" to if (mehrere) "1" else "0",
                        "AMSEL_DLG_ORDNER" to if (ordnerErlaubt) "1" else "0",
                        "AMSEL_DLG_PLATZHALTER" to ORDNER_PLATZHALTER,
                        "AMSEL_DLG_START" to startOrdner?.takeIf { it.isDirectory }?.absolutePath.orEmpty()
                    )
                )
            } catch (e: Exception) {
                logger.warn("Windows-Dateidialog ueber PowerShell nicht verfuegbar: {}", e.message)
                null
            }
            if (ergebnis != null) {
                return@withContext ergebnis.second.map { datei ->
                    // Platzhalter: der Nutzer wollte den Ordner selbst
                    if (ordnerErlaubt && !datei.exists() && datei.name.equals(ORDNER_PLATZHALTER, ignoreCase = true)) {
                        datei.parentFile ?: datei
                    } else datei
                }.distinct()
            }
        }
        withContext(Dispatchers.Main) { ueberAwt(titel, startOrdner, java.awt.FileDialog.LOAD, mehrere, null) }
    }

    /**
     * Ordner waehlen: Oeffnen-Dialog mit dem Platzhalter im Feld "Dateiname". Wer eine Datei
     * waehlt, bekommt deren Ordner. @return Ordner oder null, wenn abgebrochen
     */
    suspend fun ordner(titel: String, startOrdner: File? = null): File? =
        oeffnen(titel, startOrdner, ordnerErlaubt = true).firstOrNull()
            ?.let { if (it.isDirectory) it else it.absoluteFile.parentFile }

    /**
     * Speichern-Dialog mit Typ-Auswahl und Rueckfrage vor dem Ueberschreiben.
     * Ohne Endung haengt der Dialog die des gewaehlten Typs an (die Rueckfrage gilt dann dem
     * vollstaendigen Namen). Der Aufrufer prueft die Endung trotzdem (Rueckfall auf AWT haengt nichts an).
     * @return Ziel oder null, wenn abgebrochen
     */
    suspend fun speichern(
        titel: String,
        vorschlag: File,
        filter: List<Filter>,
        filterIndex: Int = 0
    ): Speicherziel? = withContext(Dispatchers.IO) {
        if (windows) {
            val ergebnis = try {
                ueberPowerShell(
                    mapOf(
                        "AMSEL_DLG_ART" to "speichern",
                        "AMSEL_DLG_TITEL" to titel,
                        "AMSEL_DLG_FILTER" to filterText(filter, alleAnhaengen = false),
                        "AMSEL_DLG_FILTERINDEX" to (filterIndex + 1).toString(),
                        "AMSEL_DLG_NAME" to vorschlag.name,
                        "AMSEL_DLG_START" to vorschlag.absoluteFile.parentFile?.takeIf { it.isDirectory }?.absolutePath.orEmpty()
                    )
                )
            } catch (e: Exception) {
                logger.warn("Windows-Speicherdialog ueber PowerShell nicht verfuegbar: {}", e.message)
                null
            }
            if (ergebnis != null) {
                val datei = ergebnis.second.firstOrNull() ?: return@withContext null
                return@withContext Speicherziel(datei, (ergebnis.first - 1).coerceIn(0, (filter.size - 1).coerceAtLeast(0)))
            }
        }
        withContext(Dispatchers.Main) {
            ueberAwt(titel, vorschlag.absoluteFile.parentFile, java.awt.FileDialog.SAVE, false, vorschlag.name)
                .firstOrNull()?.let { Speicherziel(it, filterIndex) }
        }
    }

    /** null = PowerShell lief nicht richtig (dann Rueckfall), sonst Filterindex (ab 1) und Auswahl. */
    private fun ueberPowerShell(parameter: Map<String, String>): Pair<Int, List<File>>? {
        val kodiert = Base64.getEncoder().encodeToString(skript.toByteArray(Charsets.UTF_16LE))
        val pb = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-NonInteractive", "-STA",
            "-ExecutionPolicy", "Bypass", "-EncodedCommand", kodiert
        )
        pb.environment().apply {
            putAll(parameter)
            put("AMSEL_DLG_PID", ProcessHandle.current().pid().toString())
            eigenerDialog?.let { (quelle, dll) ->
                put("AMSEL_DLG_CS", quelle)
                put("AMSEL_DLG_DLL", dll.absolutePath)
            }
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
        zeilen.filter { it.startsWith("W:") }.forEach { logger.warn("Eigener Dateidialog nicht verfuegbar, nehme .NET: {}", it.removePrefix("W:")) }
        val index = zeilen.firstOrNull { it.startsWith("I:") }?.removePrefix("I:")?.trim()?.toIntOrNull() ?: 1
        val dateien = zeilen.filter { it.startsWith("P:") }.map { File(it.removePrefix("P:").trim()) }
        return index to dateien
    }

    /** Rueckfall (nicht Windows oder PowerShell fehlt): AWT-Dialog, waehlt keine Ordner. */
    private fun ueberAwt(titel: String, startOrdner: File?, modus: Int, mehrere: Boolean, name: String?): List<File> {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, titel, modus)
        dialog.isMultipleMode = mehrere
        startOrdner?.takeIf { it.isDirectory }?.let { dialog.directory = it.path }
        if (name != null) dialog.file = name
        dialog.isVisible = true
        return dialog.files.orEmpty().toList()
    }
}
