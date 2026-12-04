package ch.etasystems.amsel.ui.compare

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Leertaste nach einer Pause: fortsetzen nur, wenn die Pause in der angezeigten Ansicht liegt.
 * Fall des Betatesters: Pause, Sprung zu einer anderen Erkennung, Leertaste spielte die alte Stelle.
 */
class PauseInAnsichtTest {

    @Test
    fun `Pause in der Ansicht wird fortgesetzt`() {
        assertTrue(pauseInAnsicht(12f, 10f, 20f))
        assertTrue(pauseInAnsicht(10f, 10f, 20f))
        // Linie genau auf der Kante (Ansicht laeuft beim Abspielen mit)
        assertTrue(pauseInAnsicht(20.1f, 10f, 20f))
    }

    @Test
    fun `nach einem Sprung beginnt die Wiedergabe neu`() {
        assertFalse(pauseInAnsicht(12f, 300f, 310f))     // andere Erkennung weiter hinten
        assertFalse(pauseInAnsicht(400f, 300f, 310f))    // weiter vorne
        assertFalse(pauseInAnsicht(9f, 10f, 20f))
    }
}
