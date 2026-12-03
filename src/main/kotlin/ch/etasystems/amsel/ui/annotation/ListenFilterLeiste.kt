package ch.etasystems.amsel.ui.annotation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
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
import kotlin.math.roundToInt

/** Hoechster Wert des Haeufigkeits-Schiebers; ganz rechts heisst "ohne Grenze". */
private const val ANZAHL_SKALA = 20

/** Name der Vorlage, die genau diesem Filter entspricht, sonst "Eigener Filter". */
internal fun vorlagenName(filter: ListenFilter): String =
    ListenFilter.VORLAGEN.firstOrNull { it.second == filter }?.first ?: "Eigener Filter"

/**
 * Filterleiste der Erkennungsliste: feste Vorlagen im Menue, darunter aufklappbar
 * Konfidenz, Status, Haeufigkeit der Art und Sortierung.
 */
@Composable
fun ListenFilterLeiste(
    filter: ListenFilter,
    onFilter: (ListenFilter) -> Unit,
    modifier: Modifier = Modifier,
    /** Hinweis auf die Tasten J/N (nur in der Erkennungsliste sinnvoll) */
    mitTasten: Boolean = true
) {
    var menueOffen by remember { mutableStateOf(false) }
    var anpassen by remember { mutableStateOf(false) }
    val klein = MaterialTheme.typography.labelSmall

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.FilterList, null, modifier = Modifier.size(16.dp),
                tint = if (filter.aktiv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box {
                TextButton(
                    onClick = { menueOffen = true },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) { Text(vorlagenName(filter), style = klein) }
                DropdownMenu(expanded = menueOffen, onDismissRequest = { menueOffen = false }) {
                    for ((name, vorlage) in ListenFilter.VORLAGEN) {
                        DropdownMenuItem(
                            text = { Text(name, style = MaterialTheme.typography.bodySmall) },
                            onClick = { onFilter(vorlage); menueOffen = false }
                        )
                    }
                }
            }
            IconButton(onClick = { anpassen = !anpassen }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Default.Tune, "Filter anpassen", modifier = Modifier.size(16.dp))
            }
        }

        if (anpassen) {
            // Konfidenz in 5-%-Schritten
            Text(
                "Konfidenz ${(filter.minKonfidenz * 100).roundToInt()} bis ${(filter.maxKonfidenz * 100).roundToInt()} %",
                style = klein
            )
            RangeSlider(
                value = filter.minKonfidenz..filter.maxKonfidenz,
                onValueChange = { r ->
                    onFilter(filter.copy(minKonfidenz = (r.start * 20).roundToInt() / 20f, maxKonfidenz = (r.endInclusive * 20).roundToInt() / 20f))
                },
                valueRange = 0f..1f,
                steps = 19,
                modifier = Modifier.height(28.dp)
            )

            // Haeufigkeit der Art: Erkennungen je Art in der Aufnahme
            val maxAnzeige = if (filter.maxAnzahl == ListenFilter.OHNE_GRENZE) "beliebig" else filter.maxAnzahl.toString()
            Text("Erkennungen je Art: ${filter.minAnzahl} bis $maxAnzeige", style = klein)
            RangeSlider(
                value = filter.minAnzahl.coerceAtMost(ANZAHL_SKALA).toFloat()..
                    filter.maxAnzahl.coerceAtMost(ANZAHL_SKALA).toFloat(),
                onValueChange = { r ->
                    val max = r.endInclusive.roundToInt()
                    onFilter(filter.copy(
                        minAnzahl = r.start.roundToInt().coerceAtLeast(1),
                        maxAnzahl = if (max >= ANZAHL_SKALA) ListenFilter.OHNE_GRENZE else max
                    ))
                },
                valueRange = 1f..ANZAHL_SKALA.toFloat(),
                steps = ANZAHL_SKALA - 2,
                modifier = Modifier.height(28.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                for (s in StatusFilter.entries) {
                    FilterChip(
                        selected = filter.status == s, onClick = { onFilter(filter.copy(status = s)) },
                        label = { Text(s.text, style = klein) }, modifier = Modifier.height(26.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                Text("Sortieren:", style = klein)
                for (s in ArtSortierung.entries) {
                    FilterChip(
                        selected = filter.sortierung == s, onClick = { onFilter(filter.copy(sortierung = s)) },
                        label = { Text(s.text, style = klein) }, modifier = Modifier.height(26.dp)
                    )
                }
            }
            if (mitTasten) Text(
                "J bestätigen, N verwerfen (springt zur nächsten), Strg+Pfeil blättern",
                style = klein, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}
