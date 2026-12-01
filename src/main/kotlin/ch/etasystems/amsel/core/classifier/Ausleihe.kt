package ch.etasystems.amsel.core.classifier

/**
 * Zaehlt, wer ein Objekt gerade benutzt (z.B. einen Klassifikator mit offener ONNX-Session).
 * [ausmustern] schliesst sofort, wenn niemand es benutzt, sonst nach der letzten Rueckgabe:
 * ein Modellwechsel darf keine Session schliessen, auf der noch ein Scan rechnet.
 */
class Ausleihe<T : Any>(private val schliessen: (T) -> Unit) {

    private val inBenutzung = HashMap<T, Int>()
    private val ausgemustert = HashSet<T>()

    @Synchronized
    fun ausleihen(k: T) {
        inBenutzung[k] = (inBenutzung[k] ?: 0) + 1
    }

    @Synchronized
    fun zurueckgeben(k: T) {
        val rest = (inBenutzung[k] ?: 1) - 1
        if (rest > 0) {
            inBenutzung[k] = rest
            return
        }
        inBenutzung.remove(k)
        if (ausgemustert.remove(k)) schliessen(k)
    }

    @Synchronized
    fun ausmustern(k: T) {
        if (k in inBenutzung) ausgemustert += k else schliessen(k)
    }

    /** Anzahl laufender Benutzungen (fuer Tests). */
    @Synchronized
    fun benutzt(k: T): Int = inBenutzung[k] ?: 0
}
