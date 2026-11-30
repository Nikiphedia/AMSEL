package ch.etasystems.amsel.ui.compare

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.importer.ImportPlan
import ch.etasystems.amsel.core.importer.TabellenVariante

/**
 * Auswahl der Tabelle beim Import einer PIROL-Session mit Rescan-Varianten. Vorgewaehlt ist die
 * erste ([ImportPlan.varianten], das Original); abgebrochene Varianten sind markiert.
 *
 * @param onImport der Plan mit der gewaehlten Tabelle
 */
@Composable
fun TabellenWahlDialog(
    plan: ImportPlan,
    onImport: (ImportPlan) -> Unit,
    onAbbrechen: () -> Unit
) {
    var gewaehlt by remember(plan) { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onAbbrechen,
        title = { Text("Welche Erkennungen laden?") },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 420.dp, max = 640.dp).heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    plan.beschreibung,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                plan.varianten.forEachIndexed { i, v ->
                    VarianteZeile(v, gewaehlt == i) { gewaehlt = i }
                }
                Text(
                    "Die Aufnahmen sind bei allen gleich. Eine andere Tabelle laesst sich spaeter ueber " +
                        "Datei > Oeffnen / Importieren dazuladen (Datei recording.rescan-...selections.txt).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(plan.mitTabelle(plan.varianten[gewaehlt])) }) { Text("Laden") }
        },
        dismissButton = {
            TextButton(onClick = onAbbrechen) { Text("Abbrechen") }
        }
    )
}

@Composable
private fun VarianteZeile(v: TabellenVariante, gewaehlt: Boolean, onWahl: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onWahl).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = gewaehlt, onClick = onWahl)
        Column {
            Text(v.titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (v.angaben.isNotEmpty()) {
                Text(
                    v.angaben,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (v.abgebrochen) Color(0xFFFFA000) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
