package ch.etasystems.amsel.ui.annotation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.annotation.ANNOTATION_COLORS
import ch.etasystems.amsel.core.classifier.ModellVergleich

/** Farbe einer Quelle (Spalte), gleich wie im Sonogramm und auf der Karte. */
fun quellenFarbe(index: Int): Color = Color(ANNOTATION_COLORS[(index * 3 + 1) % ANNOTATION_COLORS.size])

/** Kurzname fuer Spaltenkopf und Sonogramm-Beschriftung. */
fun quellenKurz(schluessel: String): String = ModellVergleich.quellenName(schluessel).substringBefore(' ')

private fun zeit(sec: Float): String {
    val s = sec.toInt()
    return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
    else String.format("%d:%02d", s / 60, s % 60)
}

private fun statusFarbe(s: ModellVergleich.Status) = when (s) {
    ModellVergleich.Status.BESTAETIGT -> Color(0xFF4CAF50)
    ModellVergleich.Status.ABGELEHNT -> Color(0xFFE57373)
    ModellVergleich.Status.UNKLAR -> Color(0xFFFFC107)
    ModellVergleich.Status.OFFEN -> Color.Unspecified
}

/**
 * Modellvergleich anstelle der Annotationsliste: oben die Artenuebersicht (gemeinsam / nur ein
 * Modell), darunter eine Zeile je Stelle und Art mit der Konfidenz jeder Quelle. Stellen, die nur
 * eine Quelle gefunden hat, sind hervorgehoben. Klick auf die Zeile oder einen Wert zeigt die
 * Erkennung im Sonogramm.
 */
@Composable
fun ModellVergleichPanel(
    ergebnis: ModellVergleich.Ergebnis,
    aktiveAnnotationId: String?,
    onZeige: (String) -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    var nurEinzeln by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Modellvergleich", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onExport, enabled = ergebnis.zeilen.isNotEmpty()) { Text("CSV") }
        }

        if (ergebnis.quellen.size < 2) {
            Text(
                if (ergebnis.quellen.isEmpty()) "Keine Erkennungen in dieser Datei."
                else "Nur eine Quelle (${ModellVergleich.quellenName(ergebnis.quellen[0])}). " +
                    "Fuer einen Vergleich mit einem anderen Modell scannen (F5, anderes Modell waehlen).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        } else {
            // Artenuebersicht
            Column(modifier = Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Gemeinsam (${ergebnis.gemeinsam.size}): " + ergebnis.gemeinsam.joinToString(", ").ifEmpty { "-" },
                    style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis
                )
                ergebnis.quellen.forEachIndexed { i, q ->
                    val nur = ergebnis.nurIn[q].orEmpty()
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 4.dp).size(8.dp).background(quellenFarbe(i), CircleShape))
                        Text(
                            " nur ${ModellVergleich.quellenName(q)} (${nur.size}): " + nur.joinToString(", ").ifEmpty { "-" },
                            style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = nurEinzeln, onCheckedChange = { nurEinzeln = it })
                    Text("Nur Stellen eines Modells zeigen", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        HorizontalDivider()

        // Kopf der Tabelle
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Zeit", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(52.dp))
            Text("Art", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            ergebnis.quellen.forEachIndexed { i, q ->
                Text(
                    quellenKurz(q), style = MaterialTheme.typography.labelSmall, color = quellenFarbe(i),
                    textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(58.dp)
                )
            }
        }
        HorizontalDivider()

        val zeilen = if (nurEinzeln) ergebnis.zeilen.filter { it.einzeln } else ergebnis.zeilen
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(zeilen, key = { "${it.art}@${it.startSec}" }) { z ->
                val aktiv = z.werte.values.any { it.annotationId == aktiveAnnotationId }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            when {
                                aktiv -> MaterialTheme.colorScheme.primaryContainer
                                z.einzeln && ergebnis.quellen.size > 1 -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                                else -> Color.Transparent
                            }
                        )
                        .clickable { onZeige(z.haupt.annotationId) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(zeit(z.startSec), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(52.dp))
                    Text(
                        z.anzeigeName, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    for (q in ergebnis.quellen) {
                        val t = z.werte[q]
                        Text(
                            when {
                                t == null -> "-"
                                t.konfidenz == null -> "ja"
                                else -> "${(t.konfidenz * 100).toInt()}%"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (t != null && t.status != ModellVergleich.Status.OFFEN) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                t == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                t.status != ModellVergleich.Status.OFFEN -> statusFarbe(t.status)
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(58.dp).let { m -> if (t != null) m.clickable { onZeige(t.annotationId) } else m }
                        )
                    }
                }
            }
        }
    }
}
