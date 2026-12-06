package ch.etasystems.amsel.core.audio

import javax.sound.sampled.LineUnavailableException
import kotlin.test.Test
import kotlin.test.assertTrue

class AudioPlayerFehlerTest {

    @Test
    fun `fehlendes Ausgabegeraet wird verstaendlich gemeldet`() {
        // So meldet Java Sound, wenn Windows kein Geraet fuer das Format bereitstellt
        val ohneGeraet = IllegalArgumentException("No line matching interface SourceDataLine supporting format PCM_SIGNED 22050.0 Hz")
        assertTrue(AudioPlayer.fehlerText(ohneGeraet).contains("kein Audio-Ausgabegerät"))
        assertTrue(AudioPlayer.fehlerText(LineUnavailableException("belegt")).contains("kein Audio-Ausgabegerät"))
        assertTrue(AudioPlayer.fehlerText(IllegalStateException("x")).startsWith("Wiedergabe-Fehler: x"))
    }
}
