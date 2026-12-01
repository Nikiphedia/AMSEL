package ch.etasystems.amsel.ui.layout

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import java.util.concurrent.ConcurrentHashMap

/**
 * Merkt sich, ob gerade ein Textfeld im Hauptfenster den Fokus hat.
 * Die globalen Tastenkuerzel (Ziffern, Leertaste, L, Pfeile, Entf) ruhen dann,
 * damit Tippen in einem Feld nicht die Wiedergabe oder die Panels umschaltet.
 */
object TextEingabeFokus {
    private val aktiv: MutableSet<Any> = ConcurrentHashMap.newKeySet()

    /** true, solange ein markiertes Textfeld den Fokus hat. */
    val tipptGerade: Boolean get() = aktiv.isNotEmpty()

    internal fun setze(schluessel: Any, fokus: Boolean) {
        if (fokus) aktiv.add(schluessel) else aktiv.remove(schluessel)
    }
}

/** Markiert ein Textfeld fuer [TextEingabeFokus]. Verschwindet das Feld mit Fokus, wird es ausgetragen. */
fun Modifier.textEingabe(): Modifier = composed {
    val schluessel = remember { Any() }
    DisposableEffect(schluessel) {
        onDispose { TextEingabeFokus.setze(schluessel, false) }
    }
    onFocusChanged { TextEingabeFokus.setze(schluessel, it.isFocused || it.hasFocus) }
}
