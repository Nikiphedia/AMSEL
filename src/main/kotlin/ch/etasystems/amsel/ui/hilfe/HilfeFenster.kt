package ch.etasystems.amsel.ui.hilfe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.AppVersion
import ch.etasystems.amsel.core.hilfe.Anleitung
import ch.etasystems.amsel.core.hilfe.Block
import ch.etasystems.amsel.core.hilfe.Kapitel
import ch.etasystems.amsel.core.hilfe.TextTeil
import ch.etasystems.amsel.ui.theme.AmselTheme

/** Womit das Hilfe-Fenster aufgeht. */
enum class HilfeSeite { ANLEITUNG, TASTEN, AENDERUNGEN }

private val TREFFER = Color(0x66FFC107)

/**
 * Hilfe in eigenem Fenster: die mitgelieferte Bedienungsanleitung (offline) mit Kapitelliste und
 * Suche, die Neuerungen der Version (aus dem Changelog) und ein Link auf die Online-Fassung.
 * Escape schliesst das Fenster.
 */
@Composable
fun HilfeFenster(start: HilfeSeite, onSchliessen: () -> Unit) {
    Window(
        onCloseRequest = onSchliessen,
        title = "AMSEL — Hilfe",
        state = rememberWindowState(size = DpSize(1100.dp, 800.dp)),
        onPreviewKeyEvent = { e ->
            if (e.key == Key.Escape && e.type == KeyEventType.KeyUp) { onSchliessen(); true } else false
        }
    ) {
        AmselTheme {
            Surface(Modifier.fillMaxSize()) { HilfeInhalt(start) }
        }
    }
}

@Composable
fun HilfeInhalt(start: HilfeSeite) {
    val anleitung = remember { Anleitung.ressource(Anleitung.RESSOURCE_ANLEITUNG)?.let { Anleitung.kapitel(it) }.orEmpty() }
    val aenderungen = remember {
        Anleitung.ressource(Anleitung.RESSOURCE_AENDERUNGEN)
            ?.let { Anleitung.kapitel(Anleitung.aenderungenZu(it, AppVersion.nummer)) }.orEmpty()
    }
    var seite by remember { mutableStateOf(if (start == HilfeSeite.AENDERUNGEN) HilfeSeite.AENDERUNGEN else HilfeSeite.ANLEITUNG) }
    var suche by remember { mutableStateOf("") }
    val alle = if (seite == HilfeSeite.AENDERUNGEN) aenderungen else anleitung
    val gefunden = remember(alle, suche) { Anleitung.suchen(alle, suche) }
    var gewaehlt by remember {
        mutableStateOf(
            if (start == HilfeSeite.TASTEN) anleitung.firstOrNull { "tastatur" in it.titel.lowercase() }?.nummer ?: 0
            // Anleitung: beim ersten Kapitel mit Inhalt beginnen (davor stehen nur Untertitel und Version)
            else anleitung.firstOrNull { it.bloecke.size > 3 }?.nummer ?: 0
        )
    }
    val kapitel = alle.firstOrNull { it.nummer == gewaehlt } ?: gefunden.firstOrNull() ?: alle.firstOrNull()
    // Suche: erstes passendes Kapitel zeigen, wenn das gewaehlte nicht passt
    LaunchedEffect(gefunden) {
        if (suche.isNotBlank() && gefunden.none { it.nummer == gewaehlt }) gefunden.firstOrNull()?.let { gewaehlt = it.nummer }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = seite != HilfeSeite.AENDERUNGEN, onClick = {
                seite = HilfeSeite.ANLEITUNG; gewaehlt = anleitung.firstOrNull { it.bloecke.size > 3 }?.nummer ?: 0
            },
                label = { Text("Bedienungsanleitung") })
            FilterChip(selected = seite == HilfeSeite.AENDERUNGEN, onClick = { seite = HilfeSeite.AENDERUNGEN; gewaehlt = 0 },
                label = { Text("Neu in ${AppVersion.nummer}") })
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = suche, onValueChange = { suche = it }, singleLine = true,
                placeholder = { Text("Suchen") }, modifier = Modifier.width(280.dp)
            )
            TextButton(onClick = { oeffneLink(Anleitung.ONLINE) }) { Text("Online öffnen") }
        }
        Spacer(Modifier.height(8.dp))
        if (alle.isEmpty()) {
            Text(
                "Die Anleitung ist in diesem Programmstand nicht enthalten. Online: ${Anleitung.ONLINE}",
                style = MaterialTheme.typography.bodyMedium
            )
            return@Column
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Kapitel
            LazyColumn(Modifier.width(260.dp).fillMaxHeight()) {
                items(gefunden, key = { it.nummer }) { k ->
                    Text(
                        k.titel, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                            .background(if (k.nummer == kapitel?.nummer) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { gewaehlt = k.nummer }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
                if (gefunden.isEmpty()) item { Text("Nichts gefunden", style = MaterialTheme.typography.bodySmall) }
            }
            VerticalDivider()
            // Inhalt
            if (kapitel != null) {
                val liste = rememberLazyListState()
                LaunchedEffect(kapitel.nummer, seite) { liste.scrollToItem(0) }
                SelectionContainer(Modifier.weight(1f)) {
                    LazyColumn(state = liste, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { Text(kapitel.titel, style = MaterialTheme.typography.headlineSmall) }
                        items(kapitel.bloecke) { b -> BlockAnzeige(b, suche) }
                        item {
                            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val i = alle.indexOf(kapitel)
                                if (i > 0) OutlinedButton(onClick = { gewaehlt = alle[i - 1].nummer }) { Text("← ${alle[i - 1].titel}", maxLines = 1) }
                                if (i in 0 until alle.size - 1) OutlinedButton(onClick = { gewaehlt = alle[i + 1].nummer }) { Text("${alle[i + 1].titel} →", maxLines = 1) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BlockAnzeige(b: Block, suche: String) {
    val typo = MaterialTheme.typography
    when (b) {
        is Block.Ueberschrift -> Text(
            b.text, style = if (b.ebene <= 3) typo.titleMedium else typo.titleSmall,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = if (b.ebene <= 3) 10.dp else 4.dp)
        )
        is Block.Absatz -> Text(alsText(b.teile, suche), style = typo.bodyMedium)
        is Block.Punkt -> Row(Modifier.padding(start = (12 + 16 * b.tiefe).dp)) {
            Text(b.marke, style = typo.bodyMedium, modifier = Modifier.width(24.dp))
            Text(alsText(b.teile, suche), style = typo.bodyMedium)
        }
        is Block.Tabelle -> Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            if (b.kopf.isNotEmpty()) TabellenZeile(b.kopf, suche, kopf = true)
            for (z in b.zeilen) { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant); TabellenZeile(z, suche, kopf = false) }
        }
        is Block.Code -> Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
            Text(b.text, fontFamily = FontFamily.Monospace, style = typo.bodySmall, modifier = Modifier.padding(8.dp))
        }
        Block.Trenner -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

@Composable
private fun TabellenZeile(zellen: List<List<TextTeil>>, suche: String, kopf: Boolean) {
    Row(Modifier.fillMaxWidth().background(if (kopf) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)) {
        for (z in zellen) {
            Text(
                alsText(if (kopf) z.map { it.copy(fett = true) } else z, suche),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/** Fliesstext mit fett, Code und hervorgehobenen Suchtreffern. */
private fun alsText(teile: List<TextTeil>, suche: String): AnnotatedString = buildAnnotatedString {
    val s = suche.trim()
    for (t in teile) {
        val stil = SpanStyle(
            fontWeight = if (t.fett) FontWeight.Bold else null,
            fontFamily = if (t.code) FontFamily.Monospace else null,
            background = if (t.code) Color(0x22FFFFFF) else Color.Unspecified
        )
        withStyle(stil) {
            if (s.isEmpty()) append(t.text) else {
                var i = 0
                while (i < t.text.length) {
                    val k = t.text.indexOf(s, i, ignoreCase = true)
                    if (k < 0) { append(t.text.substring(i)); break }
                    append(t.text.substring(i, k))
                    withStyle(SpanStyle(background = TREFFER)) { append(t.text.substring(k, k + s.length)) }
                    i = k + s.length
                }
            }
        }
    }
}

/** Link im Standardbrowser; ohne Browser still nichts. */
internal fun oeffneLink(url: String) {
    try { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) } catch (_: Exception) { }
}
