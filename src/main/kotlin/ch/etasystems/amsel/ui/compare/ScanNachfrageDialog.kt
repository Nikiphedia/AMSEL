package ch.etasystems.amsel.ui.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.classifier.OnnxBirdNetV3
import ch.etasystems.amsel.core.classifier.ScanHerkunft
import ch.etasystems.amsel.data.ModelEntry

/** Anzeigename eines Modells; tragen mehrere denselben Namen, mit Dateiname zur Unterscheidung. */
fun modellBezeichnung(m: ModelEntry, alle: List<ModelEntry>): String =
    if (alle.count { it.name == m.name } > 1 && m.filename != "_python_bridge") "${m.name} (${m.filename})" else m.name

/**
 * Nachfrage vor dem Scan: welche Erkennungen die Datei schon hat (Modell, Anzahl, bearbeitet)
 * und mit welchem Modell jetzt gescannt wird. Gleiches Modell ersetzt dessen offene Erkennungen,
 * ein anderes Modell kommt dazu (Modellvergleich). Bestaetigte und abgelehnte bleiben immer.
 */
@Composable
fun ScanNachfrageDialog(
    dateiName: String,
    vorhanden: List<ScanHerkunft.Vorhanden>,
    modelle: List<ModelEntry>,
    aktivesModell: String,
    onScannen: (modellDatei: String, auchAeltereScans: Boolean) -> Unit,
    onAbbrechen: () -> Unit,
    /** Nur im Stapel: Datei auslassen */
    onUeberspringen: (() -> Unit)? = null,
    /** Nur im Stapel: Antwort fuer alle weiteren Dateien uebernehmen */
    fuerAlle: Boolean = false,
    onFuerAlle: ((Boolean) -> Unit)? = null,
    abbrechenText: String = "Abbrechen",
    /** Text, wenn es noch keine Erkennungen gibt (beim Scan aller Dateien: Mehrzahl) */
    leerText: String = "Diese Datei hat noch keine Erkennungen.",
    vorhandenText: String = "Vorhandene Erkennungen:"
) {
    var gewaehlt by remember { mutableStateOf(aktivesModell.takeIf { a -> modelle.any { it.filename == a } } ?: modelle.firstOrNull()?.filename.orEmpty()) }
    var auchAeltere by remember { mutableStateOf(true) }
    var fehler by remember { mutableStateOf("") }
    val gewaehlteArt = ScanHerkunft.artFuerDatei(gewaehlt)
    val gleicherScan = vorhanden.firstOrNull { it.art.isNotEmpty() && it.art == gewaehlteArt }
    val aeltere = vorhanden.firstOrNull { it.aelterScan }

    AlertDialog(
        onDismissRequest = onAbbrechen,
        title = { Text("Scan: $dateiName") },
        text = {
            Column(modifier = Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (vorhanden.isEmpty()) {
                    Text(leerText, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(vorhandenText, style = MaterialTheme.typography.labelLarge)
                    for (v in vorhanden) {
                        Text(
                            "${v.bezeichnung}: ${v.anzahl}" +
                                (if (v.bestaetigt + v.abgelehnt > 0) " (${v.bestaetigt} bestätigt, ${v.abgelehnt} abgelehnt)" else ""),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                HorizontalDivider()
                Text("Modell für diesen Scan:", style = MaterialTheme.typography.labelLarge)
                for (m in modelle) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.selectable(selected = gewaehlt == m.filename, onClick = { gewaehlt = m.filename; fehler = "" })
                    ) {
                        RadioButton(selected = gewaehlt == m.filename, onClick = { gewaehlt = m.filename; fehler = "" })
                        Text(modellBezeichnung(m, modelle), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                // Was passieren wird
                Text(
                    if (gleicherScan != null)
                        "Ersetzt die offenen Erkennungen von ${gleicherScan.bezeichnung}. Bestätigte, abgelehnte und unklare bleiben, ebenso alle anderen Modelle und Importe."
                    else
                        "Kommt zu den vorhandenen Erkennungen dazu (Modellvergleich). Nichts wird ersetzt" +
                            (if (aeltere != null && auchAeltere) ", ausser offene Erkennungen älterer Scans." else "."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (aeltere != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = auchAeltere, onCheckedChange = { auchAeltere = it })
                        Text(
                            "Offene Erkennungen älterer Scans ohne Modellangabe (${aeltere.anzahl}) ersetzen",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (onFuerAlle != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = fuerAlle, onCheckedChange = onFuerAlle)
                        Text("Für alle weiteren Dateien gleich entscheiden", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (fehler.isNotEmpty()) {
                    Text(fehler, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = gewaehlt.isNotEmpty(),
                onClick = {
                    // Wie im Modell-Dialog: nur ein brauchbares Modell aktivieren
                    val grund = OnnxBirdNetV3.pruefeAuswahl(gewaehlt)
                    if (grund != null) fehler = grund else onScannen(gewaehlt, auchAeltere)
                }
            ) { Text("Scannen") }
        },
        dismissButton = {
            Row {
                if (onUeberspringen != null) TextButton(onClick = onUeberspringen) { Text("Überspringen") }
                TextButton(onClick = onAbbrechen) { Text(abbrechenText) }
            }
        }
    )
}
