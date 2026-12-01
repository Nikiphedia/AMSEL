package ch.etasystems.amsel.ui.settings

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Nightlife
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.spectrogram.FftSize
import ch.etasystems.amsel.core.spectrogram.HopFraction
import ch.etasystems.amsel.core.spectrogram.WindowFunction
import ch.etasystems.amsel.data.ComparisonAlgorithm

/** Preset-Definition fuer Analyse-Einstellungen */
private data class AnalysePreset(
    val name: String,
    val algorithm: ComparisonAlgorithm,
    val birdnetMinConf: Float,
    val eventPrerollSec: Float,
    val eventPostrollSec: Float,
    val sliceLengthMin: Float,
    val sliceOverlapSec: Float
)

private val ANALYSE_PRESETS = listOf(
    AnalysePreset("Vögel", ComparisonAlgorithm.BIRDNET_V3, 0.25f, 1.0f, 0.5f, 3.0f, 0f),
    AnalysePreset("Fledermäuse", ComparisonAlgorithm.ONNX_EFFICIENTNET, 0.15f, 0.2f, 0.2f, 1.0f, 5f),
)

/** Anleitung fuer die GPU-Option. AMSEL liefert CUDA und cuDNN nicht mit: die Installation von NVIDIA bleibt aktualisierbar. */
private val GPU_ANLEITUNG = """
Nur NVIDIA-Grafikkarten (CUDA). AMD und Intel rechnen auf dem Prozessor.

1. NVIDIA-Treiber aktuell halten (NVIDIA App).
2. CUDA Toolkit 13 installieren: developer.nvidia.com/cuda-downloads. Der Installer setzt CUDA_PATH.
3. cuDNN 9 für CUDA 13 installieren: developer.nvidia.com/cudnn (Windows, x86_64, Installer).
4. Feld oben leer lassen: AMSEL sucht cuDNN unter C:\Program Files\NVIDIA\CUDNN und nimmt die neueste Version, auch nach einem Update.
   cuDNN anderswo (z.B. aus dem ZIP-Archiv): den Ordner mit cudnn64_9.dll eintragen.
5. "GPU prüfen" klicken. Steht dort "GPU (CUDA)", rechnet der nächste Scan auf der Grafikkarte.

Fehlt etwas oder passt die Version nicht, rechnet AMSEL wie bisher auf dem Prozessor und nennt hier den Grund.
""".trimIndent()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabAnalyse(
    selectedAlgorithm: ComparisonAlgorithm,
    onAlgorithmChanged: (ComparisonAlgorithm) -> Unit,
    onnxAvailable: Boolean = false,
    embeddingModelAvailable: Boolean = false,
    birdnetAvailable: Boolean = false,
    birdnetV3Available: Boolean = false,
    confText: String,
    onConfChanged: (String) -> Unit,
    prerollStr: String,
    onPrerollChanged: (String) -> Unit,
    postrollStr: String,
    onPostrollChanged: (String) -> Unit,
    minDisplayStr: String,
    onMinDisplayChanged: (String) -> Unit,
    minExportStr: String,
    onMinExportChanged: (String) -> Unit,
    shortFileStartPct: Float,
    onShortFileStartChanged: (Float) -> Unit,
    birdnetUseFiltered: Boolean = true,
    onBirdnetUseFilteredChanged: (Boolean) -> Unit = {},
    birdnetSkipSilence: Boolean = false,
    onBirdnetSkipSilenceChanged: (Boolean) -> Unit = {},
    scanSchrittSek: Float = 0f,
    onScanSchrittChanged: (Float) -> Unit = {},
    erkennungsVorfilter: Boolean = true,
    onErkennungsVorfilterChanged: (Boolean) -> Unit = {},
    gpuInferenz: Boolean = false,
    onGpuInferenzChanged: (Boolean) -> Unit = {},
    gpuOrdner: String = "",
    onGpuOrdnerChanged: (String) -> Unit = {},
    gpuZustand: String = "CPU",
    gpuPrueftGerade: Boolean = false,
    onGpuPruefen: () -> Unit = {},
    scanImHintergrund: Boolean = false,
    onScanImHintergrundChanged: (Boolean) -> Unit = {},
    mehrkanalAlle: Boolean = false,
    onMehrkanalAlleChanged: (Boolean) -> Unit = {},
    mehrkanalMindestens: Int = 2,
    onMehrkanalMindestensChanged: (Int) -> Unit = {},
    importKanal: Int = 0,
    onImportKanalChanged: (Int) -> Unit = {},
    sliceLengthMin: Float = 10f,
    onSliceLengthChanged: (Float) -> Unit = {},
    sliceOverlapSec: Float = 5f,
    onSliceOverlapChanged: (Float) -> Unit = {},
    soloPrerollStr: String = "5",
    onSoloPrerollChanged: (String) -> Unit = {},
    soloPostrollStr: String = "5",
    onSoloPostrollChanged: (String) -> Unit = {},
    onOpenModelManager: () -> Unit = {},
    specWindowType: WindowFunction = WindowFunction.HANN,
    onWindowTypeChanged: (WindowFunction) -> Unit = {},
    specFftSize: FftSize = FftSize.FFT_4096,
    onFftSizeChanged: (FftSize) -> Unit = {},
    specHopFraction: HopFraction = HopFraction.HOP_1_8,
    onHopFractionChanged: (HopFraction) -> Unit = {}
) {
    // === ANALYSE-PRESETS (prominent, ganz oben) ===
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ANALYSE_PRESETS.forEach { preset ->
            ElevatedCard(
                onClick = {
                    onAlgorithmChanged(preset.algorithm)
                    onConfChanged("%.2f".format(preset.birdnetMinConf))
                    onPrerollChanged("%.0f".format(preset.eventPrerollSec))
                    onPostrollChanged("%.0f".format(preset.eventPostrollSec))
                    onSliceLengthChanged(preset.sliceLengthMin)
                    onSliceOverlapChanged(preset.sliceOverlapSec)
                },
                modifier = Modifier.weight(1f)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        if (preset.name == "Vögel") Icons.Default.Air else Icons.Default.Nightlife,
                        contentDescription = preset.name,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(preset.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${preset.algorithm.name.replace('_', ' ')}, Konf. ${(preset.birdnetMinConf * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    // === KLASSIFIZIERUNG (Card) ===
    SectionCard(title = "Klassifizierung") {
        OutlinedTextField(
            value = confText,
            onValueChange = onConfChanged,
            label = { Text("Min. Konfidenz (0.01 - 0.5)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            supportingText = { Text("0.1 = 10% (empfohlen), 0.25 = strenger") }
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = birdnetUseFiltered,
                onCheckedChange = { onBirdnetUseFilteredChanged(it) }
            )
            Column {
                Text("Bearbeitetes Material analysieren", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Filter + Volume Envelope werden vor BirdNET-Analyse angewendet. Verbessert Erkennung bei verrauschtem Material.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = birdnetSkipSilence,
                onCheckedChange = { onBirdnetSkipSilenceChanged(it) }
            )
            Column {
                Text("Stille Abschnitte überspringen", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Abschnitte unter -50 dBFS werden nicht analysiert. Spart Zeit, verwirft aber leise Feldaufnahmen ganz. Empfohlen: aus.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = erkennungsVorfilter,
                onCheckedChange = { onErkennungsVorfilterChanged(it) }
            )
            Column {
                Text("Standard-Vorfilter wie PIROL", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Hochpass 200 Hz gegen Wind und Trittschall, danach jedes Fenster auf gleichen Pegel. " +
                        "Wirkt nur auf die Kopie für das Modell, nicht auf Anzeige, Wiedergabe oder Export. Empfohlen: an.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Schrittweite: wie Merlin und PIROL ein Fenster alle x Sekunden statt Fenster an Fenster
        Text("Neues Fenster alle", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((wert, text) in listOf(0f to "Fensterlänge", 2f to "2 s", 1.5f to "1,5 s", 1f to "1 s")) {
                FilterChip(
                    selected = scanSchrittSek == wert,
                    onClick = { onScanSchrittChanged(wert) },
                    label = { Text(text) }
                )
            }
        }
        Text(
            "Die Fenster sind 3 s (BirdNET) bzw. 5 s (Perch) lang. Mit kürzerem Schritt überlappen sie: " +
                "ein Ruf an der Fenstergrenze wird ganz erfasst. Überlappende Treffer derselben Art werden " +
                "zu einer Erkennung zusammengefasst (höchste Konfidenz). Rechenzeit: 3 s Fenster mit 1 s Schritt = 3x.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = gpuInferenz,
                onCheckedChange = { onGpuInferenzChanged(it) }
            )
            Column {
                Text("Auf der Grafikkarte rechnen (NVIDIA, CUDA)", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Etwa 4x schneller und weniger Prozessorlast. Braucht CUDA 13 und cuDNN 9. " +
                        "Fehlt etwas, rechnet AMSEL wie bisher auf dem Prozessor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (gpuInferenz) {
            val ordnerScope = rememberCoroutineScope()
            var ordnerDialogOffen by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = gpuOrdner,
                    onValueChange = onGpuOrdnerChanged,
                    label = { Text("Ordner mit cudnn64_9.dll (leer = automatisch suchen)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedButton(enabled = !ordnerDialogOffen, onClick = {
                    ordnerDialogOffen = true
                    ordnerScope.launch {
                        try {
                            ch.etasystems.amsel.ui.compare.Dateidialog.ordner(
                                "Ordner mit cudnn64_9.dll", gpuOrdner.trim().trim('"').takeIf { it.isNotBlank() }?.let { java.io.File(it) }
                            )?.let { onGpuOrdnerChanged(it.absolutePath) }
                        } finally {
                            ordnerDialogOffen = false
                        }
                    }
                }) { Text("Wählen...") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onGpuPruefen, enabled = !gpuPrueftGerade) {
                    Text(if (gpuPrueftGerade) "Prüfe..." else "GPU prüfen")
                }
                Text(
                    "Rechnet auf: $gpuZustand",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ExpandableSection(title = "Anleitung: Grafikkarte einbinden") {
                Text(
                    GPU_ANLEITUNG,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = scanImHintergrund,
                onCheckedChange = { onScanImHintergrundChanged(it) }
            )
            Column {
                Text("Scan im Hintergrund", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Artenerkennung auf dem Prozessor mit halb so vielen Threads und tieferer Priorität: " +
                        "der Rechner bleibt für anderes bedienbar. Ohne andere Last dauert der Scan bis etwa doppelt so lange (halbe Threads); " +
                        "rechnet ein anderes Programm mit voller Last, wartet der Scan fast ganz (gemessen 9x langsamer). " +
                        "Wirkt ab dem nächsten Abschnitt, auch während eines laufenden Scans. Auf der Grafikkarte ohne Wirkung.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = mehrkanalAlle,
                onCheckedChange = { onMehrkanalAlleChanged(it) }
            )
            Column {
                Text("Mehrkanal-Aufnahmen: alle Kanäle klassifizieren", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Jeder Kanal wird einzeln erkannt, gestörte Kanäle ausgelassen. Dauert so viel länger, " +
                        "wie die Aufnahme Kanäle hat (Grafikkarte empfohlen).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (mehrkanalAlle) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Art gilt als erkannt ab", style = MaterialTheme.typography.bodySmall)
                for (n in 1..4) {
                    FilterChip(
                        selected = mehrkanalMindestens == n,
                        onClick = { onMehrkanalMindestensChanged(n) },
                        label = { Text(if (n == 1) "1 Kanal" else "$n Kanälen") }
                    )
                }
            }
            Text(
                "1 = bester Kanal zählt (mehr Treffer, aber auch mehr Fehlarten). 2 = mindestens zwei Kanäle " +
                    "im selben 3-s-Fenster (filtert Einzeltreffer, verliert sehr leise Rufe). " +
                    "Gemessen an Sitta (4 Kanäle, Schwelle 0.5): lautester Kanal 10 Arten, 1 Kanal 23, ab 2 Kanälen 8.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedButton(onClick = onOpenModelManager) {
            Text("Modelle verwalten...")
        }
    }

    Spacer(Modifier.height(12.dp))

    // === WIEDERGABE (Card) ===
    SectionCard(title = "Event-Klick Vor-/Nachlauf") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = prerollStr,
                onValueChange = { onPrerollChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Vorlauf") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = postrollStr,
                onValueChange = { onPostrollChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Nachlauf") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            "Zoom-Bereich bei Klick auf Event in der Seitenleiste.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
    }

    Spacer(Modifier.height(12.dp))

    SectionCard(title = "Solo-Modus Vor-/Nachlauf") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = soloPrerollStr,
                onValueChange = { onSoloPrerollChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Vorlauf") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = soloPostrollStr,
                onValueChange = { onSoloPostrollChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Nachlauf") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            "Zoom-Bereich im Solo-Modus (Tab-Navigation zwischen Chunks).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
    }

    Spacer(Modifier.height(12.dp))

    // === SPEKTROGRAMM-PARAMETER ===
    SectionCard(title = "Spektrogramm-Parameter") {
        Text("Fenster-Funktion", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WindowFunction.entries.forEach { wf ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    RadioButton(
                        selected = specWindowType == wf,
                        onClick = { onWindowTypeChanged(wf) }
                    )
                    Text(
                        wf.name.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        val fftOptionen = listOf(
            FftSize.FFT_1024 to "1024",
            FftSize.FFT_2048 to "2048",
            FftSize.FFT_4096 to "4096 — Standard",
            FftSize.FFT_8192 to "8192"
        )
        var fftExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = fftExpanded,
            onExpandedChange = { fftExpanded = it }
        ) {
            OutlinedTextField(
                value = fftOptionen.first { it.first == specFftSize }.second,
                onValueChange = {},
                readOnly = true,
                label = { Text("FFT-Grösse") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fftExpanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = fftExpanded,
                onDismissRequest = { fftExpanded = false }
            ) {
                fftOptionen.forEach { (groesse, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = { onFftSizeChanged(groesse); fftExpanded = false }
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        val hopOptionen = listOf(
            HopFraction.HOP_1_32 to "1/32 — sehr fein",
            HopFraction.HOP_1_16 to "1/16",
            HopFraction.HOP_1_8 to "1/8 — Standard",
            HopFraction.HOP_1_4 to "1/4",
            HopFraction.HOP_1_2 to "1/2 — schnell"
        )
        var hopExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = hopExpanded,
            onExpandedChange = { hopExpanded = it }
        ) {
            OutlinedTextField(
                value = hopOptionen.first { it.first == specHopFraction }.second,
                onValueChange = {},
                readOnly = true,
                label = { Text("Hop-Grösse") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = hopExpanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = hopExpanded,
                onDismissRequest = { hopExpanded = false }
            ) {
                hopOptionen.forEach { (fraktion, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = { onHopFractionChanged(fraktion); hopExpanded = false }
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            "Grössere FFT = bessere Frequenz-Auflösung, schlechtere Zeit-Auflösung. " +
            "Blackman-Fenster unterdrückt Nebenkeulen stärker als Hann (nützlich bei Nebengeräuschen).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Spacer(Modifier.height(12.dp))

    // === ERWEITERT (Collapsible) ===
    ExpandableSection(title = "Erweitert") {
        Text(
            "Slice-Länge: ${sliceLengthMin.toInt()} min",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = sliceLengthMin,
            onValueChange = onSliceLengthChanged,
            valueRange = 1f..30f,
            steps = 28,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            "Slice-Überlappung: ${sliceOverlapSec.toInt()} sec",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = sliceOverlapSec,
            onValueChange = onSliceOverlapChanged,
            valueRange = 0f..30f,
            steps = 29,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Lange Dateien werden in Slices aufgeteilt. BirdNET und Filter arbeiten slice-weise. Überlappung verhindert verpasste Detektionen an Slice-Grenzen.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        Text("Mehrkanal-Aufnahmen", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        val kanalOptionen = listOf(
            0 to "Automatisch — ab 3 Kanälen der lauteste, sonst Mittelwert",
            -2 to "Lautester Kanal",
            -1 to "Mittelwert aller Kanäle"
        ) + (1..8).map { it to "Kanal $it" }
        var kanalExpanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = kanalExpanded,
            onExpandedChange = { kanalExpanded = it }
        ) {
            OutlinedTextField(
                value = kanalOptionen.firstOrNull { it.first == importKanal }?.second ?: "Kanal $importKanal",
                onValueChange = {},
                readOnly = true,
                label = { Text("Kanal beim Import") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = kanalExpanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = kanalExpanded,
                onDismissRequest = { kanalExpanded = false }
            ) {
                kanalOptionen.forEach { (wert, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = { onImportKanalChanged(wert); kanalExpanded = false }
                    )
                }
            }
        }
        Text(
            "Gilt beim nächsten Laden einer Datei. Der Mittelwert räumlich getrennter Mikrofone löscht Frequenzen aus.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(8.dp))

        Text("Kurze Aufnahmen", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = minDisplayStr,
                onValueChange = { onMinDisplayChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Mindest-Anzeige") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = minExportStr,
                onValueChange = { onMinExportChanged(it.filter { c -> c.isDigit() || c == '.' }) },
                label = { Text("Mindest-Export") },
                suffix = { Text("sec") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            "Dateien kürzer als diese Dauer werden auf die Mindestlänge gestreckt (mit Stille aufgefüllt).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )

        Text(
            "Datei-Startposition: ${(shortFileStartPct * 100).toInt()}%",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = shortFileStartPct,
            onValueChange = onShortFileStartChanged,
            valueRange = 0f..1f,
            steps = 9,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Wo die Aufnahme im Zeitfenster beginnt (0% = ganz links, 50% = zentriert).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
    }
}
