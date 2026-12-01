package ch.etasystems.amsel.core.classifier

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Modellwechsel waehrend einer Bestimmung (Befund A6 der Code-Pruefung). */
class AusleiheTest {

    private class Modell(val name: String) {
        @Volatile var geschlossen = false
    }

    @Test
    fun `unbenutzt wird sofort geschlossen`() {
        val a = Ausleihe<Modell> { it.geschlossen = true }
        val m = Modell("alt")
        a.ausmustern(m)
        assertTrue(m.geschlossen)
    }

    @Test
    fun `benutzt wird erst nach der letzten Rueckgabe geschlossen`() {
        val a = Ausleihe<Modell> { it.geschlossen = true }
        val m = Modell("alt")
        a.ausleihen(m); a.ausleihen(m)      // Scan und Schnell-Bestimmung
        a.ausmustern(m)                     // Modellwechsel
        assertEquals(false, m.geschlossen)
        a.zurueckgeben(m)
        assertEquals(false, m.geschlossen)
        a.zurueckgeben(m)
        assertTrue(m.geschlossen)
        assertEquals(0, a.benutzt(m))
    }

    @Test
    fun `nicht ausgemustert bleibt nach der Rueckgabe offen`() {
        val a = Ausleihe<Modell> { it.geschlossen = true }
        val m = Modell("aktuell")
        a.ausleihen(m); a.zurueckgeben(m)
        assertEquals(false, m.geschlossen)
    }

    @Test
    fun `parallel - nie geschlossen waehrend benutzt, genau einmal geschlossen`() {
        val schliessungen = AtomicInteger()
        val fehler = AtomicInteger()
        val a = Ausleihe<Modell> { it.geschlossen = true; schliessungen.incrementAndGet() }
        val m = Modell("alt")
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val ausgeliehen = CountDownLatch(8)
        repeat(8) {
            pool.execute {
                start.await()
                a.ausleihen(m)
                ausgeliehen.countDown()
                repeat(1000) { if (m.geschlossen) fehler.incrementAndGet() }
                a.zurueckgeben(m)
            }
        }
        start.countDown()
        ausgeliehen.await(10, TimeUnit.SECONDS)
        a.ausmustern(m)
        pool.shutdown()
        pool.awaitTermination(30, TimeUnit.SECONDS)
        assertEquals(0, fehler.get())
        assertEquals(1, schliessungen.get())
        assertTrue(m.geschlossen)
    }
}
