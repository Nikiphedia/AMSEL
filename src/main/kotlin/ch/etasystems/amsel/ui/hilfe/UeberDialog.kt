package ch.etasystems.amsel.ui.hilfe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.AppVersion
import ch.etasystems.amsel.core.hilfe.Anleitung
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.data.resolvedModelDir
import java.io.File

/** "Über AMSEL": Version, Lizenz, Speicherorte, Links. */
@Composable
fun UeberDialog(onSchliessen: () -> Unit) {
    val daten = remember { File(System.getProperty("user.home"), "Documents/AMSEL") }
    val modelle = remember { runCatching { SettingsStore.load().resolvedModelDir() }.getOrNull() }
    val javaVersion = remember { System.getProperty("java.version").orEmpty() }
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text("AMSEL ${AppVersion.nummer}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Another Mel Spectrogram Event Locator: Sonogramm-Analyse und Artenerkennung", style = MaterialTheme.typography.bodyMedium)
                Text("Lizenz: GNU General Public License v3. Modelle (BirdNET, Perch, Nighthawk ...) haben eigene Lizenzen; " +
                    "sie liegen nicht bei und werden separat bezogen.", style = MaterialTheme.typography.bodySmall)
                Text("Daten: ${daten.path}", style = MaterialTheme.typography.bodySmall)
                if (modelle != null) Text("Modelle: ${modelle.path}", style = MaterialTheme.typography.bodySmall)
                Text("Java $javaVersion", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { oeffneLink(Anleitung.RELEASES) }) { Text("Versionen und Downloads") }
                    TextButton(onClick = {
                        try { daten.mkdirs(); java.awt.Desktop.getDesktop().open(daten) } catch (_: Exception) { }
                    }) { Text("Datenordner öffnen") }
                }
            }
        },
        confirmButton = { Button(onClick = onSchliessen) { Text("Schliessen") } }
    )
}
