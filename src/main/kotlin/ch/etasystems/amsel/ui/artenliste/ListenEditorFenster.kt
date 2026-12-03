package ch.etasystems.amsel.ui.artenliste

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import ch.etasystems.amsel.core.annotation.Annotation
import ch.etasystems.amsel.core.artenliste.ArtImAbgleich
import ch.etasystems.amsel.core.artenliste.ListenAbgleich
import ch.etasystems.amsel.data.ArtAngaben
import ch.etasystems.amsel.data.EigeneArtenlisten
import ch.etasystems.amsel.data.EigeneListe
import ch.etasystems.amsel.data.ListenSaison
import ch.etasystems.amsel.data.RegionSetRegistry
import ch.etasystems.amsel.data.SettingsStore
import ch.etasystems.amsel.data.SpeciesRegistry
import ch.etasystems.amsel.data.Zeitraum
import ch.etasystems.amsel.ui.compare.CompareViewModel
import ch.etasystems.amsel.ui.compare.Dateidialog
import ch.etasystems.amsel.ui.theme.AmselTheme
import kotlinx.coroutines.launch

/**
 * Listeneditor in eigenem Fenster: Artenlisten (Format v4, gemeinsam mit PIROL) anlegen, aus
 * mitgelieferten kopieren, importieren, bearbeiten (Kopfdaten, je Art Saison, Name, Bemerkung,
 * Tiergruppe), pruefen wie der PIROL-Editor, speichern, exportieren und als Artfilter verwenden.
 * Listen im PIROL-Ordner (`lists/` oder Listen-Repo) werden direkt dort bearbeitet. Die Liste in Arbeit laesst sich jederzeit gegen die Erkennungen der Aufnahme
 * bzw. des Projekts pruefen (auch ungespeichert), mit Saison nach dem Aufnahmedatum.
 */
@Composable
fun ListenEditorFenster(viewModel: CompareViewModel, onSchliessen: () -> Unit) {
    // Schliessen mit ungespeicherten Aenderungen fragt nach (im Inhalt)
    var schliessenAngefragt by remember { mutableStateOf(0) }
    Window(
        onCloseRequest = { schliessenAngefragt++ },
        title = "AMSEL — Artenlisten",
        state = rememberWindowState(size = DpSize(1300.dp, 840.dp))
    ) {
        AmselTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                EditorInhalt(viewModel, schliessenAngefragt, onSchliessen)
            }
        }
    }
}

/**
 * Auswahl links: bearbeitbare Liste ([eigen], [id] ohne Praefix; [pirol] = im PIROL-Ordner) oder
 * mitgelieferte (nur lesen, Set-ID).
 */
private data class Auswahl(val id: String, val eigen: Boolean, val pirol: Boolean = false)

@Composable
private fun EditorInhalt(viewModel: CompareViewModel, schliessenAngefragt: Int, onSchliessen: () -> Unit) {
    val scope = rememberCoroutineScope()
    val einstellungen = remember { SettingsStore.load() }
    val sprache = when (einstellungen.speciesLanguage) {
        "EN" -> "en"
        "SCIENTIFIC" -> "scientific"
        else -> "de"
    }
    fun anzeige(art: String): String {
        val wiss = art.replace('_', ' ')
        if (sprache == "scientific") return wiss
        val name = SpeciesRegistry.getDisplayName(art, sprache)
        return if (name == wiss) wiss else "$name ($wiss)"
    }

    val mitgeliefert = remember { RegionSetRegistry.loadSets().filter { !it.eigen && it.species.isNotEmpty() } }
    var eigene by remember { mutableStateOf(RegionSetRegistry.eigeneListen()) }
    var pirolListen by remember { mutableStateOf(RegionSetRegistry.pirolListen()) }
    var pirolOrdner by remember { mutableStateOf(RegionSetRegistry.pirolOrdner()) }
    var aktiverFilter by remember { mutableStateOf(einstellungen.activeRegionSet) }
    var saisonBeachten by remember { mutableStateOf(einstellungen.saisonBeachten) }

    var auswahl by remember { mutableStateOf<Auswahl?>(eigene.firstOrNull()?.let { Auswahl(it.id, true) }) }
    // Liste in Arbeit (nur eigene); bei mitgelieferter null
    var arbeit by remember { mutableStateOf<EigeneListe?>(eigene.firstOrNull()) }
    var geaendert by remember { mutableStateOf(false) }
    var meldung by remember {
        // Artfilter auf eine Liste, die es nicht mehr gibt: der Scan filtert dann nicht (still), deshalb melden
        val filterFehlt = einstellungen.activeRegionSet.takeIf { it != "all" && RegionSetRegistry.getSet(it) == null }
            ?.let { "Artfilter \"$it\" gibt es nicht mehr, der Scan filtert nicht" }
        mutableStateOf((listOfNotNull(filterFehlt) + RegionSetRegistry.eigeneHinweise + RegionSetRegistry.pirolHinweise).joinToString("; "))
    }
    // Ergebnis von "Liste prüfen" (Dialog)
    var pruefHinweise by remember { mutableStateOf<List<String>?>(null) }

    // Rueckfrage bei ungespeicherten Aenderungen: auszufuehrende Aktion danach
    var rueckfrage by remember { mutableStateOf<(() -> Unit)?>(null) }
    var loeschFrage by remember { mutableStateOf(false) }
    // Dialog fuer eine Art der Liste in Arbeit (Saison, Name, Bemerkung, Tiergruppe)
    var saisonFuer by remember { mutableStateOf<String?>(null) }

    /** Bearbeitbare Liste zur Auswahl (eigener Ordner oder PIROL-Ordner). */
    fun bearbeitbar(a: Auswahl): EigeneListe? =
        if (!a.eigen) null else (if (a.pirol) pirolListen else eigene).firstOrNull { it.id == a.id }

    fun arten(): List<String> = when {
        arbeit != null -> arbeit!!.arten
        auswahl != null -> mitgeliefert.firstOrNull { it.id == auswahl!!.id }?.species?.sorted().orEmpty()
        else -> emptyList()
    }
    fun setIdDerAuswahl(): String? = auswahl?.let { if (it.eigen) EigeneArtenlisten.PRAEFIX + it.id else it.id }

    fun speichern(): Boolean {
        val a = arbeit ?: return true
        if (a.arten.isEmpty()) { meldung = "Eine Liste braucht mindestens eine Art (sonst liest PIROL sie nicht)"; return false }
        return try {
            val imPirol = auswahl?.pirol == true
            if (imPirol) {
                RegionSetRegistry.pirolSpeichern(a)
                pirolListen = RegionSetRegistry.pirolListen()
                arbeit = pirolListen.firstOrNull { it.id == a.id }
            } else {
                RegionSetRegistry.eigeneSpeichern(a)
                eigene = RegionSetRegistry.eigeneListen()
                arbeit = eigene.firstOrNull { it.id == a.id }
            }
            geaendert = false
            meldung = "Gespeichert: ${a.name} (${a.arten.size} Arten" + (if (a.hatSaison) ", mit Saison" else "") + ")" +
                (arbeit?.datei?.let { " in ${it.path}" } ?: "")
            true
        } catch (e: Exception) {
            meldung = "Speichern fehlgeschlagen: ${e.message}"
            false
        }
    }

    fun mitRueckfrage(aktion: () -> Unit) {
        if (geaendert) rueckfrage = aktion else aktion()
    }

    fun waehle(neu: Auswahl) = mitRueckfrage {
        auswahl = neu
        arbeit = bearbeitbar(neu)
        geaendert = false
    }

    /** Neue Liste im eigenen Ordner; [vorlage]: Kopfdaten und Angaben je Art uebernehmen (Kopieren). */
    fun neueListe(
        name: String, artenListe: Collection<String>, saison: Map<String, List<Zeitraum>> = emptyMap(), vorlage: EigeneListe? = null
    ) = mitRueckfrage {
        val id = EigeneArtenlisten.neueId(name, eigene.map { it.id } + pirolListen.map { it.id } + mitgeliefert.map { it.id })
        val neu = EigeneListe(id = id, name = name, arten = EigeneArtenlisten.bereinigen(artenListe), saison = saison)
        arbeit = if (vorlage == null) neu else neu.copy(
            beschreibung = vorlage.beschreibung, autor = vorlage.autor, gruppe = vorlage.gruppe, quelle = vorlage.quelle,
            angaben = vorlage.angaben,
            // unbekannte Felder (taxonomy, license ...) mitnehmen, aber nicht ID und Erstellungsdatum
            roh = vorlage.roh?.let { kotlinx.serialization.json.JsonObject(it.filterKeys { k -> k != "id" && k != "created" }) }
        )
        auswahl = Auswahl(id, true)
        geaendert = true
        meldung = "Neue Liste, noch nicht gespeichert"
    }

    fun aendere(neueArten: Collection<String>) {
        val a = arbeit ?: return
        arbeit = a.mitArten(neueArten)
        geaendert = true
    }

    // Zuletzt hinzugefuegte bzw. gesuchte Art: die Liste springt dorthin und hebt sie hervor
    var hervor by remember { mutableStateOf<String?>(null) }
    fun hinzu(art: String) {
        val a = arbeit ?: return
        val name = EigeneArtenlisten.normalisieren(art)
        if (name !in a.arten) aendere(a.arten + name)
        hervor = name
    }

    LaunchedEffect(schliessenAngefragt) {
        if (schliessenAngefragt > 0) mitRueckfrage(onSchliessen)
    }

    // Abgleich: Erkennungen und ihr Datum werden auf Knopfdruck geholt, das Ergebnis folgt der Liste in Arbeit
    var nurAktiveDatei by remember { mutableStateOf(true) }
    var verworfeneIgnorieren by remember { mutableStateOf(true) }
    var erkennungen by remember { mutableStateOf<List<Annotation>?>(null) }
    var datum by remember { mutableStateOf<(Annotation) -> Pair<Int, Int>?>({ null }) }
    val artenJetzt = arten()
    val saisonJetzt = arbeit?.saison.orEmpty()
    val abgleich = remember(artenJetzt, saisonJetzt, erkennungen, verworfeneIgnorieren, datum) {
        erkennungen?.let { ListenAbgleich.abgleichen(artenJetzt, it, verworfeneIgnorieren, saison = saisonJetzt, datum = datum) }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {

            // ===== Links: Listen =====
            Column(Modifier.width(260.dp).fillMaxHeight()) {
                Text("Eigene Listen", style = MaterialTheme.typography.titleSmall)
                LazyColumn(Modifier.weight(1f)) {
                    if (eigene.isEmpty() && arbeit == null) {
                        item { Text("Noch keine. Neu anlegen, eine mitgelieferte kopieren oder importieren.", style = MaterialTheme.typography.bodySmall) }
                    }
                    // Neue, noch nicht gespeicherte Liste oben zeigen
                    val ungespeichert = arbeit?.takeIf { a -> auswahl?.pirol != true && eigene.none { it.id == a.id } }
                    if (ungespeichert != null) {
                        item { ListenZeile("${ungespeichert.name} *", true, false) {} }
                    }
                    items(eigene, key = { "e_" + it.id }) { l ->
                        ListenZeile(
                            l.name + (if (l.hatSaison) "  (Saison)" else "") + if (geaendert && arbeit?.id == l.id && auswahl?.pirol != true) " *" else "",
                            gewaehlt = auswahl?.id == l.id && auswahl?.eigen == true && auswahl?.pirol != true,
                            istFilter = aktiverFilter == l.setId
                        ) { waehle(Auswahl(l.id, true)) }
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        Text("PIROL-Ordner", style = MaterialTheme.typography.titleSmall)
                        Text(
                            pirolOrdner?.path ?: "Keiner gewählt: Ordner lists/ von PIROL oder das Listen-Repo wählen; die Listen werden dort bearbeitet",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                mitRueckfrage {
                                    scope.launch {
                                        val o = Dateidialog.oeffnen(titel = "PIROL-Ordner mit Artenlisten", startOrdner = pirolOrdner, ordnerErlaubt = true)
                                            .firstOrNull()?.let { if (it.isDirectory) it else it.absoluteFile.parentFile } ?: return@launch
                                        RegionSetRegistry.pirolOrdnerSetzen(o)
                                        SettingsStore.save(SettingsStore.load().copy(pirolListenOrdner = o.absolutePath))
                                        pirolOrdner = RegionSetRegistry.pirolOrdner()
                                        pirolListen = RegionSetRegistry.pirolListen()
                                        if (auswahl?.pirol == true) { auswahl = null; arbeit = null; geaendert = false }
                                        meldung = "${pirolListen.size} Liste(n) im PIROL-Ordner" +
                                            (if (RegionSetRegistry.pirolHinweise.isNotEmpty()) ": " + RegionSetRegistry.pirolHinweise.joinToString("; ") else "")
                                    }
                                }
                            }) { Text(if (pirolOrdner == null) "Wählen..." else "Anderer...") }
                            if (pirolOrdner != null) TextButton(onClick = {
                                mitRueckfrage {
                                    RegionSetRegistry.pirolNeuLaden()
                                    pirolListen = RegionSetRegistry.pirolListen()
                                    auswahl?.takeIf { it.pirol }?.let { arbeit = bearbeitbar(it) }
                                    geaendert = false
                                    meldung = "${pirolListen.size} Liste(n) im PIROL-Ordner neu gelesen"
                                }
                            }) { Text("Neu lesen") }
                        }
                    }
                    val ungespeichertPirol = arbeit?.takeIf { a -> auswahl?.pirol == true && pirolListen.none { it.id == a.id } }
                    if (ungespeichertPirol != null) item { ListenZeile("${ungespeichertPirol.name} *", true, false) {} }
                    items(pirolListen, key = { "p_" + it.id }) { l ->
                        ListenZeile(
                            l.name + (if (l.hatSaison) "  (Saison)" else "") + if (geaendert && arbeit?.id == l.id && auswahl?.pirol == true) " *" else "",
                            gewaehlt = auswahl?.id == l.id && auswahl?.pirol == true,
                            istFilter = aktiverFilter == l.setId && eigene.none { it.id == l.id }
                        ) { waehle(Auswahl(l.id, true, pirol = true)) }
                    }
                    item { Spacer(Modifier.height(8.dp)); Text("Mitgeliefert", style = MaterialTheme.typography.titleSmall) }
                    items(mitgeliefert, key = { "m_" + it.id }) { s ->
                        ListenZeile(s.nameDe, gewaehlt = auswahl?.id == s.id && auswahl?.eigen == false, istFilter = aktiverFilter == s.id) {
                            waehle(Auswahl(s.id, false))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = { neueListe("Neue Liste", emptyList()) }) { Text("Neu") }
                    OutlinedButton(
                        onClick = {
                            val name = arbeit?.name ?: mitgeliefert.firstOrNull { it.id == auswahl?.id }?.nameDe ?: "Liste"
                            neueListe("Kopie von $name", arten(), arbeit?.saison.orEmpty(), vorlage = arbeit)
                        },
                        enabled = auswahl != null
                    ) { Text("Kopieren") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = {
                        mitRueckfrage {
                            scope.launch {
                                val dateien = Dateidialog.oeffnen(
                                    "Artenliste importieren (PIROL, Listen-Editor)", RegionSetRegistry.eigenerOrdner(),
                                    listOf(Dateidialog.Filter("Artenliste (*.json)", listOf("json")))
                                )
                                val datei = dateien.firstOrNull() ?: return@launch
                                meldung = try {
                                    val r = RegionSetRegistry.eigeneImportieren(datei)
                                    eigene = RegionSetRegistry.eigeneListen()
                                    r.listen.firstOrNull()?.let { l -> auswahl = Auswahl(l.id, true); arbeit = eigene.firstOrNull { it.id == l.id }; geaendert = false }
                                    if (r.listen.isEmpty()) "Import: ${r.fehler ?: "keine Liste"}"
                                    else "Importiert: ${r.listen.joinToString { it.name }}" + (if (r.hinweise.isNotEmpty()) " (${r.hinweise.joinToString("; ")})" else "")
                                } catch (e: Exception) { "Import fehlgeschlagen: ${e.message}" }
                            }
                        }
                    }) { Text("Importieren") }
                    OutlinedButton(onClick = {
                        val o = RegionSetRegistry.eigenerOrdner() ?: return@OutlinedButton
                        try { o.mkdirs(); java.awt.Desktop.getDesktop().open(o) } catch (e: Exception) { meldung = "Ordner: ${e.message}" }
                    }) { Text("Ordner") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(
                        onClick = {
                            val a = arbeit ?: return@OutlinedButton
                            scope.launch {
                                val ziel = Dateidialog.speichern(
                                    titel = "Artenliste exportieren (z.B. in den Ordner lists/ von PIROL)",
                                    vorschlag = java.io.File(pirolOrdner ?: RegionSetRegistry.eigenerOrdner() ?: java.io.File("."), "${a.id}.json"),
                                    filter = listOf(Dateidialog.Filter("Artenliste (*.json)", listOf("json")))
                                ) ?: return@launch
                                var datei = ziel.datei
                                if (!datei.name.endsWith(".json", ignoreCase = true)) datei = java.io.File(datei.path + ".json")
                                meldung = try {
                                    EigeneArtenlisten.exportieren(datei, a)
                                    if (pirolOrdner != null) { RegionSetRegistry.pirolNeuLaden(); pirolListen = RegionSetRegistry.pirolListen() }
                                    "Exportiert: ${datei.path}" + if (datei.nameWithoutExtension != a.id) " (Dateiname weicht von der ID ${a.id} ab)" else ""
                                } catch (e: Exception) { "Export fehlgeschlagen: ${e.message}" }
                            }
                        },
                        enabled = arbeit != null && arbeit?.arten?.isNotEmpty() == true
                    ) { Text("Exportieren...") }
                    OutlinedButton(
                        onClick = { loeschFrage = true },
                        // Liste aus einer Sammeldatei: AMSEL loescht keine Sammeldatei (sie enthaelt weitere Listen)
                        enabled = arbeit != null && arbeit?.sammeldatei != true &&
                            (if (auswahl?.pirol == true) pirolListen else eigene).any { it.id == arbeit?.id }
                    ) { Text("Löschen") }
                }
            }

            // ===== Mitte: Liste in Arbeit =====
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val a = arbeit
                if (a != null) {
                    // Kopfdaten: hoechstens ein Drittel der Hoehe, sonst bleibt fuer die Artenliste nichts
                    Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = a.name, onValueChange = { arbeit = a.copy(name = it); geaendert = true },
                        label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = a.beschreibung, onValueChange = { arbeit = a.copy(beschreibung = it); geaendert = true },
                        label = { Text("Beschreibung") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    var mehrKopf by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { mehrKopf = !mehrKopf }) {
                            Text((if (mehrKopf) "▾ " else "▸ ") + "Weitere Angaben", maxLines = 1)
                        }
                        Text("ID ${a.id}" + (a.datei?.let { "  ·  ${it.name}" + if (a.sammeldatei) " (Sammeldatei, gespeichert wird ${a.id}.json)" else "" } ?: ""), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
                    }
                    if (mehrKopf) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = a.nameEn, onValueChange = { arbeit = a.copy(nameEn = it); geaendert = true },
                                label = { Text("Name englisch") }, placeholder = { Text(a.name) }, singleLine = true, modifier = Modifier.weight(1f)
                            )
                            TiergruppeWahl(a.gruppe, mitLeer = false) { arbeit = a.copy(gruppe = it); geaendert = true }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = a.autor, onValueChange = { arbeit = a.copy(autor = it); geaendert = true },
                                label = { Text("Autor") }, singleLine = true, modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = a.quelle, onValueChange = { arbeit = a.copy(quelle = it); geaendert = true },
                                label = { Text("Quelle") }, placeholder = { Text("Atlas, Rote Liste ...") }, singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    }
                    ArtHinzufuegen(sprache, vorhanden = a.arten.toSet()) { neu -> hinzu(neu) }
                } else if (auswahl != null) {
                    val s = mitgeliefert.firstOrNull { it.id == auswahl!!.id }
                    Text(s?.nameDe.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text(s?.descriptionDe.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    Text("Mitgeliefert, nur lesen. Zum Bearbeiten kopieren.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                } else {
                    Text("Links eine Liste wählen oder neu anlegen.")
                }

                var suche by remember { mutableStateOf("") }
                val alle = arten()
                val sichtbar = remember(alle, suche, sprache) {
                    if (suche.isBlank()) alle else alle.filter { anzeige(it).contains(suche, ignoreCase = true) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${alle.size} Arten", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
                    OutlinedTextField(
                        value = suche, onValueChange = { suche = it }, singleLine = true,
                        placeholder = { Text("In der Liste suchen") }, modifier = Modifier.weight(1f)
                    )
                }
                val listenZustand = rememberLazyListState()
                LaunchedEffect(hervor, sichtbar) {
                    val i = sichtbar.indexOf(hervor)
                    if (i >= 0) listenZustand.animateScrollToItem(maxOf(0, i - 3))
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listenZustand) {
                    items(sichtbar, key = { it }) { art ->
                        val zr = a?.saison?.get(art).orEmpty()
                        val ang = a?.angaben?.get(art)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(30.dp)
                            .background(if (art == hervor) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { hervor = art }) {
                            Text(anzeige(art), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (ang != null && !ang.leer) {
                                Text(
                                    listOfNotNull(ang.name.takeIf { it.isNotBlank() }, ang.gruppe.takeIf { it.isNotBlank() },
                                        ang.bemerkung.takeIf { it.isNotBlank() }?.let { "\"$it\"" }).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 220.dp).clickable { saisonFuer = art }.padding(horizontal = 4.dp)
                                )
                            }
                            if (a != null) {
                                Text(if (zr.isEmpty()) "ganzjährig" else zr.joinToString(", ") { it.text() },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (zr.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { saisonFuer = art }.padding(horizontal = 6.dp))
                                IconButton(onClick = { saisonFuer = art }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Edit, "Saison, Name, Bemerkung", modifier = Modifier.size(14.dp))
                                }
                                IconButton(onClick = { aendere(a.arten - art) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, "Entfernen", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { speichern() }, enabled = arbeit != null && geaendert) { Text("Speichern") }
                    OutlinedButton(onClick = {
                        val a = arbeit ?: return@OutlinedButton
                        pruefHinweise = EigeneArtenlisten.pruefen(a) { art -> SpeciesRegistry.getSpecies(art.replace('_', ' ')) != null }
                    }, enabled = arbeit != null) { Text("Liste prüfen") }
                    val setId = setIdDerAuswahl()
                    val gespeichert = setId != null && (auswahl?.eigen == false ||
                        (if (auswahl?.pirol == true) pirolListen else eigene).any { it.id == auswahl?.id })
                    OutlinedButton(
                        onClick = {
                            if (setId != null) {
                                SettingsStore.save(SettingsStore.load().copy(activeRegionSet = setId))
                                aktiverFilter = setId
                                meldung = "Artfilter für den Scan: ${arbeit?.name ?: mitgeliefert.firstOrNull { it.id == setId }?.nameDe}"
                            }
                        },
                        enabled = gespeichert && aktiverFilter != setId
                    ) { Text(if (setId != null && aktiverFilter == setId) "Ist Artfilter" else "Als Artfilter verwenden") }
                    if (aktiverFilter != "all") {
                        TextButton(onClick = {
                            SettingsStore.save(SettingsStore.load().copy(activeRegionSet = "all"))
                            aktiverFilter = "all"
                            meldung = "Artfilter aus: alle Arten"
                        }) { Text("Filter aus") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = saisonBeachten, onCheckedChange = {
                        saisonBeachten = it
                        SettingsStore.save(SettingsStore.load().copy(saisonBeachten = it))
                    })
                    Text("Saison beim Scan beachten (Art ausserhalb ihrer Zeiträume wird ausgefiltert; Datum aus den Aufnahme-Metadaten)",
                        style = MaterialTheme.typography.bodySmall)
                }
            }

            // ===== Rechts: Abgleich gegen Aufnahme =====
            Column(Modifier.weight(1.2f).fillMaxHeight()) {
                Text("Gegen Aufnahme prüfen", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = nurAktiveDatei, onClick = { nurAktiveDatei = true; erkennungen = null },
                        label = { Text("Aktive Aufnahme") })
                    FilterChip(selected = !nurAktiveDatei, onClick = { nurAktiveDatei = false; erkennungen = null },
                        label = { Text("Ganzes Projekt") })
                    Checkbox(checked = verworfeneIgnorieren, onCheckedChange = { verworfeneIgnorieren = it })
                    Text("Verworfene zählen nicht", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        val e = viewModel.erkennungenFuerAbgleich(nurAktiveDatei)
                        val d = viewModel.erkennungsDatum()
                        datum = d
                        erkennungen = e
                        val ohneDatum = e.count { d(it) == null }
                        meldung = if (e.isEmpty()) "Keine Erkennungen geladen" else "${e.size} Erkennungen geprüft" +
                            (if (ohneDatum > 0 && saisonJetzt.isNotEmpty()) ", $ohneDatum ohne Aufnahmedatum (Saison nicht geprüft)" else "")
                    },
                    enabled = auswahl != null
                ) { Text(if (erkennungen == null) "Prüfen" else "Neu prüfen") }

                val ab = abgleich
                if (ab == null) {
                    Text("Prüft die Liste in Arbeit (auch ungespeichert) gegen die Erkennungen im Hauptfenster. " +
                        "Die Saison wird mit dem Datum der Aufnahme (Metadaten) geprüft.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        item { Abschnitt("Erkannt, aber nicht auf der Liste (${ab.nichtAufListe.size})", Color(0xFFFFA000)) }
                        items(ab.nichtAufListe, key = { "n_" + it.art }) { t ->
                            TrefferZeile(anzeige(t.art), t, null, onZeigen = { viewModel.zeigeAnnotation(t.besteId) },
                                aktion = if (arbeit != null) ({ hinzu(t.art) }) else null, aktionHinzu = true)
                        }
                        if (ab.ausserhalbSaison.isNotEmpty()) {
                            item { Abschnitt("Auf der Liste, aber ausserhalb der Saison erkannt (${ab.ausserhalbSaison.size})", Color(0xFFE57373)) }
                            items(ab.ausserhalbSaison, key = { "s_" + it.art }) { t ->
                                TrefferZeile(anzeige(t.art), t, saisonJetzt[t.art].orEmpty().joinToString(", ") { it.text() },
                                    onZeigen = { viewModel.zeigeAnnotation(t.besteId) },
                                    aktion = if (arbeit != null) ({ saisonFuer = t.art }) else null, aktionHinzu = false, aktionSaison = true)
                            }
                        }
                        item { Abschnitt("Erkannt und auf der Liste (${ab.aufListe.size})", Color(0xFF4CAF50)) }
                        items(ab.aufListe, key = { "a_" + it.art }) { t ->
                            TrefferZeile(anzeige(t.art), t, null, onZeigen = { viewModel.zeigeAnnotation(t.besteId) }, aktion = null, aktionHinzu = false)
                        }
                        item { Abschnitt("Auf der Liste, nicht erkannt (${ab.nichtErkannt.size})", MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(ab.nichtErkannt, key = { "e_$it" }) { art ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(26.dp)) {
                                Text(anzeige(art), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (arbeit != null) {
                                    IconButton(onClick = { aendere(arbeit!!.arten - art) }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Default.Close, "Von der Liste entfernen", modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(meldung, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp), maxLines = 3)
    }

    saisonFuer?.let { art ->
        val a = arbeit
        if (a == null) { saisonFuer = null } else {
            SaisonDialog(
                titel = anzeige(art),
                zeitraeume = a.saison[art].orEmpty(),
                angaben = a.angaben[art] ?: ArtAngaben(),
                listenGruppe = a.gruppe,
                onAbbrechen = { saisonFuer = null },
                onUebernehmen = { neu, ang ->
                    val cur = arbeit
                    if (cur != null) {
                        arbeit = cur.copy(
                            saison = if (neu.isEmpty()) cur.saison - art else cur.saison + (art to neu),
                            angaben = if (ang.leer) cur.angaben - art else cur.angaben + (art to ang)
                        )
                        geaendert = true
                    }
                    saisonFuer = null
                }
            )
        }
    }

    pruefHinweise?.let { h ->
        AlertDialog(
            onDismissRequest = { pruefHinweise = null },
            title = { Text(if (h.isEmpty()) "Liste geprüft: keine Hinweise" else "Liste geprüft: ${h.size} Hinweis(e)") },
            text = {
                if (h.isEmpty()) Text("Schreibweise, Arten und Tiergruppen passen.")
                else LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(h) { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                }
            },
            confirmButton = { Button(onClick = { pruefHinweise = null }) { Text("OK") } }
        )
    }

    rueckfrage?.let { weiter ->
        AlertDialog(
            onDismissRequest = { rueckfrage = null },
            title = { Text("Änderungen speichern?") },
            text = { Text("Die Liste \"${arbeit?.name}\" hat ungespeicherte Änderungen.") },
            confirmButton = {
                Button(onClick = { rueckfrage = null; if (speichern()) weiter() }) { Text("Speichern") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        // gespeicherten Stand wieder herstellen (neue, ungespeicherte Liste: weg)
                        rueckfrage = null; geaendert = false; arbeit = auswahl?.let { bearbeitbar(it) }; weiter()
                    }) { Text("Verwerfen") }
                    TextButton(onClick = { rueckfrage = null }) { Text("Abbrechen") }
                }
            }
        )
    }

    if (loeschFrage) {
        val a = arbeit
        AlertDialog(
            onDismissRequest = { loeschFrage = false },
            title = { Text("Liste löschen?") },
            text = { Text("\"${a?.name}\" (Datei ${a?.datei?.path ?: "${a?.id}.json"}) wird endgültig gelöscht. Das lässt sich nicht rückgängig machen.") },
            confirmButton = {
                Button(onClick = {
                    loeschFrage = false
                    if (a != null) {
                        try {
                            val ok = if (auswahl?.pirol == true) {
                                RegionSetRegistry.pirolLoeschen(a).also { pirolListen = RegionSetRegistry.pirolListen() }
                            } else {
                                RegionSetRegistry.eigeneLoeschen(a.id).also { eigene = RegionSetRegistry.eigeneListen() }
                            }
                            if (!ok) { meldung = "Nicht gelöscht: ${a.datei?.path ?: a.id} (Datei fehlt oder ist gesperrt)"; return@Button }
                            if (aktiverFilter == a.setId) {
                                SettingsStore.save(SettingsStore.load().copy(activeRegionSet = "all"))
                                aktiverFilter = "all"
                            }
                            arbeit = null; auswahl = null; geaendert = false
                            meldung = "Gelöscht: ${a.name}"
                        } catch (e: Exception) {
                            meldung = "Löschen fehlgeschlagen: ${e.message}"
                        }
                    }
                }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { loeschFrage = false }) { Text("Abbrechen") } }
        )
    }
}

/**
 * Angaben zu einer Art: Saison (Monate antippen, zusammenhaengende werden ein Zeitraum, auch ueber
 * den Jahreswechsel, oder Zeitraeume als Text, z.B. "04-20..08-31, 11..02"; leer = ganzjaehrig),
 * Name in der Liste, Bemerkung und abweichende Tiergruppe (v4 species_info).
 */
@Composable
private fun SaisonDialog(
    titel: String, zeitraeume: List<Zeitraum>, angaben: ArtAngaben, listenGruppe: String,
    onAbbrechen: () -> Unit, onUebernehmen: (List<Zeitraum>, ArtAngaben) -> Unit
) {
    var text by remember { mutableStateOf(ListenSaison.schreiben(zeitraeume)) }
    var name by remember { mutableStateOf(angaben.name) }
    var bemerkung by remember { mutableStateOf(angaben.bemerkung) }
    var gruppe by remember { mutableStateOf(angaben.gruppe) }
    val (gelesen, fehler) = ListenSaison.lesen(text)
    val monate = gelesen?.let { ListenSaison.monate(it) }.orEmpty()
    AlertDialog(
        onDismissRequest = onAbbrechen,
        title = { Text(titel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Saison: Monate antippen", style = MaterialTheme.typography.bodySmall)
                for (reihe in listOf(1..6, 7..12)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (m in reihe) {
                            FilterChip(
                                selected = m in monate,
                                onClick = {
                                    val neu = if (m in monate) monate - m else monate + m
                                    text = ListenSaison.schreiben(ListenSaison.ausMonaten(neu))
                                },
                                label = { Text(ListenSaison.monatsName(m)) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text("Zeiträume (MM oder MM-TT), z.B. 04-20..08-31, 11..02") },
                    isError = fehler != null, modifier = Modifier.fillMaxWidth()
                )
                Text(
                    when {
                        fehler != null -> "Ungültig: $fehler"
                        gelesen.isNullOrEmpty() -> "Leer = ganzjährig"
                        else -> gelesen.joinToString(", ") { it.text() }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (fehler != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Name in der Liste (nur Rückfall, z.B. für Nicht-Vögel)") }, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bemerkung, onValueChange = { bemerkung = it }, singleLine = true,
                    label = { Text("Bemerkung") }, modifier = Modifier.fillMaxWidth()
                )
                TiergruppeWahl(gruppe, mitLeer = true, leerText = "wie die Liste ($listenGruppe)") { gruppe = it }
            }
        },
        confirmButton = {
            Button(
                onClick = { gelesen?.let { onUebernehmen(it, ArtAngaben(name.trim(), bemerkung.trim(), gruppe.trim())) } },
                enabled = fehler == null
            ) { Text("Übernehmen") }
        },
        dismissButton = { TextButton(onClick = onAbbrechen) { Text("Abbrechen") } }
    )
}

/** Tiergruppe aus dem Vokabular (v4, 3.4); ein anderer Wert aus der Datei bleibt waehlbar. */
@Composable
private fun TiergruppeWahl(wert: String, mitLeer: Boolean, leerText: String = "", onWahl: (String) -> Unit) {
    var offen by remember { mutableStateOf(false) }
    val vokabular = EigeneArtenlisten.TIERGRUPPEN
    val anzeige = when {
        wert.isBlank() -> leerText
        else -> vokabular.firstOrNull { it.first == wert }?.let { "${it.second} (${it.first})" } ?: "$wert (unbekannt)"
    }
    Box {
        OutlinedButton(onClick = { offen = true }) { Text("Tiergruppe: $anzeige ▾", style = MaterialTheme.typography.labelMedium) }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            if (mitLeer) DropdownMenuItem(text = { Text(leerText) }, onClick = { onWahl(""); offen = false })
            for ((k, n) in vokabular) DropdownMenuItem(text = { Text("$n ($k)") }, onClick = { onWahl(k); offen = false })
            if (wert.isNotBlank() && vokabular.none { it.first == wert }) {
                DropdownMenuItem(text = { Text("$wert (aus der Datei)") }, onClick = { offen = false })
            }
        }
    }
}

@Composable
private fun ListenZeile(text: String, gewaehlt: Boolean, istFilter: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .background(if (gewaehlt) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        if (istFilter) Text("Filter", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Abschnitt(text: String, farbe: Color) {
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = farbe,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

/** Eine erkannte Art: Name, Anzahl mit Status, beste Konfidenz; Klick zeigt die beste Erkennung. */
@Composable
private fun TrefferZeile(
    name: String, t: ArtImAbgleich, saisonText: String?, onZeigen: () -> Unit,
    aktion: (() -> Unit)?, aktionHinzu: Boolean, aktionSaison: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onZeigen).padding(vertical = 2.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${t.anzahl}x: ${t.bestaetigt} bestätigt, ${t.offen} offen, ${t.verworfen} verworfen" +
                    (t.besteKonfidenz?.let { ", bis ${(it * 100).toInt()} %" } ?: "") +
                    (saisonText?.let { ", Saison $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (aktion != null) {
            IconButton(onClick = aktion, modifier = Modifier.size(26.dp)) {
                when {
                    aktionSaison -> Icon(Icons.Default.DateRange, "Saison anpassen", modifier = Modifier.size(16.dp))
                    aktionHinzu -> Icon(Icons.Default.Add, "Zur Liste hinzufügen", modifier = Modifier.size(16.dp))
                    else -> Icon(Icons.Default.Close, "Entfernen", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Suchfeld mit Vorschlaegen aus der Artenliste von AMSEL; Klick fuegt hinzu bzw. zeigt die Art in der Liste. */
@Composable
private fun ArtHinzufuegen(sprache: String, vorhanden: Set<String>, onHinzu: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val vorschlaege = remember(text, sprache) {
        SpeciesRegistry.searchSpecies(text, if (sprache == "scientific") "de" else sprache, 12)
    }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, singleLine = true,
        label = { Text("Art hinzufügen (Name oder wissenschaftlich)") }, modifier = Modifier.fillMaxWidth()
    )
    if (vorschlaege.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            LazyColumn {
                items(vorschlaege, key = { it.first }) { (wiss, anzeige) ->
                    val schon = wiss in vorhanden
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onHinzu(wiss); text = "" }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(anzeige, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        if (schon) Text("schon drin, zeigen", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
