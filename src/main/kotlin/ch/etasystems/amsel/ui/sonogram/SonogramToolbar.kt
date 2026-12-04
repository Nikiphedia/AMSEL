package ch.etasystems.amsel.ui.sonogram

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ch.etasystems.amsel.ui.compare.PlaybackMode

/**
 * Menueleiste statt Icon-Leiste: Datei, Bearbeiten, Ansicht, Wiedergabe, Analyse, Extras, Hilfe.
 * Rechts daneben die Panel-Reiter (Bearbeitung, Darstellung, Lautstaerke, Signal), der Knopf
 * "Markieren" bei einer Auswahl, die Abspielposition und die aktiven Modi als Text.
 * Die Parameter sind dieselben wie bei der frueheren Icon-Leiste.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SonogramToolbar(
    hasAudio: Boolean,
    selectionMode: Boolean,
    hasSelection: Boolean,
    hasActiveAnnotation: Boolean = false,
    annotationCount: Int = 0,
    isPlaying: Boolean = false,
    isPaused: Boolean = false,
    /** Liefert die Positionsanzeige ("" = ausblenden); wird nur im Label selbst gelesen. */
    playbackPositionText: () -> String = { "" },
    filterPanelVisible: Boolean = false,
    onImport: () -> Unit,
    onClose: () -> Unit = {},
    onToggleSelection: () -> Unit,
    onCreateAnnotation: () -> Unit = {},
    onToggleFilter: () -> Unit,
    onSearch: () -> Unit = {},
    onSync: () -> Unit = {},
    isSyncMode: Boolean = false,
    hasSelectedReference: Boolean = false,
    editMode: Boolean = false,
    onToggleEditMode: () -> Unit = {},
    isSoloMode: Boolean = false,
    onToggleSoloMode: () -> Unit = {},
    onExport: () -> Unit = {},
    exportBlackAndWhite: Boolean = false,
    onToggleExportBW: () -> Unit = {},
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onZoomReset: () -> Unit = {},
    onFreqZoomIn: () -> Unit = {},
    onFreqZoomOut: () -> Unit = {},
    freqZoom: Float = 1f,
    onToggleFullView: () -> Unit = {},
    isFullView: Boolean = false,
    onPlayPause: () -> Unit = {},
    onStop: () -> Unit = {},
    isLooping: Boolean = false,
    isReferenceLooping: Boolean = false,
    playbackMode: PlaybackMode = PlaybackMode.MAIN,
    onToggleLoop: () -> Unit = {},
    onDetectEvents: () -> Unit = {},
    /** "Alle geladenen Dateien scannen"; nur mit mehr als einer geladenen Datei */
    onAlleScannen: () -> Unit = {},
    geladeneDateien: Int = 0,
    onNormalize: () -> Unit = {},
    onImportCompare: () -> Unit = {},
    hasCompareFile: Boolean = false,
    hasApiKey: Boolean = false,
    cachedCount: Int = 0,
    onApiKeySettings: () -> Unit = {},
    onDownloadSettings: () -> Unit = {},
    onExportSettings: () -> Unit = {},
    onComparisonSettings: () -> Unit = {},
    onReferenceEditor: () -> Unit = {},
    onSettings: () -> Unit = {},
    // Panel-Reiter
    selectedTab: Int = -1,
    onTabSelected: (Int) -> Unit = {},
    filterActive: Boolean = false,
    ansichtActive: Boolean = false,
    volumeActive: Boolean = false,
    onBypassBearbeitung: () -> Unit = {},
    onBypassAnsicht: () -> Unit = {},
    onBypassVolume: () -> Unit = {},
    // Karte
    onKarte: () -> Unit = {},
    karteOffen: Boolean = false,
    // Modellvergleich
    onModellVergleich: () -> Unit = {},
    modellVergleichAktiv: Boolean = false,
    // Stapelverarbeitung
    onStapel: () -> Unit = {},
    stapelOffen: Boolean = false,
    // Artenuebersicht ueber viele Projekte
    onArten: () -> Unit = {},
    artenOffen: Boolean = false,
    /** Signal-Fenster (Oszilloskop, Spektrum) offen: Reiter "Signal" markiert */
    signalOffen: Boolean = false,
    onListen: () -> Unit = {},
    listenOffen: Boolean = false,
    /** Hilfe-Fenster mit dieser Seite oeffnen */
    onHilfe: (ch.etasystems.amsel.ui.hilfe.HilfeSeite) -> Unit = {},
    onUeber: () -> Unit = {},
    // Report (U4)
    onExportReport: () -> Unit = {},
    // Arten-CSV (AP-4)
    onExportSpeciesCsv: () -> Unit = {},
    speciesCsvEnabled: Boolean = false,
    // Projekt
    onNewProject: () -> Unit = {},
    onOpenProject: () -> Unit = {},
    onLoadProject: () -> Unit = {},
    onSaveProject: () -> Unit = {},
    hasProject: Boolean = false,
    projectDirty: Boolean = false,
    // AP-88: Raven- und GPX-Import
    onImportRaven: () -> Unit = {},
    onImportGpx: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val effektivLooping = if (playbackMode == PlaybackMode.REFERENCE) isReferenceLooping else isLooping

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
          // Menues, Knoepfe, Reiter und Abspielposition haben Vorrang; die Modus-Anzeige rechts bekommt
          // den Rest. Ist das Fenster zu schmal, laesst sich dieser Teil seitlich schieben (Umschalt +
          // Mausrad), statt dass die hinteren Elemente zusammengedrueckt und Buchstabe fuer Buchstabe umbrochen werden
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            // === Datei ===
            Menue("Datei") { zu ->
                Eintrag("Öffnen / Importieren...", zu = zu, onClick = onImport)
                Eintrag("Projekt öffnen...", zu = zu, onClick = onOpenProject)
                Eintrag("Neues Projekt...", zu = zu, onClick = onNewProject)
                Eintrag(
                    if (hasProject) "Projekt speichern" + (if (projectDirty) " *" else "") else "Als Projekt speichern...",
                    kurz = "Strg+S", enabled = hasAudio, zu = zu, onClick = onSaveProject
                )
                HorizontalDivider()
                Eintrag("Vergleichsdatei laden...", enabled = hasAudio, haken = hasCompareFile, zu = zu, onClick = onImportCompare)
                Eintrag("Raven Selection Table importieren...", enabled = hasAudio, zu = zu, onClick = onImportRaven)
                Eintrag("GPX-Tracklog importieren...", zu = zu, onClick = onImportGpx)
                HorizontalDivider()
                Eintrag("Ausschnitt exportieren (Bild / Audio)...", enabled = hasAudio, zu = zu, onClick = onExport)
                Eintrag("Report exportieren (PDF + CSV)", enabled = hasAudio && annotationCount > 0, zu = zu, onClick = onExportReport)
                Eintrag("Arten-CSV exportieren...", enabled = speciesCsvEnabled, zu = zu, onClick = onExportSpeciesCsv)
                HorizontalDivider()
                Eintrag("Datei schliessen", enabled = hasAudio, zu = zu, onClick = onClose)
            }

            // === Bearbeiten ===
            Menue("Bearbeiten") { zu ->
                Eintrag("Bereich auswählen", enabled = hasAudio, haken = selectionMode, zu = zu, onClick = onToggleSelection)
                Eintrag("Auswahl markieren", enabled = hasSelection, zu = zu, onClick = onCreateAnnotation)
                Eintrag("Markierung bearbeiten (Ränder ziehen)", enabled = hasActiveAnnotation, haken = editMode, zu = zu, onClick = onToggleEditMode)
                HorizontalDivider()
                // Nur Hinweise auf die Tastenkuerzel, ohne eigene Aktion
                Hinweis("Rückgängig", "Strg+Z")
                Hinweis("Alle Markierungen wählen", "Strg+A")
                Hinweis("Markierung umbenennen", "F2")
                Hinweis("Markierung löschen", "Entf")
            }

            // === Ansicht ===
            Menue("Ansicht") { zu ->
                Eintrag("Hineinzoomen", kurz = "+", enabled = hasAudio, zu = zu, onClick = onZoomIn)
                Eintrag("Herauszoomen", kurz = "-", enabled = hasAudio, zu = zu, onClick = onZoomOut)
                Eintrag("Ganze Aufnahme", kurz = "Strg+0", enabled = hasAudio, zu = zu, onClick = onZoomReset)
                HorizontalDivider()
                Eintrag("Frequenz vergrössern", enabled = hasAudio && freqZoom < 8f, zu = zu, onClick = onFreqZoomIn)
                Eintrag("Frequenz zurücksetzen", enabled = freqZoom > 1f, zu = zu, onClick = onFreqZoomOut)
                HorizontalDivider()
                Eintrag("Vollansicht (Sonogramm maximiert)", enabled = hasAudio, haken = isFullView, zu = zu, onClick = onToggleFullView)
                Eintrag("Solo: Abschnitt in voller Breite", haken = isSoloMode, zu = zu, onClick = onToggleSoloMode)
                HorizontalDivider()
                Eintrag("Modellvergleich", enabled = hasAudio, haken = modellVergleichAktiv, zu = zu, onClick = onModellVergleich)
                Eintrag("Karte", enabled = hasAudio, haken = karteOffen, zu = zu, onClick = onKarte)
            }

            // === Wiedergabe ===
            Menue("Wiedergabe") { zu ->
                Eintrag(if (isPlaying) "Pause" else "Abspielen", kurz = "Leertaste", enabled = hasAudio, zu = zu, onClick = onPlayPause)
                Eintrag("Stopp", kurz = "Esc", enabled = isPlaying || isPaused, zu = zu, onClick = onStop)
                Eintrag("Schleife", kurz = "L", enabled = hasAudio, haken = effektivLooping, zu = zu, onClick = onToggleLoop)
            }

            // === Analyse ===
            Menue("Analyse") { zu ->
                Eintrag("Scan (BirdNET)...", kurz = "F5", enabled = hasAudio, zu = zu, onClick = onDetectEvents)
                Eintrag(
                    "Alle geladenen Dateien scannen" + (if (geladeneDateien > 1) " ($geladeneDateien)..." else "..."),
                    enabled = geladeneDateien > 1, zu = zu, onClick = onAlleScannen
                )
                Eintrag("Stapelverarbeitung...", haken = stapelOffen, zu = zu, onClick = onStapel)
                Eintrag("Artenübersicht (viele Projekte)...", haken = artenOffen, zu = zu, onClick = onArten)
                Eintrag("Artenlisten bearbeiten...", haken = listenOffen, zu = zu, onClick = onListen)
                HorizontalDivider()
                Eintrag("Referenz-Sonogramme laden", enabled = hasAudio && hasActiveAnnotation, zu = zu, onClick = onSearch)
                Eintrag("Referenz-Zeitachse koppeln", enabled = hasSelectedReference, haken = isSyncMode, zu = zu, onClick = onSync)
            }

            // === Extras ===
            Menue("Extras") { zu ->
                Eintrag("Referenz-Editor...", zu = zu, onClick = onReferenceEditor)
                Eintrag(
                    "Einstellungen..." + (if (!hasApiKey) " (kein API-Key)" else ""),
                    zu = zu, onClick = onSettings
                )
            }

            // === Hilfe ===
            Menue("Hilfe") { zu ->
                Eintrag("Bedienungsanleitung", kurz = "F1", zu = zu) { onHilfe(ch.etasystems.amsel.ui.hilfe.HilfeSeite.ANLEITUNG) }
                Eintrag("Tastenkürzel", zu = zu) { onHilfe(ch.etasystems.amsel.ui.hilfe.HilfeSeite.TASTEN) }
                Eintrag("Neu in dieser Version", zu = zu) { onHilfe(ch.etasystems.amsel.ui.hilfe.HilfeSeite.AENDERUNGEN) }
                HorizontalDivider()
                Eintrag("Anleitung online", zu = zu) { ch.etasystems.amsel.ui.hilfe.oeffneLink(ch.etasystems.amsel.core.hilfe.Anleitung.ONLINE) }
                Eintrag("Über AMSEL...", zu = zu, onClick = onUeber)
            }

            // Haeufige Bedienung direkt in der Leiste: Abspielen, Stopp, Zoom (Text statt Icons)
            VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))
            LeistenKnopf(
                if (isPlaying) "Pause" else "Abspielen",
                enabled = hasAudio,
                farbe = if (isPlaying) Color(0xFF4CAF50) else if (isPaused) Color(0xFFFFC107) else null,
                onClick = onPlayPause
            )
            LeistenKnopf("Stopp", enabled = isPlaying || isPaused, onClick = onStop)
            Spacer(modifier = Modifier.width(4.dp))
            LeistenKnopf("Zoom +", enabled = hasAudio, onClick = onZoomIn)
            LeistenKnopf("Zoom -", enabled = hasAudio, onClick = onZoomOut)
            LeistenKnopf("Ganze Aufnahme", enabled = hasAudio, onClick = onZoomReset)

            // Panel-Reiter: Klick oeffnet/schliesst, Doppelklick schaltet den Effekt aus
            if (hasAudio) {
                VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 4.dp))
                Reiter(
                    "Bearbeitung",
                    gewaehlt = selectedTab == 0, aktiv = filterActive,
                    onClick = { onTabSelected(if (selectedTab == 0) -1 else 0) },
                    onDoppelklick = onBypassBearbeitung
                )
                Reiter(
                    "Darstellung",
                    gewaehlt = selectedTab == 1, aktiv = ansichtActive,
                    onClick = { onTabSelected(if (selectedTab == 1) -1 else 1) },
                    onDoppelklick = onBypassAnsicht
                )
                Reiter(
                    "Lautstärke",
                    gewaehlt = volumeActive, aktiv = volumeActive,
                    onClick = { onTabSelected(2) },  // togglet volumeEnvelopeActive
                    onDoppelklick = onBypassVolume
                )
                // Oszilloskop und Spektrum der Auswahl (bzw. Markierung oder Ansicht)
                Reiter(
                    "Signal",
                    gewaehlt = signalOffen, aktiv = false,
                    onClick = { onTabSelected(3) },  // oeffnet bzw. schliesst das Signal-Fenster
                    onDoppelklick = {}
                )
            }

            // Markieren bleibt sichtbar, solange eine Auswahl besteht
            if (hasSelection) {
                Spacer(modifier = Modifier.width(4.dp))
                Button(
                    onClick = onCreateAnnotation,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B6B)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    modifier = Modifier.height(28.dp)
                ) { Text("Markieren", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
            }

            Spacer(modifier = Modifier.width(8.dp))
            PlaybackPositionLabel(playbackPositionText)
          }

            // Aktive Modi als Text, damit man sie ohne Menue sieht; rechtsbuendig im Rest, zu lang -> gekuerzt
            val modi = buildList {
                if (selectionMode) add("Auswahl")
                if (editMode) add("Bearbeiten")
                if (effektivLooping) add("Schleife")
                if (isSoloMode) add("Solo")
                if (isSyncMode) add("Sync")
                if (freqZoom > 1f) add("Frequenz x${freqZoom.toInt()}")
                if (modellVergleichAktiv) add("Modellvergleich")
                if (hasProject && projectDirty) add("nicht gespeichert")
            }
            if (modi.isNotEmpty()) {
                Text(
                    modi.joinToString("  |  "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f).padding(start = 8.dp, end = 8.dp)
                )
            }
        }
    }
}

/** Ein Menue der Leiste: Titel als flacher Knopf, Eintraege im Aufklappmenue. */
@Composable
private fun Menue(titel: String, inhalt: @Composable ColumnScope.(zu: () -> Unit) -> Unit) {
    var offen by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { offen = true },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            modifier = Modifier.height(30.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
        ) {
            // Pfeil nach unten: klappt ein Menue auf (Funktions-Knoepfe sind gefuellt und haben keinen)
            Text("$titel ▾", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            inhalt { offen = false }
        }
    }
}

/** Funktions-Knopf in der Leiste: gefuellt, damit er sich von den Menues (flach, mit Pfeil) abhebt. */
@Composable
private fun LeistenKnopf(text: String, enabled: Boolean, farbe: Color? = null, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        modifier = Modifier.height(28.dp),
        colors = ButtonDefaults.filledTonalButtonColors(contentColor = farbe ?: MaterialTheme.colorScheme.onSecondaryContainer)
    ) { Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
}

/**
 * Menueeintrag mit optionalem Tastenkuerzel rechts und Haken fuer eingeschaltete Modi.
 * Eigene Zeile statt DropdownMenuItem: dieses ist auf 280 dp begrenzt, laengere Texte brachen
 * um und wurden von der festen Zeilenhoehe abgeschnitten. So bestimmt der laengste Eintrag die Breite.
 */
@Composable
private fun Eintrag(
    text: String,
    kurz: String = "",
    enabled: Boolean = true,
    haken: Boolean = false,
    zu: () -> Unit,
    onClick: () -> Unit
) {
    MenueZeile(text, kurz, enabled, haken, onClick = { zu(); onClick() })
}

/** Nicht anklickbarer Hinweis auf ein Tastenkuerzel. */
@Composable
private fun Hinweis(text: String, kurz: String) {
    MenueZeile(text, kurz, enabled = false, haken = false, onClick = null)
}

@Composable
private fun MenueZeile(text: String, kurz: String, enabled: Boolean, haken: Boolean, onClick: (() -> Unit)?) {
    val farbe = MaterialTheme.colorScheme.onSurface.let { if (enabled) it else it.copy(alpha = 0.38f) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Platz fuer den Haken immer freihalten, damit die Texte buendig stehen
        Box(modifier = Modifier.size(18.dp)) {
            if (haken) Icon(Icons.Default.Check, contentDescription = "eingeschaltet", tint = farbe, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f).widthIn(min = 24.dp))
        if (kurz.isNotEmpty()) {
            Text(
                kurz, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                color = MaterialTheme.colorScheme.onSurfaceVariant.let { if (enabled) it else it.copy(alpha = 0.6f) }
            )
        }
    }
}

/** Panel-Reiter: gruen wenn der Effekt wirkt, hinterlegt wenn das Panel offen ist. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Reiter(text: String, gewaehlt: Boolean, aktiv: Boolean, onClick: () -> Unit, onDoppelklick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (gewaehlt) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
        modifier = Modifier.combinedClickable(onClick = onClick, onDoubleClick = onDoppelklick)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            color = if (aktiv) Color(0xFF4CAF50)
                    else if (gewaehlt) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/**
 * Eigener Composable-Scope fuer die Zeitanzeige: aendert sich ~30x/s waehrend der
 * Wiedergabe, soll aber nur dieses Label rekomponieren, nicht die ganze Toolbar.
 */
@Composable
private fun PlaybackPositionLabel(text: () -> String) {
    val value = text()
    if (value.isNotEmpty()) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFF4CAF50),
            maxLines = 1,
            softWrap = false
        )
    }
}
