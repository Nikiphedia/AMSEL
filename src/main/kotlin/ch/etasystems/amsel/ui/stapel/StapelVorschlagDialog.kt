package ch.etasystems.amsel.ui.stapel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.importer.StapelVorschlag

/**
 * Viele oder lange Aufnahmen auf einmal: Stapelverarbeitung vorschlagen, statt alles ins
 * Hauptfenster zu laden.
 */
@Composable
fun StapelVorschlagDialog(
    befund: StapelVorschlag.Befund,
    onStapel: () -> Unit,
    onTrotzdem: () -> Unit,
    onAbbrechen: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onAbbrechen,
        title = { Text("Viele Aufnahmen auf einmal") },
        text = {
            Column(Modifier.width(480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Gewählt: ${StapelVorschlag.umfang(befund)}.", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Im Hauptfenster bleiben alle Aufnahmen gleichzeitig geladen. Scannen und Bearbeiten werden " +
                        "dann langsam, das Programm kann minutenlang wie eingefroren wirken.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Die Stapelverarbeitung lädt jede Aufnahme einzeln, scannt sie und speichert je ein Projekt " +
                        "daneben. Die Ergebnisse aller Projekte zeigt danach die Artenübersicht.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = { Button(onClick = onStapel) { Text("Stapelverarbeitung öffnen") } },
        dismissButton = {
            Row {
                TextButton(onClick = onTrotzdem) { Text("Trotzdem laden") }
                TextButton(onClick = onAbbrechen) { Text("Abbrechen") }
            }
        }
    )
}
