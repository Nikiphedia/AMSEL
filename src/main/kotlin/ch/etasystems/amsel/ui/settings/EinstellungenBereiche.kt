package ch.etasystems.amsel.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.core.spectrogram.FftSize
import ch.etasystems.amsel.core.spectrogram.HopFraction
import ch.etasystems.amsel.core.spectrogram.WindowFunction
import ch.etasystems.amsel.data.ComparisonAlgorithm
import ch.etasystems.amsel.data.RegionSetRegistry
import kotlinx.coroutines.launch
import java.io.File

// ====================================================================
// Bausteine
// ====================================================================

/** Ein-/Aus-Schalter mit Titel und Erklaerung; die ganze Zeile ist anklickbar. */
@Composable
internal fun Schalter(titel: String, text: String?, an: Boolean, onAendern: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.bodyMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = an, onCheckedChange = onAendern)
    }
}

/** Kleiner Erklaertext unter einer Einstellung. */
@Composable
internal fun Hinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Zahlenfeld mit Einheit; Punkt oder Komma erlaubt. */
@Composable
internal fun ZahlFeld(wert: String, onAendern: (String) -> Unit, titel: String, einheit: String?, modifier: Modifier = Modifier, negativ: Boolean = false) {
    OutlinedTextField(
        value = wert,
        onValueChange = { onAendern(nurZahl(it, negativ)) },
        label = { Text(titel) },
        suffix = einheit?.let { e -> { Text(e) } },
        singleLine = true,
        isError = wert.isNotBlank() && leseZahl(wert) == null,
        modifier = modifier
    )
}

/** Auswahl als Klappliste. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Auswahl(titel: String, wert: T, optionen: List<Pair<T, String>>, onAendern: (T) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var offen by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = offen, onExpandedChange = { offen = it }, modifier = modifier) {
        OutlinedTextField(
            value = optionen.firstOrNull { it.first == wert }?.second ?: wert.toString(),
            onValueChange = {},
            readOnly = true,
            label = { Text(titel) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = offen) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            optionen.forEach { (w, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onAendern(w); offen = false })
            }
        }
    }
}

/** Reihe von Chips, genau einer gewaehlt. */
@Composable
internal fun <T> ChipWahl(wert: T, optionen: List<Pair<T, String>>, onAendern: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        optionen.forEach { (w, text) ->
            FilterChip(selected = wert == w, onClick = { onAendern(w) }, label = { Text(text) })
        }
    }
}

// ====================================================================
// Allgemein
// ====================================================================

@Composable
internal fun BereichAllgemein(e: EinstellungenEntwurf) {
    SectionCard("Standort") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(e.ortName, { e.ortName = it }, label = { Text("Ort") }, singleLine = true, modifier = Modifier.weight(1f))
            ZahlFeld(e.breite, { e.breite = it }, "Breite", "°", Modifier.width(130.dp), negativ = true)
            ZahlFeld(e.laenge, { e.laenge = it }, "Länge", "°", Modifier.width(130.dp), negativ = true)
        }
        Hinweis("Vorgabe für neue Projekte und für Bild-Exporte. BirdNET V2.4 (Python) filtert damit die Arten; " +
            "die ONNX-Modelle filtern über das Artenset (Bereich Erkennung).")
    }
    SectionCard("Artennamen") {
        ChipWahl(e.sprache, listOf("DE" to "Deutsch", "EN" to "English", "SCIENTIFIC" to "Wissenschaftlich"), { e.sprache = it })
        Schalter("Wissenschaftlichen Namen zusätzlich zeigen", null, e.wissNamen) { e.wissNamen = it }
    }
    SectionCard("Angaben in Exporten") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(e.bearbeiter, { e.bearbeiter = it }, label = { Text("Bearbeiter") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(e.geraet, { e.geraet = it }, label = { Text("Aufnahmegerät") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Hinweis("Steht in den Metadaten exportierter Bilder (AMSEL:Operator, AMSEL:Device).")
    }
}

// ====================================================================
// Erkennung
// ====================================================================

@Composable
internal fun BereichErkennung(e: EinstellungenEntwurf, aktivesModell: String, onModelleVerwalten: () -> Unit) {
    SectionCard("Modell") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(aktivesModell.ifBlank { "keines gewählt" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Hinweis("Vor jedem Scan lässt sich das Modell auch einzeln wählen.")
            }
            OutlinedButton(onClick = onModelleVerwalten) { Text("Modelle verwalten...") }
        }
    }
    SectionCard("Schwelle und Artenfilter") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mindest-Konfidenz", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("${Math.round(e.minKonfidenz * 100)} %", style = MaterialTheme.typography.titleSmall)
        }
        Slider(value = e.minKonfidenz, onValueChange = { e.minKonfidenz = Math.round(it * 100) / 100f }, valueRange = 0.01f..0.9f)
        Hinweis("Treffer darunter werden verworfen. 10 % findet viel (auch Fehlarten), 25-50 % ist strenger. Modellprofile können eine höhere Schwelle vorgeben.")
        val sets = remember { RegionSetRegistry.loadSets() }
        val optionen = sets.map { it.id to (it.nameDe + if (it.species.isNotEmpty()) " (${it.species.size} Arten)" else "") }
        // Gewaehltes Set nicht in der Liste (umbenannt, Liste fehlt): mit Namen zeigen, sonst die Kennung
        val fehlt = if (optionen.none { it.first == e.artenset })
            listOf(e.artenset to (RegionSetRegistry.getSet(e.artenset)?.nameDe ?: "${e.artenset} (nicht gefunden)")) else emptyList()
        Auswahl("Artenset", e.artenset, fehlt + optionen, { e.artenset = it })
        Hinweis("Nur Arten aus diesem Set werden als Erkennung angelegt. Eigene Listen: Analyse > Artenlisten bearbeiten.")
    }
    SectionCard("Fenster") {
        Text("Neues Fenster alle", style = MaterialTheme.typography.bodyMedium)
        ChipWahl(e.schrittSek, listOf(0f to "Fensterlänge", 2f to "2 s", 1.5f to "1,5 s", 1f to "1 s"), { e.schrittSek = it })
        Hinweis("Fenster: BirdNET 3 s, Perch 5 s. Kürzerer Schritt = Fenster überlappen, Rufe an der Grenze werden ganz erfasst; " +
            "überlappende Treffer derselben Art werden zusammengefasst. Rechenzeit: 3 s mit 1 s Schritt = dreifach.")
    }
    SectionCard("Vorbereitung des Audios") {
        Schalter("Standard-Vorfilter wie PIROL", "Hochpass 200 Hz, jedes Fenster auf gleichen Pegel. Nur für das Modell. Empfohlen: an.", e.vorfilter) { e.vorfilter = it }
        Schalter("Bearbeitetes Material analysieren", "Der Filter aus der Ansicht gilt auch für den Scan.", e.bearbeitetesMaterial) { e.bearbeitetesMaterial = it }
        Schalter("Lautstärke-Kurve in der Analyse anwenden", "Die Kurve für den Export wirkt auch auf das Audio für das Modell. Empfohlen: aus.", e.kurveInAnalyse) { e.kurveInAnalyse = it }
        Schalter("Stille Abschnitte überspringen", "Unter -50 dBFS wird nicht gerechnet. Spart Zeit, verliert leise Feldaufnahmen. Empfohlen: aus.", e.stilleUeberspringen) { e.stilleUeberspringen = it }
    }
    SectionCard("Mehrkanal-Aufnahmen") {
        Schalter("Alle Kanäle einzeln erkennen", "Gestörte Kanäle werden ausgelassen. Dauert so viel länger, wie die Aufnahme Kanäle hat.", e.mehrkanalAlle) { e.mehrkanalAlle = it }
        if (e.mehrkanalAlle) {
            Text("Art gilt als erkannt ab", style = MaterialTheme.typography.bodyMedium)
            ChipWahl(e.mehrkanalMindestens, (1..4).map { it to if (it == 1) "1 Kanal" else "$it Kanälen" }, { e.mehrkanalMindestens = it })
            Hinweis("1 = bester Kanal zählt (mehr Treffer und Fehlarten). 2 = mindestens zwei Kanäle im selben Fenster.")
        }
    }
    SectionCard("Rechner") {
        Schalter("Scan im Hintergrund", "Halb so viele Threads, tiefere Priorität: der Rechner bleibt bedienbar, der Scan dauert bis doppelt so lange. Auf der Grafikkarte ohne Wirkung.", e.imHintergrund) { e.imHintergrund = it }
        Hinweis("Viele Aufnahmen auf einmal: Analyse > Stapelverarbeitung (jede Aufnahme einzeln, mit Fortschritt).")
    }
}

// ====================================================================
// Grafikkarte
// ====================================================================

@Composable
internal fun BereichGrafikkarte(e: EinstellungenEntwurf, zustand: String, prueftGerade: Boolean, onPruefen: () -> Unit) {
    SectionCard("Rechnen auf der Grafikkarte") {
        Schalter("Auf der Grafikkarte rechnen (NVIDIA, CUDA)", "Etwa 4x schneller, weniger Prozessorlast. Fehlt etwas, rechnet AMSEL auf dem Prozessor.", e.gpu) { e.gpu = it }
        // Fassung ohne GPU-Paket (AMSEL-<version>-cpu.msi): Schalter wirkungslos, sagen warum
        val ohneGpuPaket = remember {
            try { ai.onnxruntime.OrtProvider.CUDA !in ai.onnxruntime.OrtEnvironment.getAvailableProviders() } catch (_: Throwable) { false }
        }
        if (ohneGpuPaket) {
            Hinweis("Diese Fassung von AMSEL enthält kein GPU-Paket und rechnet immer auf dem Prozessor. Für die Grafikkarte die Fassung ohne \"-cpu\" im Namen installieren.")
        }
        val scope = rememberCoroutineScope()
        var dialogOffen by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                e.gpuOrdner, { e.gpuOrdner = it }, enabled = e.gpu, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text("Ordner mit cudnn64_9.dll") }, placeholder = { Text("leer = automatisch suchen") }
            )
            OutlinedButton(enabled = e.gpu && !dialogOffen, onClick = {
                dialogOffen = true
                scope.launch {
                    try {
                        ch.etasystems.amsel.ui.compare.Dateidialog.ordner(
                            "Ordner mit cudnn64_9.dll", e.gpuOrdner.trim().trim('"').takeIf { it.isNotBlank() }?.let { File(it) }
                        )?.let { e.gpuOrdner = it.absolutePath }
                    } finally { dialogOffen = false }
                }
            }) { Text("Wählen...") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onPruefen, enabled = e.gpu && !prueftGerade) { Text(if (prueftGerade) "Prüfe..." else "GPU prüfen") }
            Text("Rechnet auf: $zustand", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    SectionCard("Einrichten") {
        Hinweis(
            "Nur NVIDIA-Grafikkarten. AMSEL liefert CUDA und cuDNN nicht mit, damit sie sich über NVIDIA aktualisieren lassen.\n\n" +
                "1. NVIDIA-Treiber aktuell halten (NVIDIA App).\n" +
                "2. CUDA Toolkit 13 installieren: developer.nvidia.com/cuda-downloads\n" +
                "3. cuDNN 9 für CUDA 13 installieren: developer.nvidia.com/cudnn (Windows, x86_64, Installer)\n" +
                "4. AMSEL neu starten, Schalter oben einschalten, Ordnerfeld leer lassen: AMSEL sucht cuDNN unter " +
                "C:\\Program Files\\NVIDIA\\CUDNN. Liegt es anderswo (ZIP-Archiv), den Ordner mit cudnn64_9.dll wählen.\n" +
                "5. \"GPU prüfen\": steht dort \"GPU (CUDA)\", rechnet der nächste Scan auf der Grafikkarte.\n\n" +
                "Ausführlich in der Bedienungsanleitung (F1), Kapitel 2."
        )
    }
}

// ====================================================================
// Sonogramm und Wiedergabe
// ====================================================================

@Composable
internal fun BereichSonogramm(e: EinstellungenEntwurf) {
    SectionCard("Spektrogramm") {
        Text("Fensterfunktion", style = MaterialTheme.typography.bodyMedium)
        ChipWahl(e.fenster, WindowFunction.entries.map { it to it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }, { e.fenster = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Auswahl("FFT-Grösse", e.fft, listOf(
                FftSize.FFT_1024 to "1024", FftSize.FFT_2048 to "2048", FftSize.FFT_4096 to "4096 (Standard)", FftSize.FFT_8192 to "8192"
            ), { e.fft = it }, Modifier.weight(1f))
            Auswahl("Schritt (Hop)", e.hop, listOf(
                HopFraction.HOP_1_32 to "1/32 (sehr fein)", HopFraction.HOP_1_16 to "1/16", HopFraction.HOP_1_8 to "1/8 (Standard)",
                HopFraction.HOP_1_4 to "1/4", HopFraction.HOP_1_2 to "1/2 (schnell)"
            ), { e.hop = it }, Modifier.weight(1f))
        }
        Hinweis("Grössere FFT: feinere Frequenz, gröbere Zeit. Blackman unterdrückt Nebenkeulen stärker als Hann.")
    }
    SectionCard("Lautstärke-Kurve") {
        Schalter("Kurve im Sonogramm zeigen", "Das Sonogramm zeigt die Wirkung der Kurve. Aus: Original; die Kurve wirkt dann nur im Audio-Export.", e.kurveImSonogramm) { e.kurveImSonogramm = it }
    }
    SectionCard("Zoom beim Anklicken") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ZahlFeld(e.vorlauf, { e.vorlauf = it }, "Erkennung: Vorlauf", "s", Modifier.weight(1f))
            ZahlFeld(e.nachlauf, { e.nachlauf = it }, "Nachlauf", "s", Modifier.weight(1f))
            ZahlFeld(e.soloVorlauf, { e.soloVorlauf = it }, "Solo: Vorlauf", "s", Modifier.weight(1f))
            ZahlFeld(e.soloNachlauf, { e.soloNachlauf = it }, "Nachlauf", "s", Modifier.weight(1f))
        }
        Hinweis("Wie viel vor und nach einer angeklickten Erkennung gezeigt wird; Solo gilt für die Ansicht \"Abschnitt in voller Breite\".")
    }
    SectionCard("Lange Aufnahmen") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Abschnittslänge", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("${e.abschnittMin.toInt()} min", style = MaterialTheme.typography.titleSmall)
        }
        Slider(e.abschnittMin, { e.abschnittMin = Math.round(it).toFloat() }, valueRange = 1f..30f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Überlappung", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("${e.abschnittUeberlappungSek.toInt()} s", style = MaterialTheme.typography.titleSmall)
        }
        Slider(e.abschnittUeberlappungSek, { e.abschnittUeberlappungSek = Math.round(it).toFloat() }, valueRange = 0f..30f)
        Hinweis("Lange Dateien werden in Abschnitte geteilt (Anzeige, Filter, Scan). Die Überlappung verhindert verpasste Rufe an den Grenzen. Gilt beim nächsten Laden.")
    }
    SectionCard("Mehrkanal-Aufnahmen beim Laden") {
        Auswahl("Kanal", e.importKanal, listOf(
            0 to "Automatisch (ab 3 Kanälen der lauteste, sonst Mittelwert)", -2 to "Lautester Kanal", -1 to "Mittelwert aller Kanäle"
        ) + (1..8).map { it to "Kanal $it" }, { e.importKanal = it })
        Hinweis("Der Mittelwert räumlich getrennter Mikrofone löscht Frequenzen aus. Gilt beim nächsten Laden.")
    }
    SectionCard("Kurze Aufnahmen") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ZahlFeld(e.minAnzeige, { e.minAnzeige = it }, "Mindestlänge Anzeige", "s", Modifier.weight(1f))
            ZahlFeld(e.minExport, { e.minExport = it }, "Mindestlänge Export", "s", Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lage der Aufnahme im Fenster", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("${Math.round(e.kurzStart * 100)} %", style = MaterialTheme.typography.titleSmall)
        }
        Slider(e.kurzStart, { e.kurzStart = Math.round(it * 10) / 10f }, valueRange = 0f..1f)
        Hinweis("Kürzere Dateien werden mit Stille auf die Mindestlänge gebracht; 0 % = Aufnahme links, 50 % = mittig.")
    }
}

// ====================================================================
// Referenzen (Xeno-Canto und Vergleich)
// ====================================================================

@Composable
internal fun BereichReferenzenKopf(e: EinstellungenEntwurf, efficientNetDa: Boolean) {
    SectionCard("Xeno-Canto") {
        var zeigen by remember { mutableStateOf(false) }
        OutlinedTextField(
            value = e.apiKey,
            onValueChange = { e.apiKey = it.trim() },
            label = { Text("API-Key") },
            singleLine = true,
            visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { zeigen = !zeigen }) {
                    Icon(if (zeigen) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (zeigen) "Verbergen" else "Zeigen")
                }
            },
            isError = e.apiKey.isNotBlank() && e.apiKey.length < 10,
            supportingText = { if (e.apiKey.isNotBlank() && e.apiKey.length < 10) Text("Key sieht zu kurz aus") },
            modifier = Modifier.fillMaxWidth()
        )
        Hinweis("Für Referenz-Sonogramme und Audio. Kostenlos: Konto auf xeno-canto.org/registration, Key unter xeno-canto.org/account.")
    }
    SectionCard("Vergleich mit Referenzen") {
        // BirdNET-Eintraege von frueher wirken wie die Embedding-Suche
        val wert = if (e.vergleich in EinstellungenEntwurf.VERGLEICHE) e.vergleich else ComparisonAlgorithm.EMBEDDING
        val optionen = listOf(
            ComparisonAlgorithm.MFCC_BASIC to "MFCC (schnell)",
            ComparisonAlgorithm.MFCC_DTW to "MFCC mit Zeitverzerrung (genauer, langsamer)",
            ComparisonAlgorithm.EMBEDDING to "Embedding-Suche (ähnlichste Aufnahmen)"
        ) + (if (efficientNetDa) listOf(ComparisonAlgorithm.ONNX_EFFICIENTNET to "EfficientNet (ONNX)") else emptyList())
        Auswahl("Verfahren", wert, optionen, { e.vergleich = it })
        Text("Qualität beim Download", style = MaterialTheme.typography.bodyMedium)
        ChipWahl(e.qualitaetDownload, listOf("A", "B", "C", "D", "E").map { it to it }, { e.qualitaetDownload = it })
        Text("Qualität in der Anzeige", style = MaterialTheme.typography.bodyMedium)
        ChipWahl(e.qualitaetAnzeige, listOf("A", "B", "C", "D", "E").map { it to it }, { e.qualitaetAnzeige = it })
        Hinweis("A = beste, E = schlechteste Aufnahmequalität bei Xeno-Canto.")
    }
}

// ====================================================================
// Ordner
// ====================================================================

@Composable
internal fun BereichOrdner(e: EinstellungenEntwurf) {
    val home = System.getProperty("user.home")
    SectionCard("Ordner") {
        OrdnerZeile("Modelle", e.modellOrdner, "$home${File.separator}Documents${File.separator}AMSEL${File.separator}models") { e.modellOrdner = it }
        OrdnerZeile("Projekte", e.projektOrdner, "neben der Aufnahme") { e.projektOrdner = it }
        OrdnerZeile("Audio-Import (Startordner)", e.audioOrdner, "$home${File.separator}Documents${File.separator}AMSEL${File.separator}audio") { e.audioOrdner = it }
        OrdnerZeile("Exporte", e.exportOrdner, "Desktop") { e.exportOrdner = it }
        Hinweis("Leer = Vorgabe (grau). Ein neuer Modellordner gilt nach dem Speichern; die Modelle müssen dort liegen.")
    }
    SectionCard("Daten von AMSEL") {
        val daten = File(home, "Documents/AMSEL")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(daten.path, style = MaterialTheme.typography.bodyMedium)
                Hinweis("Einstellungen, Referenzen, Artenlisten, Protokoll (perf.log)")
            }
            OutlinedButton(onClick = { try { daten.mkdirs(); java.awt.Desktop.getDesktop().open(daten) } catch (_: Exception) { } }) {
                Text("Öffnen")
            }
        }
    }
}

@Composable
private fun OrdnerZeile(titel: String, wert: String, vorgabe: String, onAendern: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var dialogOffen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            wert, onAendern, label = { Text(titel) }, singleLine = true, modifier = Modifier.weight(1f),
            placeholder = { Text(vorgabe) }
        )
        OutlinedButton(enabled = !dialogOffen, onClick = {
            dialogOffen = true
            scope.launch {
                try {
                    ch.etasystems.amsel.ui.compare.Dateidialog.ordner("$titel wählen", wert.takeIf { it.isNotBlank() }?.let { File(it) })
                        ?.let { onAendern(it.absolutePath) }
                } finally { dialogOffen = false }
            }
        }) { Text("Wählen...") }
        if (wert.isNotBlank()) TextButton(onClick = { onAendern("") }) { Text("Vorgabe") }
    }
}
