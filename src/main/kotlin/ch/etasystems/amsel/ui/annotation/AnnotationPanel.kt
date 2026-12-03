package ch.etasystems.amsel.ui.annotation

import ch.etasystems.amsel.ui.layout.textEingabe
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.etasystems.amsel.core.annotation.ANNOTATION_COLORS
import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.i18n.SpeciesTranslations
import ch.etasystems.amsel.data.SpeciesRegistry

/**
 * Seitenleiste mit Annotationen GRUPPIERT nach Art.
 * Jede Gruppe ist ausklappbar und zeigt einzelne Events.
 * Unterart-Komplexe werden mit Warnung markiert.
 */
@Composable
fun AnnotationPanel(
    annotations: List<Annotation>,
    activeAnnotationId: String?,
    editingLabelId: String?,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onUpdateLabel: (String, String) -> Unit,
    onStartEdit: (String) -> Unit,
    onStopEdit: () -> Unit,
    onZoomToEvent: ((Annotation) -> Unit)? = null,
    speciesLanguage: SpeciesTranslations.Language = SpeciesTranslations.Language.DE,
    showScientificNames: Boolean = true,
    // Multi-Select (U3)
    selectedAnnotationIds: Set<String> = emptySet(),
    onToggleSelection: (String) -> Unit = {},
    onSelectAll: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onDeleteSelected: () -> Unit = {},
    onExportReport: () -> Unit = {},
    onMesswerteNeu: () -> Unit = {},
    onShiftClick: (String) -> Unit = {},
    // Solo-Modus: nur Annotations im sichtbaren Viewport anzeigen
    isSoloMode: Boolean = false,
    viewStartSec: Float = 0f,
    viewEndSec: Float = 0f,
    /** Sprach-Memo einer Annotation abspielen oder stoppen (PIROL); null = keine Memo-Knoepfe */
    onMemo: ((Annotation) -> Unit)? = null,
    /** true, solange das Memo dieser Annotation spielt */
    memoSpielt: (Annotation) -> Boolean = { false },
    /** Listenfilter (Konfidenz, Status, Haeufigkeit, Sortierung) */
    filter: ListenFilter = ListenFilter(),
    onFilter: (ListenFilter) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Listenfilter zuerst (Haeufigkeit zaehlt ueber die ganze Aufnahme), dann Solo-Filter:
    // nur Annotations, die den sichtbaren Ausschnitt ueberlappen
    val gefiltert = remember(annotations, filter) { filter.anwenden(annotations) }
    val displayAnnotations = if (isSoloMode && viewEndSec > viewStartSec) {
        gefiltert.filter { ann ->
            ann.startTimeSec < viewEndSec && ann.endTimeSec > viewStartSec
        }
    } else {
        gefiltert
    }

    // Ueberlappende Annotations ermitteln
    val overlappingIds = remember(displayAnnotations) { ueberlappendeIds(displayAnnotations) }

    // Sprach-Locale fuer Label-Uebersetzung
    val locale = when (speciesLanguage) {
        SpeciesTranslations.Language.DE -> "de"
        SpeciesTranslations.Language.EN -> "en"
        SpeciesTranslations.Language.SCIENTIFIC -> "scientific"
    }

    // Gruppen aufbauen: BirdNET-Detektionen nach Art, manuelle unter "Manuelle Markierungen"
    val groups = remember(displayAnnotations, filter.sortierung) {
        // Gleiche Beschriftungen nur einmal zerlegen (Ortungstabellen: zehntausende Eintraege, wenige Labels)
        val schluessel = HashMap<String, String>()
        val konfidenz = HashMap<String, Float>()
        val liste = displayAnnotations
            .groupBy { a ->
                if (a.isBirdNetDetection) schluessel.getOrPut(a.label) { ListenFilter.artSchluessel(a) }
                else ListenFilter.artSchluessel(a)
            }
            .map { (speciesKey, events) ->
                val maxConf = events.maxOfOrNull { konfidenz.getOrPut(it.label) { extractConfidence(it.label) } } ?: 0f
                val color = events.first().colorIndex
                SpeciesGroup(speciesKey, events.sortedBy { it.startTimeSec }, maxConf, color)
            }
        when (filter.sortierung) {
            ArtSortierung.KONFIDENZ -> liste.sortedByDescending { it.maxConfidence }
            ArtSortierung.HAEUFIGKEIT -> liste.sortedWith(compareByDescending<SpeciesGroup> { it.events.size }.thenByDescending { it.maxConfidence })
            ArtSortierung.NAME -> liste.sortedBy { it.speciesKey.lowercase() }
        }
    }

    // Expanded State pro Gruppe
    val expandedGroups = remember { mutableStateMapOf<String, Boolean>() }

    Surface(
        modifier = modifier.fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(
                        "${groups.size} Arten, ${displayAnnotations.size} Events" +
                            if (filter.aktiv) " (von ${annotations.size})" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (annotations.isNotEmpty()) ListenFilterLeiste(filter = filter, onFilter = onFilter)
                    // Referenz-Sonogramme Info fuer aktive Annotation
                    val activeAnn = annotations.find { it.id == activeAnnotationId }
                    if (activeAnn != null && activeAnn.matchResults.isNotEmpty()) {
                        Text(
                            "${activeAnn.matchResults.size} Referenz-Sonogramme",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFEB3B)
                        )
                    }
                    if (annotations.isNotEmpty()) {
                        TextButton(
                            onClick = onMesswerteNeu,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.height(24.dp)
                        ) {
                            Text("Messwerte neu berechnen", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Bulk-Toolbar (U3): nur sichtbar wenn Annotationen selektiert
            if (selectedAnnotationIds.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${selectedAnnotationIds.size} ausgewählt",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row {
                            IconButton(onClick = onSelectAll, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.SelectAll, "Alle", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onDeleteSelected, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, "Löschen", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onExportReport, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Description, "Report", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onClearSelection, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, "Abbrechen", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            if (annotations.isNotEmpty() && displayAnnotations.isEmpty()) {
                Text(
                    "Keine Erkennung passt zum Filter",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.padding(16.dp)
                )
            }
            if (annotations.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "BirdNET Scan starten oder Region markieren",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (group in groups) {
                        val isExpanded = expandedGroups[group.speciesKey] ?: (groups.size <= 3)

                        // Gruppen-Header
                        item(key = "header_${group.speciesKey}") {
                            GroupHeader(
                                group = group,
                                isExpanded = isExpanded,
                                speciesLanguage = speciesLanguage,
                                showScientificNames = showScientificNames,
                                onClick = {
                                    expandedGroups[group.speciesKey] = !isExpanded
                                }
                            )
                        }

                        // Einzelne Events (wenn aufgeklappt)
                        if (isExpanded) {
                            items(group.events, key = { it.id }) { annotation ->
                                AnnotationItem(
                                    annotation = annotation,
                                    isActive = annotation.id == activeAnnotationId,
                                    isEditing = annotation.id == editingLabelId,
                                    isSelected = annotation.id in selectedAnnotationIds,
                                    isOverlapping = annotation.id in overlappingIds,
                                    speciesLocale = locale,
                                    onClick = { isCtrl, isShift ->
                                        when {
                                            isCtrl -> onToggleSelection(annotation.id)
                                            isShift -> onShiftClick(annotation.id)
                                            else -> {
                                                onClearSelection()
                                                onSelect(annotation.id)
                                                onZoomToEvent?.invoke(annotation)
                                            }
                                        }
                                    },
                                    onDelete = { onDelete(annotation.id) },
                                    onUpdateLabel = { label -> onUpdateLabel(annotation.id, label) },
                                    onStartEdit = { onStartEdit(annotation.id) },
                                    onStopEdit = onStopEdit,
                                    onToggleSelection = { onToggleSelection(annotation.id) },
                                    onMemo = onMemo?.let { f -> { f(annotation) } },
                                    memoSpielt = memoSpielt(annotation)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Gruppen-Header: Art-Name + Anzahl + Konfidenz + Unterart-Warnung */
@Composable
private fun GroupHeader(
    group: SpeciesGroup,
    isExpanded: Boolean,
    speciesLanguage: SpeciesTranslations.Language,
    showScientificNames: Boolean,
    onClick: () -> Unit
) {
    val color = Color(ANNOTATION_COLORS[group.colorIndex % ANNOTATION_COLORS.size])

    // Art-Name: SpeciesRegistry (192 Taxa) zuerst, dann SpeciesTranslations als Fallback
    val sciName = group.speciesKey.substringBefore("_").trim()
    val locale = when (speciesLanguage) {
        SpeciesTranslations.Language.DE -> "de"
        SpeciesTranslations.Language.EN -> "en"
        SpeciesTranslations.Language.SCIENTIFIC -> "scientific"
    }
    val registryName = if (sciName.contains(" ")) SpeciesRegistry.getDisplayName(sciName, locale) else null
    val hasRegistryName = registryName != null &&
        registryName != sciName.replace('_', ' ') &&
        registryName != sciName
    val displayName = if (hasRegistryName) {
        if (showScientificNames) "$registryName ($sciName)" else registryName!!
    } else {
        SpeciesTranslations.translate(group.speciesKey, speciesLanguage, showScientificNames)
    }

    val englishName = group.speciesKey.substringAfter("_").trim()
    val hasSubspecies = SpeciesTranslations.hasSubspeciesComplex(englishName)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        shape = MaterialTheme.shapes.small
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Farbpunkt
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(color)
                )

                // Art-Name
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        displayName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2
                    )
                }

                // Anzahl + Konfidenz
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "${group.events.size}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${(group.maxConfidence * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (group.maxConfidence > 0.7f) Color(0xFF4CAF50)
                        else if (group.maxConfidence > 0.3f) Color(0xFFFFA000)
                        else Color(0xFFE53935)
                    )
                }

                // Verifizierungs-Status
                val verifiedCount = group.events.count { it.verified }
                val totalCount = group.events.size
                if (verifiedCount > 0) {
                    Text(
                        "$verifiedCount/$totalCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF4CAF50)
                    )
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = Color(0xFF4CAF50)
                    )
                }

                // Auf-/Zuklappen
                Icon(
                    if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Unterart-Warnung: nur bei taxonomisch schwierigen Komplexen
            // UND nur wenn die Art mit genuegend Konfidenz erkannt wurde
            if (hasSubspecies && group.maxConfidence > 0.3f) {
                val subspecies = SpeciesTranslations.getSubspeciesInfo(englishName)
                Surface(
                    modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = Color(0xFFFFF3E0)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "\u26A0",
                            fontSize = 12.sp
                        )
                        Text(
                            "Unterart prüfen: ${subspecies?.joinToString(", ") { it.germanName } ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFE65100),
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnotationItem(
    annotation: Annotation,
    isActive: Boolean,
    isEditing: Boolean,
    isSelected: Boolean = false,
    isOverlapping: Boolean = false,
    speciesLocale: String = "de",
    onClick: (isCtrl: Boolean, isShift: Boolean) -> Unit,
    onDelete: () -> Unit,
    onUpdateLabel: (String) -> Unit,
    onStartEdit: () -> Unit,
    onStopEdit: () -> Unit,
    onToggleSelection: () -> Unit = {},
    /** Sprach-Memo abspielen/stoppen; null = kein Knopf */
    onMemo: (() -> Unit)? = null,
    memoSpielt: Boolean = false
) {
    val color = Color(ANNOTATION_COLORS[annotation.colorIndex % ANNOTATION_COLORS.size])
    val bgColor = if (isActive) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)  // Eingerueckt unter Gruppen-Header
            .alpha(if (annotation.rejected) 0.35f else 1f)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { onStartEdit() },
                    onTap = { onClick(false, false) }
                )
            },
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = if (isActive) {
            androidx.compose.foundation.BorderStroke(2.dp, color)
        } else null
    ) {
        Row(
            modifier = Modifier.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Checkbox (U3)
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelection() },
                modifier = Modifier.size(20.dp)
            )

            // Farbstrich
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(32.dp)
                    .background(color, MaterialTheme.shapes.extraSmall)
            )

            Column(modifier = Modifier.weight(1f)) {
                // Zeitbereich + Ueberlappungs-Indikator
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${formatTime(annotation.startTimeSec)} - ${formatTime(annotation.endTimeSec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isOverlapping) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "\u26A0",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFA000)
                        )
                    }
                }
                // Frequenzbereich
                Text(
                    "${"%.1f".format(annotation.lowFreqHz / 1000f)} - ${"%.1f".format(annotation.highFreqHz / 1000f)} kHz",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
                // Akustische Messwerte (nur wenn berechnet)
                if (annotation.metrics.isComputed) {
                    val m = annotation.metrics
                    Text(
                        buildString {
                            append("Peak ${"%.1f".format(m.peakFreqHz / 1000f)} kHz")
                            append("  BW ${"%.1f".format(m.bandwidth3dbHz / 1000f)} kHz")
                            if (m.snrDb > 0f) append("  SNR ${"%.1f".format(m.snrDb)} dB")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
                    )
                }
                // Ortung aus einer Sitta-Tabelle (Tier, Kurs, Entfernung, Pegel, Kanal)
                val ortungsZeile = annotation.ortung?.anzeigeZeile().orEmpty()
                if (ortungsZeile.isNotEmpty()) {
                    Text(
                        ortungsZeile,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
                    )
                }
                // Zusatzangaben aus einer PIROL-Tabelle (Uhrzeit, Position, Fensterzahl)
                val zusatzZeile = annotation.zusatzZeile()
                if (zusatzZeile.isNotEmpty()) {
                    Text(
                        zusatzZeile,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
                    )
                }
                // Konfidenz
                val conf = extractConfidence(annotation.label)
                if (conf > 0f) {
                    Text(
                        "${(conf * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (conf > 0.7f) Color(0xFF4CAF50)
                        else if (conf > 0.3f) Color(0xFFFFA000)
                        else Color(0xFFE53935)
                    )
                }
                // Verifiziert-Icon
                if (annotation.verified) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "Verifiziert",
                            modifier = Modifier.size(12.dp),
                            tint = Color(0xFF4CAF50)
                        )
                        Text(
                            "verifiziert",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF4CAF50)
                        )
                    }
                }
                // Label anzeigen (Name der Markierung)
                if (isEditing) {
                    EditableLabel(
                        initialText = annotation.label,
                        onConfirm = onUpdateLabel,
                        onCancel = onStopEdit,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    val labelText = if (annotation.label.isNotBlank()) {
                        val sciName = annotation.candidates.firstOrNull()?.scientificName
                        if (sciName != null && sciName.contains(" ")) {
                            val translated = SpeciesRegistry.getDisplayName(sciName, speciesLocale)
                            val conf = extractConfidence(annotation.label)
                            if (conf > 0f) "$translated (${(conf * 100).toInt()}%)" else translated
                        } else {
                            annotation.label
                        }
                    } else {
                        "Ohne Label"
                    }
                    Text(
                        labelText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Sprach-Memo (PIROL): abspielen / stoppen
            if (onMemo != null && annotation.zusatz["Memo"]?.isNotBlank() == true) {
                IconButton(
                    onClick = onMemo,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        if (memoSpielt) Icons.Default.Stop else Icons.Default.RecordVoiceOver,
                        contentDescription = if (memoSpielt) "Sprach-Memo stoppen" else "Sprach-Memo abspielen",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Loeschen
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(20.dp)
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Löschen",
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                )
            }
        }
    }
}

@Composable
private fun EditableLabel(
    initialText: String,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf(initialText) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    BasicTextField(
        value = text,
        onValueChange = { text = it },
        modifier = modifier
            .focusRequester(focusRequester)
            .textEingabe()
            .onKeyEvent { event ->
                when {
                    event.type == KeyEventType.KeyUp && event.key == Key.Enter -> {
                        onConfirm(text)
                        true
                    }
                    event.type == KeyEventType.KeyUp && event.key == Key.Escape -> {
                        onCancel()
                        true
                    }
                    else -> false
                }
            },
        textStyle = TextStyle(
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        singleLine = true,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.shapes.extraSmall
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                if (text.isEmpty()) {
                    Text(
                        "Label eingeben...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    )
                }
                innerTextField()
            }
        }
    )
}

// ═══ Hilfs-Datenklassen und -Funktionen ═══

private data class SpeciesGroup(
    val speciesKey: String,       // BirdNET Label ohne Konfidenz (z.B. "Fringilla coelebs_Common Chaffinch")
    val events: List<Annotation>,
    val maxConfidence: Float,
    val colorIndex: Int
)

/**
 * IDs aller Annotationen, die zeitlich mit einer anderen ueberlappen (Beginn der einen vor dem Ende
 * der anderen). Ein Durchlauf nach Beginn sortiert: ueberlappt mit einer frueheren, wenn der Beginn vor
 * dem groessten bisherigen Ende liegt; mit einer spaeteren, wenn der naechste Beginn vor dem eigenen
 * Ende liegt. Gleiches Ergebnis wie der paarweise Vergleich, aber ohne innere Schleife (gemessen:
 * 20'000 stark ueberlappende Ortungen 79 ms paarweise).
 */
internal fun ueberlappendeIds(annotationen: List<Annotation>): Set<String> {
    val sortiert = annotationen.sortedBy { it.startTimeSec }
    val ids = HashSet<String>()
    var maxEnde = Float.NEGATIVE_INFINITY
    for (i in sortiert.indices) {
        val a = sortiert[i]
        val mitFrueherer = a.startTimeSec < maxEnde
        val mitSpaeterer = i + 1 < sortiert.size && sortiert[i + 1].startTimeSec < a.endTimeSec
        if (mitFrueherer || mitSpaeterer) ids += a.id
        if (a.endTimeSec > maxEnde) maxEnde = a.endTimeSec
    }
    return ids
}

// Einmal angelegt: je Aufruf neu gebaut kostete das bei 20'000 Eintraegen ueber 50 ms je Listenaenderung
internal val PROZENT_AM_ENDE = Regex("\\s*\\(\\d+%\\)\\s*$")
private val PROZENT = Regex("\\((\\d+)%\\)")

/** Extrahiert den Art-Key aus einem Annotation-Label (ohne Konfidenz-Prozent).
 *  Manuelle Markierungen (Markierung_1 etc.) werden unter "Manuelle Markierungen" gruppiert. */
internal fun extractSpeciesKey(label: String): String {
    val cleaned = label.replace(PROZENT_AM_ENDE, "").trim()
    // Manuelle Markierungen zusammenfassen
    if (cleaned.startsWith("Markierung") || cleaned.startsWith("Zoom-Bereich")) {
        return "Manuelle Markierungen"
    }
    return cleaned
}

/** Extrahiert die Konfidenz (0..1) aus einem Label wie "Art (96%)" */
internal fun extractConfidence(label: String): Float {
    val match = PROZENT.find(label) ?: return 0f
    return match.groupValues[1].toFloatOrNull()?.div(100f) ?: 0f
}

private fun formatTime(seconds: Float): String {
    val totalSec = seconds.toInt()
    val m = totalSec / 60
    val s = totalSec % 60
    // Millisekunden-Praezision (3 Dezimalstellen) fuer wissenschaftliche Genauigkeit
    val millis = ((seconds - totalSec) * 1000).toInt().coerceIn(0, 999)
    val fracStr = millis.toString().padStart(3, '0')
    return if (m > 0) "$m:${s.toString().padStart(2, '0')}.$fracStr"
    else "${s}.${fracStr}s"
}
