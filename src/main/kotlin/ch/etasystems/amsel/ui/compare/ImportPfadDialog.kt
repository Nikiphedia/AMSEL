package ch.etasystems.amsel.ui.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.importer.ImportPlan
import ch.etasystems.amsel.core.importer.ImportRegister
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import javax.swing.JFileChooser

/**
 * Pfad aus der Zwischenablage: eine im Explorer kopierte Datei oder ein kopierter Ordner
 * (Dateiliste, die erste zaehlt) oder kopierter Text (erste nicht leere Zeile).
 */
private fun pfadAusZwischenablage(): String? = try {
    val ablage = Toolkit.getDefaultToolkit().systemClipboard
    when {
        ablage.isDataFlavorAvailable(DataFlavor.javaFileListFlavor) ->
            (ablage.getData(DataFlavor.javaFileListFlavor) as? List<*>)?.firstOrNull()?.let { (it as? File)?.path }
        ablage.isDataFlavorAvailable(DataFlavor.stringFlavor) ->
            (ablage.getData(DataFlavor.stringFlavor) as? String)?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        else -> null
    }
} catch (e: Exception) {
    null   // Zwischenablage gerade von einem anderen Programm belegt
}

/**
 * Import-Dialog: Der Pfad einer Datei oder eines Ordners wird eingetippt oder eingefuegt
 * (wie in der Adresszeile des Explorers) oder ueber "Datei..." / "Ordner..." gewaehlt.
 * [ImportRegister] erkennt, was es ist; der Dialog zeigt vor dem Laden, was geschehen wird.
 */
@Composable
internal fun ImportPfadDialog(
    startOrdner: File?,
    onImport: (ImportPlan) -> Unit,
    onDismiss: () -> Unit,
    startEingabe: String = ""
) {
    var eingabe by remember { mutableStateOf(startEingabe) }
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var meldung by remember { mutableStateOf("") }
    val fokus = remember { FocusRequester() }

    // Erkennen im Hintergrund, kurz nach der letzten Eingabe (ein ZIP wird dafuer geoeffnet)
    LaunchedEffect(eingabe) {
        plan = null
        val pfad = ImportRegister.pfadAusEingabe(eingabe)
        if (pfad == null) {
            meldung = ""
            return@LaunchedEffect
        }
        delay(250)
        val (neu, text) = withContext(Dispatchers.IO) {
            when {
                !pfad.exists() -> null to "Nicht gefunden: ${pfad.path}"
                else -> ImportRegister.plane(pfad).let { p ->
                    p to if (p == null) {
                        if (pfad.isDirectory) "In diesem Ordner liegt nichts, was AMSEL laden kann"
                        else "Dieses Dateiformat kennt AMSEL nicht"
                    } else ""
                }
            }
        }
        plan = neu
        meldung = text
    }
    LaunchedEffect(Unit) { fokus.requestFocus() }

    fun durchsuchen(ordner: Boolean) {
        val aktuell = ImportRegister.pfadAusEingabe(eingabe)
        val start = when {
            aktuell == null -> startOrdner
            aktuell.isDirectory -> aktuell
            else -> aktuell.absoluteFile.parentFile?.takeIf { it.isDirectory } ?: startOrdner
        }
        if (!ordner) {
            // Dateidialog von Windows (wie im Explorer): in Adresszeile und Feld "Dateiname"
            // lassen sich Pfade einfuegen. Der Swing-Dialog kann das nicht.
            val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Datei waehlen", java.awt.FileDialog.LOAD)
            start?.let { dialog.directory = it.path }
            dialog.isVisible = true
            val name = dialog.file
            if (name != null) eingabe = File(dialog.directory, name).path
            return
        }
        // Ordner: der Windows-Dateidialog von AWT kann keine Ordner waehlen
        val chooser = JFileChooser(start).apply {
            dialogTitle = "Ordner waehlen"
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) eingabe = chooser.selectedFile.path
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Oeffnen / Importieren") },
        text = {
            Column(modifier = Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = eingabe,
                    onValueChange = { eingabe = it },
                    label = { Text("Pfad einer Datei oder eines Ordners") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(fokus).onPreviewKeyEvent { e ->
                        val p = plan
                        val einfuegen = e.type == KeyEventType.KeyDown &&
                            ((e.key == Key.V && e.isCtrlPressed) || (e.key == Key.Insert && e.isShiftPressed))
                        if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && p != null) {
                            onImport(p)
                            true
                        } else if (einfuegen) {
                            // Selbst einfuegen: eine im Explorer kopierte Datei liegt nicht als Text
                            // in der Zwischenablage, das Textfeld allein wuerde nichts einfuegen
                            pfadAusZwischenablage()?.let { eingabe = it }
                            true
                        } else false
                    }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pfadAusZwischenablage()?.let { eingabe = it } }) { Text("Einfuegen") }
                    OutlinedButton(onClick = { durchsuchen(ordner = false) }) { Text("Datei...") }
                    OutlinedButton(onClick = { durchsuchen(ordner = true) }) { Text("Ordner...") }
                }

                val p = plan
                if (p != null) {
                    Text("${p.modul}: ${p.beschreibung}", style = MaterialTheme.typography.bodyMedium)
                    for (hinweis in p.hinweise) {
                        Text(
                            hinweis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (meldung.isNotEmpty()) {
                    Text(meldung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text("AMSEL laedt:", style = MaterialTheme.typography.labelMedium)
                    for (modul in ImportRegister.module) {
                        Text(
                            "${modul.name}: ${modul.nimmtAn}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { plan?.let(onImport) }, enabled = plan != null) { Text("Oeffnen") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        }
    )
}
