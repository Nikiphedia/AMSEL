package ch.etasystems.amsel.ui.compare

import ch.etasystems.amsel.core.audio.AudioDecoder
import ch.etasystems.amsel.core.audio.AudioPlayer
import ch.etasystems.amsel.core.audio.AudioSegment
import ch.etasystems.amsel.core.audio.FilteredAudio
import ch.etasystems.amsel.core.audio.PcmCacheFile
import ch.etasystems.amsel.core.filter.FilterConfig
import ch.etasystems.amsel.core.model.VolumePoint
import ch.etasystems.amsel.core.model.gainAtTime
import ch.etasystems.amsel.core.model.gainDbToLinear
import ch.etasystems.amsel.data.reference.ReferenceDownloader
import ch.etasystems.amsel.data.reference.ReferenceLibrary
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

enum class PlaybackMode { MAIN, REFERENCE }

/** Vorsatz von [PlaybackManager.State.playingReferenceId], solange ein Sprach-Memo spielt. */
const val MEMO_PRAEFIX = "memo:"

/**
 * Verwaltet Audio-Wiedergabe: Play/Pause/Stop, Positions-Tracking, Referenz-Audio.
 * Besitzt die AudioPlayer-Instanz und deren Lifecycle.
 */
class PlaybackManager(
    private val onStateChanged: () -> Unit = {},
    private val onStatusUpdate: (String) -> Unit = {},
    private val onViewportFollow: (newStart: Float, newEnd: Float) -> Unit = { _, _ -> },
    private val onPlaybackStopped: (viewportChanged: Boolean) -> Unit = {}
) {

    data class State(
        val isPlaying: Boolean = false,
        val isPaused: Boolean = false,
        val playingReferenceId: String = "",
        val downloadingReferenceId: String = "",
        val isLooping: Boolean = false,
        val playbackMode: PlaybackMode = PlaybackMode.MAIN,
        val isReferenceLooping: Boolean = false,
        val activeReferenceIndex: Int = -1,
        val referenceAudioDurationSec: Float = 0f
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val audioPlayer = AudioPlayer().also { p -> p.onFehler = { text -> onStatusUpdate(text) } }

    /**
     * Playback-Position (Sekunden) als eigener Flow, ~30 Updates/s waehrend der Wiedergabe.
     * Bewusst NICHT Teil von [State]: sonst wuerde jedes Positions-Update den gesamten
     * CompareUiState neu bauen und den kompletten Screen rekomponieren.
     */
    val positionSec: StateFlow<Float> get() = audioPlayer.positionSec

    /** Lautstaerke beim Abspielen in dB (0 = unveraendert). Wirkt sofort. */
    fun setzeWiedergabeVerstaerkung(gainDb: Float) {
        audioPlayer.verstaerkung = Math.pow(10.0, gainDb / 20.0).toFloat()
    }
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /** Laden des Abschnitts fuer die Wiedergabe (togglePlayPause), bis die Wiedergabe startet. */
    @Volatile
    private var ladeJob: Job? = null

    /** true, solange der Abschnitt fuer die Wiedergabe noch laedt (Esc soll dann den Start verhindern) */
    fun laedt(): Boolean = ladeJob?.isActive == true

    /** Flag: Viewport wurde waehrend Playback verschoben (Follow-Modus) */
    @Volatile private var viewportChangedDuringPlayback = false
    /** Merkt sich den letzten isPlaying-Zustand fuer Transition-Detection */
    @Volatile private var wasPlaying = false

    /** Letzte Play-Parameter fuer Loop-Restart (AP-29) */
    @Volatile private var lastPlaySegment: AudioSegment? = null
    @Volatile private var lastPlayOffsetSec: Float = 0f

    /**
     * Ein Sprach-Memo (PIROL) spielt; sein Ende startet keinen Loop. Geloescht beim Ende des Memos und
     * wenn Aufnahme oder Referenz es ersetzen ([togglePlayPause], [playReferenceAudio], [reset]).
     */
    @Volatile private var memoAktiv = false

    /** Referenz-Daten fuer Loop/Seek/Navigation (AP-46) */
    @Volatile private var lastReferenceSegment: AudioSegment? = null
    @Volatile private var currentReferenceResults: List<ch.etasystems.amsel.core.annotation.MatchResult> = emptyList()

    /** Callback der den aktuellen Sync-Viewport liefert: Pair(offsetSec, visibleDurationSec) oder null wenn kein Sync. */
    var syncViewportProvider: (() -> Pair<Float, Float>?)? = null

    init {
        // AudioPlayer-State → PlaybackManager-State synchronisieren
        scope.launch {
            audioPlayer.state.collect { playbackState ->
                val isNowPlaying = playbackState == AudioPlayer.PlaybackState.PLAYING
                val isNowPaused = playbackState == AudioPlayer.PlaybackState.PAUSED

                // Sprach-Memo: das kurze STOPPED beim Start (play() stoppt zuerst) uebergehen,
                // sonst ginge die Kennung des Memos verloren
                if (memoAktiv && playbackState == AudioPlayer.PlaybackState.STOPPED &&
                    audioPlayer.state.value != AudioPlayer.PlaybackState.STOPPED) return@collect

                _state.update {
                    it.copy(
                        isPlaying = isNowPlaying,
                        isPaused = isNowPaused,
                        // Referenz-ID zuruecksetzen wenn Playback endet
                        playingReferenceId = if (!isNowPlaying && !isNowPaused) "" else it.playingReferenceId
                    )
                }
                onStateChanged()

                // Ende eines Sprach-Memos: kein Loop-Neustart der Aufnahme oder Referenz
                if (memoAktiv && !isNowPlaying && !isNowPaused) {
                    memoAktiv = false
                    wasPlaying = false
                    return@collect
                }

                // Transition: war am Spielen → jetzt gestoppt
                // (seekWithOffset emittiert KEIN STOPPED, also feuert das nur bei echtem Stop)
                if (wasPlaying && !isNowPlaying && !isNowPaused) {
                    // Loop-Restart (AP-29) — nur fuer MAIN-Modus
                    if (_state.value.isLooping && lastPlaySegment != null
                        && _state.value.playbackMode == PlaybackMode.MAIN) {
                        scope.launch {
                            kotlinx.coroutines.delay(50)
                            val seg = lastPlaySegment
                            if (seg != null && _state.value.isLooping) {
                                viewportChangedDuringPlayback = false
                                audioPlayer.playWithOffset(seg, lastPlayOffsetSec)
                            }
                        }
                    }
                    // Loop-Restart fuer Referenz-Audio (AP-46, AP-75)
                    if (_state.value.isReferenceLooping
                        && _state.value.playbackMode == PlaybackMode.REFERENCE) {
                        scope.launch {
                            kotlinx.coroutines.delay(50)
                            val seg = lastReferenceSegment
                            if (seg != null && _state.value.isReferenceLooping) {
                                viewportChangedDuringPlayback = false
                                val syncViewport = syncViewportProvider?.invoke()
                                if (syncViewport != null) {
                                    val (offsetSec, durationSec) = syncViewport
                                    audioPlayer.play(seg, offsetSec, offsetSec + durationSec)
                                } else {
                                    audioPlayer.play(seg, 0f, null)
                                }
                            }
                        }
                    }
                    // Viewport-Follow Nachberechnung
                    if (viewportChangedDuringPlayback) {
                        viewportChangedDuringPlayback = false
                        onPlaybackStopped(true)
                    }
                }
                wasPlaying = isNowPlaying
            }
        }
    }

    // ====================================================================
    // Playback-Steuerung
    // ====================================================================

    /**
     * Play/Pause umschalten.
     * Audio-Daten und Viewport werden als Parameter uebergeben (keine direkte Manager-Kopplung).
     */
    fun togglePlayPause(
        audioSegment: AudioSegment?,
        pcmCache: PcmCacheFile?,
        audioFile: File?,
        filterConfig: FilterConfig,
        maxFreqHz: Float,
        viewStartSec: Float,
        viewEndSec: Float,
        volumeEnvelope: List<VolumePoint>,
        volumeEnvelopeActive: Boolean,
        totalDurationSec: Float
    ) {
        // Pause/Resume: egal ob gross oder klein. Fortsetzen aber nur, wenn die Pause in der
        // angezeigten Ansicht liegt: nach einem Sprung zu einer anderen Erkennung (Liste, J/N, Karte)
        // spielte die Leertaste sonst die alte Stelle weiter, die rote Linie blieb ausserhalb
        if (audioPlayer.state.value == AudioPlayer.PlaybackState.PAUSED) {
            if (pauseInAnsicht(audioPlayer.positionSec.value, viewStartSec, viewEndSec)) {
                audioPlayer.resume()
                return
            }
            audioPlayer.stop()
        }
        if (audioPlayer.state.value == AudioPlayer.PlaybackState.PLAYING) {
            audioPlayer.pause()
            return
        }

        // Laedt schon ein Abschnitt (grosse Datei, "Lade Abschnitt..."): ein zweites Leertaste
        // startete sonst ein zweites Laden und danach zwei Wiedergaben nacheinander
        if (ladeJob?.isActive == true) return

        // Viewport-Follow-Tracking starten
        viewportChangedDuringPlayback = false

        ladeJob = scope.launch {
            try {
                // Audio-Segment fuer den Viewport-Bereich holen
                val playSegment = when {
                    // Kleine Datei mit Segment im RAM
                    audioSegment != null -> {
                        if (filterConfig.isActive) {
                            onStatusUpdate("Bereite Wiedergabe vor...")
                            val filtered = FilteredAudio.apply(audioSegment, filterConfig, maxFreqHz, viewStartSec, viewEndSec)
                            AudioSegment(filtered, audioSegment.sampleRate)
                        } else {
                            audioSegment.subRangeSec(viewStartSec, viewEndSec)
                        }
                    }
                    // Grosse Datei mit PCM-Cache
                    pcmCache != null -> {
                        onStatusUpdate("Lade Abschnitt...")
                        val raw = pcmCache.readRange(viewStartSec, viewEndSec)
                        if (filterConfig.isActive) {
                            onStatusUpdate("Bereite gefilterte Wiedergabe vor...")
                            val filtered = FilteredAudio.apply(raw, filterConfig, maxFreqHz, 0f, raw.durationSec)
                            AudioSegment(filtered, raw.sampleRate)
                        } else raw
                    }
                    // Fallback: On-demand dekodieren
                    audioFile != null -> {
                        onStatusUpdate("Dekodiere Abschnitt...")
                        val raw = AudioDecoder.decodeRange(audioFile, viewStartSec, viewEndSec)
                        if (filterConfig.isActive) {
                            val filtered = FilteredAudio.apply(raw, filterConfig, maxFreqHz, 0f, raw.durationSec)
                            AudioSegment(filtered, raw.sampleRate)
                        } else raw
                    }
                    else -> return@launch
                }

                // Signalweg: Original -> Kurve (Fades) -> Sonogramm, Export, Wiedergabe.
                // Die Abhoerlautstaerke wirkt danach nur auf den Ausgang (AudioPlayer.verstaerkung).
                val finalSegment = if (volumeEnvelopeActive && volumeEnvelope.isNotEmpty()) {
                    val samples = playSegment.samples.copyOf()
                    val sr = playSegment.sampleRate
                    for (i in samples.indices) {
                        val timeSec = viewStartSec + i.toFloat() / sr
                        samples[i] *= gainDbToLinear(volumeEnvelope.gainAtTime(timeSec))
                    }
                    AudioSegment(samples, sr)
                } else playSegment

                // Inzwischen gestoppt (Esc, Sprung): nicht mehr abspielen
                ensureActive()
                onStatusUpdate("")
                if (memoAktiv) {
                    memoAktiv = false
                    _state.update { it.copy(playingReferenceId = "") }
                }
                // Segment fuer Loop-Restart merken (AP-29)
                lastPlaySegment = finalSegment
                lastPlayOffsetSec = viewStartSec
                audioPlayer.playWithOffset(finalSegment, viewStartSec)

            } catch (e: CancellationException) {
                onStatusUpdate("")
                throw e
            } catch (e: Exception) {
                onStatusUpdate("Wiedergabe-Fehler: ${e.message}")
            }
        }
    }

    /**
     * Playback-Position um deltaSec springen, Viewport bleibt (S + Pfeil, AP-29).
     * Laedt Audio aus audioSegment (kleine Dateien) oder pcmCache (grosse Dateien).
     */
    fun seekPlayback(
        deltaSec: Float,
        audioSegment: AudioSegment?,
        pcmCache: PcmCacheFile?,
        totalDurationSec: Float,
        volumeEnvelope: List<VolumePoint> = emptyList(),
        volumeEnvelopeActive: Boolean = false
    ) {
        if (!_state.value.isPlaying && !_state.value.isPaused) return
        if (audioSegment == null && pcmCache == null) return
        // Waehrend ein Sprach-Memo spielt, gilt Springen nicht der Aufnahme
        if (memoAktiv) return

        val currentPos = audioPlayer.positionSec.value
        val newPos = (currentPos + deltaSec).coerceIn(0f, (totalDurationSec - 0.1f).coerceAtLeast(0f))  // Datei < 0.1 s: sonst warf coerceIn

        // Audio-Segment ab neuer Position bis Ende laden
        val rohSeg = if (audioSegment != null) {
            audioSegment.subRangeSec(newPos, totalDurationSec)
        } else {
            pcmCache!!.readRange(newPos, totalDurationSec)
        }
        // Kurve (Fades) auch nach dem Springen hoerbar
        val newSeg = if (volumeEnvelopeActive && volumeEnvelope.isNotEmpty()) {
            val samples = rohSeg.samples.copyOf()
            for (i in samples.indices) {
                samples[i] *= gainDbToLinear(volumeEnvelope.gainAtTime(newPos + i.toFloat() / rohSeg.sampleRate))
            }
            AudioSegment(samples, rohSeg.sampleRate)
        } else rohSeg

        // seekWithOffset: kein STOPPED-Emission, kein position=0 → kein UI-Flicker
        audioPlayer.seekWithOffset(newSeg, newPos)
    }

    /** Loop-Modus umschalten (AP-29). */
    fun toggleLoop() {
        _state.update { it.copy(isLooping = !it.isLooping) }
    }

    /** Wiedergabe stoppen. */
    fun stopPlayback() {
        // Auch ein noch ladender Abschnitt soll danach nicht mehr losspielen
        ladeJob?.cancel()
        audioPlayer.stop()
        // playbackMode bleibt erhalten — wird nur bei explizitem Modus-Wechsel geaendert
    }

    /** Wechselt den Playback-Modus. Stoppt laufendes Audio sofort. */
    fun switchMode(mode: PlaybackMode) {
        if (_state.value.isPlaying || _state.value.isPaused) {
            audioPlayer.stop()
        }
        _state.update { it.copy(playbackMode = mode) }
    }

    /** Loop fuer Referenz-Audio ein/aus. */
    fun toggleReferenceLoop() {
        _state.update { it.copy(isReferenceLooping = !it.isReferenceLooping) }
    }

    /** Setzt die Liste der aktuellen Referenz-Ergebnisse fuer Navigation. */
    fun setReferenceResults(results: List<ch.etasystems.amsel.core.annotation.MatchResult>) {
        currentReferenceResults = results
    }

    /** Naechste Referenz in der Liste auswaehlen. Gibt den Index zurueck oder -1. */
    fun nextReference(): Int {
        if (currentReferenceResults.isEmpty()) return -1
        val current = _state.value.activeReferenceIndex
        val next = if (current < currentReferenceResults.size - 1) current + 1 else 0
        _state.update { it.copy(activeReferenceIndex = next) }
        return next
    }

    /** Vorherige Referenz in der Liste auswaehlen. Gibt den Index zurueck oder -1. */
    fun previousReference(): Int {
        if (currentReferenceResults.isEmpty()) return -1
        val current = _state.value.activeReferenceIndex
        val prev = if (current > 0) current - 1 else currentReferenceResults.size - 1
        _state.update { it.copy(activeReferenceIndex = prev) }
        return prev
    }

    /**
     * Spielt Audio einer Referenz-Aufnahme ab.
     * Laedt das Audio on-demand herunter falls noch nicht gecacht.
     */
    fun playReferenceAudio(
        result: ch.etasystems.amsel.core.annotation.MatchResult,
        referenceLibrary: ReferenceLibrary,
        referenceDownloader: ReferenceDownloader
    ) {
        // Toggle: gleiche Referenz erneut geklickt → Stop (auch wenn pausiert)
        if (_state.value.playingReferenceId == result.recordingId && (_state.value.isPlaying || _state.value.isPaused)) {
            stopPlayback()
            _state.update { it.copy(playbackMode = PlaybackMode.MAIN) }
            return
        }

        scope.launch {
            onStatusUpdate("Lade Audio für ${result.scientificName}...")

            // Referenz-Aufnahme aus Library suchen
            val recording = referenceLibrary.getRecordingsForSpecies(result.scientificName)
                .find { it.id == result.recordingId }

            // Audio direkt verfuegbar oder on-demand herunterladen
            val audioFile = if (recording?.wavFile?.exists() == true) {
                recording.wavFile
            } else if (recording != null) {
                _state.update { it.copy(downloadingReferenceId = result.recordingId) }
                val downloaded = referenceDownloader.downloadAudioOnDemand(recording)
                _state.update { it.copy(downloadingReferenceId = "") }
                downloaded
            } else {
                null
            }
            if (audioFile == null) {
                onStatusUpdate("Audio nicht verfügbar")
                _state.update { it.copy(downloadingReferenceId = "", playingReferenceId = "") }
                return@launch
            }

            try {
                val decoded = AudioDecoder.decode(audioFile)
                val segment = AudioSegment(decoded.samples, decoded.sampleRate)
                lastReferenceSegment = segment
                memoAktiv = false  // ersetzt ein laufendes Memo
                _state.update { it.copy(
                    playingReferenceId = result.recordingId,
                    playbackMode = PlaybackMode.REFERENCE,
                    referenceAudioDurationSec = segment.durationSec
                ) }
                // Race-Prevention: MAIN-Loop-Restart unterbinden waehrend Mode-Wechsel
                wasPlaying = false
                lastPlaySegment = null
                onStatusUpdate("Spiele: ${result.species} (${result.type})")
                audioPlayer.play(segment, 0f, null)
            } catch (e: Exception) {
                _state.update { it.copy(playingReferenceId = "") }
                onStatusUpdate("Fehler: ${e.message}")
            }
        }
    }

    /**
     * Spielt ein Sprach-Memo (PIROL, `memos/<id>.wav`) ganz ab; der Wiedergabemodus bleibt.
     * Erneuter Aufruf mit demselben Memo, waehrend es spielt, stoppt es. Waehrend das Memo
     * spielt, ist [State.playingReferenceId] = [MEMO_PRAEFIX] + Pfad.
     */
    fun playMemo(datei: File) {
        val kennung = MEMO_PRAEFIX + datei.absolutePath
        if (_state.value.playingReferenceId == kennung && (_state.value.isPlaying || _state.value.isPaused)) {
            audioPlayer.stop()
            return
        }
        scope.launch {
            if (!datei.isFile) {
                onStatusUpdate("Sprach-Memo nicht gefunden: ${datei.path}")
                return@launch
            }
            try {
                val decoded = AudioDecoder.decode(datei)
                val segment = AudioSegment(decoded.samples, decoded.sampleRate)
                // play() beendet eine laufende Wiedergabe; deren Ende startet keinen Loop
                // (wasPlaying = false), wie beim Abspielen einer Referenz
                memoAktiv = true
                wasPlaying = false
                _state.update { it.copy(playingReferenceId = kennung) }
                onStatusUpdate("Sprach-Memo: ${datei.name} (${"%.1f".format(java.util.Locale.US, segment.durationSec)} s)")
                audioPlayer.play(segment, 0f, null)
            } catch (e: Exception) {
                memoAktiv = false
                _state.update { it.copy(playingReferenceId = "") }
                onStatusUpdate("Sprach-Memo nicht abspielbar: ${e.message}")
            }
        }
    }

    /**
     * Viewport-Follow: wird vom ViewModel aufgerufen wenn Position-Updates eintreffen.
     * Prueft ob die aktuelle Position ausserhalb des sichtbaren Bereichs liegt.
     * Nur im MAIN-Modus — Referenz-Positionen beziehen sich auf eine andere Aufnahme.
     */
    fun checkViewportFollow(viewStartSec: Float, viewEndSec: Float, totalDurationSec: Float) {
        val pos = audioPlayer.positionSec.value
        if (!_state.value.isPlaying || pos <= 0f) return
        if (_state.value.playbackMode != PlaybackMode.MAIN) return
        // Ein Sprach-Memo hat eine eigene Zeitachse: die Ansicht folgt ihm nicht
        if (memoAktiv) return

        val viewDuration = viewEndSec - viewStartSec

        // Position ist rechts aus dem Viewport gelaufen
        if (pos > viewEndSec) {
            val newStart = pos
            val newEnd = (pos + viewDuration).coerceAtMost(totalDurationSec)
            viewportChangedDuringPlayback = true
            onViewportFollow(newStart, newEnd)
        }
        // Position ist links aus dem Viewport gelaufen
        else if (pos < viewStartSec) {
            val newStart = (pos - viewDuration * 0.1f).coerceAtLeast(0f)
            val newEnd = (newStart + viewDuration).coerceAtMost(totalDurationSec)
            viewportChangedDuringPlayback = true
            onViewportFollow(newStart, newEnd)
        }
    }

    // ====================================================================
    // Lifecycle
    // ====================================================================

    /** State zuruecksetzen (bei Datei-Schliessung). */
    fun reset() {
        memoAktiv = false
        audioPlayer.stop()
        viewportChangedDuringPlayback = false
        wasPlaying = false
        lastPlaySegment = null
        lastPlayOffsetSec = 0f
        lastReferenceSegment = null
        currentReferenceResults = emptyList()
        _state.value = State()  // referenceAudioDurationSec wird durch Default 0f zurueckgesetzt
    }

    /** Ressourcen freigeben. */
    fun dispose() {
        audioPlayer.dispose()
        scope.cancel()
    }
}

/**
 * Liegt die Pausenstelle [pos] in der Ansicht [start]..[end]? Dann setzt die Leertaste dort fort,
 * sonst beginnt die Wiedergabe neu in der Ansicht. Etwas Spiel am Rand: die Linie steht beim
 * Mitlaufen der Ansicht oft genau auf der Kante.
 */
internal fun pauseInAnsicht(pos: Float, start: Float, end: Float): Boolean =
    pos >= start - PAUSE_RAND_SEK && pos <= end + PAUSE_RAND_SEK

private const val PAUSE_RAND_SEK = 0.25f
