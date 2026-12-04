package ch.etasystems.amsel.ui.settings

import ch.etasystems.amsel.data.AppSettings
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Einstellungsdialog: Zahlen mit Komma, unveraenderte Werte bleiben, Fensterzustand geht nicht verloren. */
class EinstellungenEntwurfTest {

    @Test
    fun `Zahlen mit Punkt oder Komma`() {
        assertEquals(0.25f, leseZahl("0,25"))
        assertEquals(0.25f, leseZahl(" 0.25 "))
        assertNull(leseZahl("abc"))
        assertEquals("0.25", zahlText(0.25f))
        assertEquals("10", zahlText(10f, 1))
        assertEquals("1,5", nurZahl("1,5 s"))
    }

    @Test
    fun `ohne Aenderung bleibt alles gleich, auch mit deutscher Systemsprache`() {
        val vorher = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val s = AppSettings(locationLat = 46.9512f, birdnetMinConf = 0.25f, exportSecPerCm = 1.818f, eventPrerollSec = 2.5f, windowWidth = 1234)
            val e = EinstellungenEntwurf(s)
            val neu = e.alsSettings(s, s.activeModelFilename)
            assertEquals(s, neu)
        } finally {
            Locale.setDefault(vorher)
        }
    }

    @Test
    fun `Eingabe mit Komma wird uebernommen, Basis liefert die uebrigen Felder`() {
        val s = AppSettings()
        val e = EinstellungenEntwurf(s)
        e.vorlauf = "2,5"
        e.breite = "46,95"
        val basis = s.copy(windowWidth = 900, lastProjectPath = "x.amsel.json")
        val neu = e.alsSettings(basis, "perch_v2.onnx")
        assertEquals(2.5f, neu.eventPrerollSec)
        assertEquals(46.95f, neu.locationLat)
        assertEquals(900, neu.windowWidth)
        assertEquals("x.amsel.json", neu.lastProjectPath)
        assertEquals("perch_v2.onnx", neu.activeModelFilename)
    }
}
