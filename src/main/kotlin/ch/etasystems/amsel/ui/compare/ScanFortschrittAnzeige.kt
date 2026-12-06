package ch.etasystems.amsel.ui.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.classifier.ScanFortschritt

/**
 * Fortschritt eines Scans: Balken, Anteil, Abschnitt, Treffer und geschaetzte Restzeit,
 * auf Wunsch mit "Abbrechen". Waehrend der Nachbearbeitung laeuft der Balken ohne Anteil.
 */
@Composable
fun ScanFortschrittAnzeige(
    f: ScanFortschritt,
    modifier: Modifier = Modifier,
    mitDatei: Boolean = false,
    onAbbrechen: (() -> Unit)? = null
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (mitDatei && f.datei.isNotEmpty()) {
            Text(
                "Scan: ${f.datei}", style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (f.nachbearbeitung) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
        } else {
            LinearProgressIndicator(progress = { f.anteil }, modifier = Modifier.fillMaxWidth().height(4.dp))
        }
        // Zwei Zeilen, damit es auch in der schmalen Seitenleiste nicht umbricht
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                f.kopf(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, modifier = Modifier.weight(1f)
            )
            // Auch in der Nachbearbeitung (Messwerte, beim Scan aller Dateien ~7 s zwischen zwei Dateien)
            if (onAbbrechen != null) {
                TextButton(
                    onClick = onAbbrechen, modifier = Modifier.height(30.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Abbrechen", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(
            f.details(), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}
