package ch.etasystems.amsel.benchmark

import ch.etasystems.amsel.core.export.RavenSelectionImporter
import ch.etasystems.amsel.core.importer.ImportRegister
import ch.etasystems.amsel.core.importer.ImportSchritt
import ch.etasystems.amsel.core.importer.PirolDetektionen
import ch.etasystems.amsel.data.SpeciesRegistry
import java.io.File
import java.nio.file.Files

/**
 * Prueft den Import einer PIROL-Session ohne Oberflaeche: Plan, Varianten, Tabelle und die
 * Ergaenzung aus detections.jsonl. Gibt nur Zaehlungen und Feldnamen aus, keine Positionen.
 * Aufruf: gradlew benchmark -PbenchMain=ch.etasystems.amsel.benchmark.PirolSessionPruefungKt --args="<Session-Ordner oder ZIP>"
 */
fun main(args: Array<String>) {
    val pfad = File(args.firstOrNull() ?: error("Pfad fehlt"))
    SpeciesRegistry.initialize(Files.createTempDirectory("amsel-pruefung").toFile())
    val plan = ImportRegister.plane(pfad) ?: error("kein Plan fuer $pfad")
    println("Modul: ${plan.modul}\n${plan.beschreibung}")
    plan.schritte.forEach { println("  Schritt ${it::class.simpleName}: ${it.datei.name}") }
    plan.hinweise.forEach { println("  Hinweis: $it") }
    plan.varianten.forEach { println("  Variante: ${it.titel} | ${it.angaben} | abgebrochen=${it.abgebrochen}") }

    for (variante in plan.varianten.ifEmpty { return }) {
        val tabelle = variante.tabelle
        if (!tabelle.isFile) { println("Tabelle fehlt (noch nicht entpackt?): ${tabelle.name}"); continue }
        val roh = RavenSelectionImporter.importiere(tabelle, "f")
        val detDatei = PirolDetektionen.dateiZurTabelle(tabelle)
        val det = detDatei?.let { PirolDetektionen.lese(it) }.orEmpty()
        val e = PirolDetektionen.ergaenze(roh.annotationen, det, roh.spalten)
        val mitCluster = roh.annotationen.count { it.zusatz["Cluster"] != null }
        val zugeordnet = roh.annotationen.count { a -> a.zusatz["Cluster"]?.let { it in det } == true }
        println("\n${tabelle.name}: ${roh.annotationen.size} Zeilen, $mitCluster mit Cluster, $zugeordnet einer Detektion zugeordnet (${det.size} Detektionen in ${detDatei?.name})")
        println("  ergaenzt: ${e.ergaenzt}, mit weiteren Kandidaten: ${e.mitAlternativen}")
        println("  Kandidaten vorher ${roh.annotationen.sumOf { it.candidates.size }}, nachher ${e.annotationen.sumOf { it.candidates.size }}")
        println("  mit Genauigkeit: ${e.annotationen.count { PirolDetektionen.GENAUIGKEIT in it.zusatz }}")
        println("  mit Memo: ${e.annotationen.count { it.zusatz["Memo"] != null }}")
        // Status darf sich durch die Ergaenzung nicht aendern
        val statusGleich = roh.annotationen.zip(e.annotationen).all { (a, b) ->
            a.verified == b.verified && a.rejected == b.rejected && a.label == b.label
        }
        println("  Status und Label unveraendert: $statusGleich")
        val memoDateien = e.annotationen.mapNotNull { it.zusatz["Memo"] }.distinct()
        memoDateien.forEach { println("  Memo ${it}: vorhanden=${File(tabelle.parentFile, it).isFile}") }
    }
    if (plan.schritte.any { it is ImportSchritt.Entpacken }) println("\n(ZIP noch nicht entpackt: Tabellen erst nach dem Entpacken lesbar)")
}
