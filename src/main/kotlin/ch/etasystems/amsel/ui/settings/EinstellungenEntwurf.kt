package ch.etasystems.amsel.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ch.etasystems.amsel.data.AppSettings
import ch.etasystems.amsel.data.ComparisonAlgorithm
import ch.etasystems.amsel.ui.util.formatKHz
import ch.etasystems.amsel.ui.util.parseKHzToHz
import java.util.Locale

/**
 * Liest eine Zahl aus einem Eingabefeld: Punkt oder Komma als Dezimalzeichen, Leerraum egal.
 * Vorher wurde mit der Sprache des Systems formatiert und nur mit Punkt gelesen: auf einem
 * Rechner mit Komma als Dezimalzeichen gingen Eingaben still verloren.
 */
internal fun leseZahl(text: String): Float? = text.trim().replace(',', '.').toFloatOrNull()

/** Zahl fuer ein Eingabefeld, immer mit Punkt; ganze Zahlen ohne Nachkommastellen. */
internal fun zahlText(wert: Float, stellen: Int = 2): String {
    val t = String.format(Locale.US, "%.${stellen}f", wert)
    return if ('.' in t) t.trimEnd('0').trimEnd('.') else t
}

/** Nur Ziffern, ein Dezimalzeichen (Punkt oder Komma) und auf Wunsch ein Minus. */
internal fun nurZahl(text: String, negativ: Boolean = false): String =
    text.filter { it.isDigit() || it == '.' || it == ',' || (negativ && it == '-') }

/**
 * Alle Werte, die der Einstellungsdialog bearbeitet, als Zustand. Gespeichert wird erst mit
 * "Speichern" ([alsSettings]); bis dahin aendert sich an den Einstellungen nichts.
 */
internal class EinstellungenEntwurf(s: AppSettings) {
    // Allgemein
    var ortName by mutableStateOf(s.locationName)
    var breite by mutableStateOf(zahlText(s.locationLat, 4))
    var laenge by mutableStateOf(zahlText(s.locationLon, 4))
    var sprache by mutableStateOf(s.speciesLanguage)
    var wissNamen by mutableStateOf(s.showScientificNames)
    var bearbeiter by mutableStateOf(s.operatorName)
    var geraet by mutableStateOf(s.deviceName)

    // Erkennung
    var minKonfidenz by mutableFloatStateOf(s.birdnetMinConf)
    var bearbeitetesMaterial by mutableStateOf(s.birdnetUseFiltered)
    var kurveInAnalyse by mutableStateOf(s.kurveInAnalyse)
    var stilleUeberspringen by mutableStateOf(s.birdnetSkipSilence)
    var schrittSek by mutableFloatStateOf(s.scanSchrittSek)
    var vorfilter by mutableStateOf(s.erkennungsVorfilter)
    var mehrkanalAlle by mutableStateOf(s.mehrkanalAlle)
    var mehrkanalMindestens by mutableIntStateOf(s.mehrkanalMindestens)
    var imHintergrund by mutableStateOf(s.scanImHintergrund)
    var artenset by mutableStateOf(s.activeRegionSet)

    // Grafikkarte
    var gpu by mutableStateOf(s.gpuInferenz)
    var gpuOrdner by mutableStateOf(s.gpuBibliothekOrdner)

    // Sonogramm und Wiedergabe
    var fenster by mutableStateOf(s.specWindowType)
    var kurveImSonogramm by mutableStateOf(s.kurveImSonogramm)
    var fft by mutableStateOf(s.specFftSize)
    var hop by mutableStateOf(s.specHopFraction)
    var vorlauf by mutableStateOf(zahlText(s.eventPrerollSec, 1))
    var nachlauf by mutableStateOf(zahlText(s.eventPostrollSec, 1))
    var soloVorlauf by mutableStateOf(zahlText(s.soloPrerollSec, 1))
    var soloNachlauf by mutableStateOf(zahlText(s.soloPostrollSec, 1))
    var abschnittMin by mutableFloatStateOf(s.sliceLengthMin)
    var abschnittUeberlappungSek by mutableFloatStateOf(s.sliceOverlapSec)
    var importKanal by mutableIntStateOf(s.importKanal)
    var minAnzeige by mutableStateOf(zahlText(s.minDisplayDurationSec, 1))
    var minExport by mutableStateOf(zahlText(s.minExportDurationSec, 1))
    var kurzStart by mutableFloatStateOf(s.shortFileStartPct)

    // Export
    var freqMin by mutableStateOf(formatKHz(s.exportFreqMinHz))
    var freqMax by mutableStateOf(formatKHz(s.exportFreqMaxHz))
    var freqSchritt by mutableStateOf(formatKHz(s.exportFreqStepHz))
    var maxFreq by mutableStateOf(formatKHz(s.maxFrequencyHz))
    var sekProCm by mutableStateOf(zahlText(s.exportSecPerCm, 3))
    var cmProHalbeSek by mutableStateOf(zahlText(0.5f / s.exportSecPerCm, 2))
    var zeileCm by mutableStateOf(zahlText(s.exportRowLengthCm, 2))
    var berichtSortierung by mutableStateOf(s.reportSortOrder)

    // Referenzen
    var apiKey by mutableStateOf(s.xenoCantoApiKey)
    var vergleich by mutableStateOf(s.comparisonAlgorithm)
    var qualitaetDownload by mutableStateOf(s.referenceMinQualityDownload)
    var qualitaetAnzeige by mutableStateOf(s.referenceMinQualityDisplay)

    // Ordner (leer = Vorgabe)
    var audioOrdner by mutableStateOf(s.audioImportDir)
    var projektOrdner by mutableStateOf(s.projectDir)
    var exportOrdner by mutableStateOf(s.exportDir)
    var modellOrdner by mutableStateOf(s.modelDir)

    /** Die bearbeiteten Werte auf [basis] (frisch geladen, damit Fenstergroesse usw. nicht verloren gehen). */
    fun alsSettings(basis: AppSettings, aktivesModell: String): AppSettings = basis.copy(
        locationName = ortName.trim(),
        locationLat = (leseZahl(breite) ?: basis.locationLat).coerceIn(-90f, 90f),
        locationLon = (leseZahl(laenge) ?: basis.locationLon).coerceIn(-180f, 180f),
        speciesLanguage = sprache,
        showScientificNames = wissNamen,
        operatorName = bearbeiter.trim(),
        deviceName = geraet.trim(),

        birdnetMinConf = minKonfidenz.coerceIn(0f, 1f),   // wie bisher 0..1; der Regler deckt 0.01..0.9 ab
        birdnetUseFiltered = bearbeitetesMaterial,
        kurveInAnalyse = kurveInAnalyse,
        birdnetSkipSilence = stilleUeberspringen,
        scanSchrittSek = schrittSek,
        erkennungsVorfilter = vorfilter,
        mehrkanalAlle = mehrkanalAlle,
        mehrkanalMindestens = mehrkanalMindestens.coerceIn(1, 8),
        scanImHintergrund = imHintergrund,
        activeRegionSet = artenset,
        activeModelFilename = aktivesModell,

        gpuInferenz = gpu,
        gpuBibliothekOrdner = gpuOrdner.trim().trim('"'),

        specWindowType = fenster,
        kurveImSonogramm = kurveImSonogramm,
        specFftSize = fft,
        specHopFraction = hop,
        eventPrerollSec = (leseZahl(vorlauf) ?: basis.eventPrerollSec).coerceIn(0f, 60f),
        eventPostrollSec = (leseZahl(nachlauf) ?: basis.eventPostrollSec).coerceIn(0f, 120f),
        soloPrerollSec = (leseZahl(soloVorlauf) ?: basis.soloPrerollSec).coerceIn(0f, 60f),
        soloPostrollSec = (leseZahl(soloNachlauf) ?: basis.soloPostrollSec).coerceIn(0f, 60f),
        sliceLengthMin = abschnittMin.coerceIn(1f, 30f),
        sliceOverlapSec = abschnittUeberlappungSek.coerceIn(0f, 30f),
        importKanal = importKanal,
        minDisplayDurationSec = (leseZahl(minAnzeige) ?: basis.minDisplayDurationSec).coerceIn(1f, 60f),
        minExportDurationSec = (leseZahl(minExport) ?: basis.minExportDurationSec).coerceIn(1f, 60f),
        shortFileStartPct = kurzStart.coerceIn(0f, 1f),

        exportFreqMinHz = parseKHzToHz(freqMin.replace(',', '.'), basis.exportFreqMinHz).coerceIn(0, 200000),
        exportFreqMaxHz = parseKHzToHz(freqMax.replace(',', '.'), basis.exportFreqMaxHz).coerceIn(1000, 200000),
        exportFreqStepHz = parseKHzToHz(freqSchritt.replace(',', '.'), basis.exportFreqStepHz).coerceIn(500, 50000),
        maxFrequencyHz = parseKHzToHz(maxFreq.replace(',', '.'), basis.maxFrequencyHz).coerceIn(1000, 200000),
        exportSecPerCm = (leseZahl(sekProCm) ?: basis.exportSecPerCm).coerceIn(0.1f, 20f),
        exportRowLengthCm = (leseZahl(zeileCm) ?: basis.exportRowLengthCm).coerceIn(1f, 50f),
        reportSortOrder = berichtSortierung,

        xenoCantoApiKey = apiKey.trim(),
        comparisonAlgorithm = vergleich,
        referenceMinQualityDownload = qualitaetDownload,
        referenceMinQualityDisplay = qualitaetAnzeige,

        audioImportDir = audioOrdner.trim(),
        projectDir = projektOrdner.trim(),
        exportDir = exportOrdner.trim(),
        modelDir = modellOrdner.trim()
    )

    companion object {
        /** Verfahren fuer den Referenzvergleich; BirdNET-Eintraege sind keine Vergleichsverfahren (Altlast). */
        val VERGLEICHE = listOf(
            ComparisonAlgorithm.MFCC_BASIC, ComparisonAlgorithm.MFCC_DTW,
            ComparisonAlgorithm.EMBEDDING, ComparisonAlgorithm.ONNX_EFFICIENTNET
        )
    }
}
