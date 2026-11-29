package ch.etasystems.amsel.core.karte

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Laedt Kartenkacheln und legt sie auf der Platte ab (`~/Documents/AMSEL/kartencache/<grundlage>/z/x/y.<endung>`).
 * Was einmal angesehen wurde, ist danach ohne Netz verfuegbar. Aeltere Kacheln als [MAX_ALTER_TAGE]
 * werden neu geholt, wenn Netz da ist; sonst bleibt die alte.
 *
 * Hoeflich zu den Servern: hoechstens zwei Downloads je Grundlage gleichzeitig, eigener User-Agent
 * (Nutzungsbedingungen von OpenStreetMap), keine Vorab-Downloads ganzer Gebiete.
 */
class KachelLader(
    private val cacheOrdner: File = File(System.getProperty("user.home"), "Documents/AMSEL/kartencache")
) {
    private val logger = LoggerFactory.getLogger(KachelLader::class.java)

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    private val sperren = Kartengrundlage.entries.associateWith { Semaphore(2) }

    /** Kacheln, die der Server nicht hat (z.B. swisstopo ausserhalb der Schweiz): nicht erneut fragen. */
    private val fehlen = ConcurrentHashMap.newKeySet<String>()

    private fun datei(g: Kartengrundlage, z: Int, x: Int, y: Int) =
        File(cacheOrdner, "${g.schluessel}/$z/$x/$y.${g.endung}")

    /** Bilddaten der Kachel (PNG/JPEG) oder null, wenn weder im Cache noch vom Server zu haben. */
    suspend fun kachel(g: Kartengrundlage, z: Int, x: Int, y: Int): ByteArray? = withContext(Dispatchers.IO) {
        val n = 1 shl z
        if (z < 0 || z > g.maxZoom || y !in 0 until n) return@withContext null
        val xw = ((x % n) + n) % n   // Welt wiederholt sich in Ost-West-Richtung
        val schluessel = "${g.schluessel}/$z/$xw/$y"
        val f = datei(g, z, xw, y)
        val frisch = f.isFile && System.currentTimeMillis() - f.lastModified() < MAX_ALTER_TAGE * 86_400_000L
        if (frisch) return@withContext f.readBytes()
        if (schluessel in fehlen) return@withContext if (f.isFile) f.readBytes() else null

        val (geladen, gibtEsNicht) = sperren.getValue(g).withPermit { herunterladen(g.url(z, xw, y)) }
        if (gibtEsNicht) fehlen += schluessel
        when {
            geladen != null -> {
                try {
                    f.parentFile.mkdirs()
                    val tmp = File(f.parentFile, f.name + ".tmp")
                    tmp.writeBytes(geladen)
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                } catch (e: Exception) {
                    logger.debug("Kachel nicht gespeichert: {}", e.message)
                }
                geladen
            }
            f.isFile -> f.readBytes()   // kein Netz: alte Kachel genuegt
            else -> null
        }
    }

    /** Bilddaten (oder null) und ob der Server die Kachel sicher nicht hat (4xx). Netzfehler: spaeter erneut. */
    private fun herunterladen(url: String): Pair<ByteArray?, Boolean> = try {
        val anfrage = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", USER_AGENT)
            .GET().build()
        val antwort = client.send(anfrage, HttpResponse.BodyHandlers.ofByteArray())
        when {
            antwort.statusCode() == 200 && antwort.body().isNotEmpty() -> antwort.body() to false
            antwort.statusCode() in 400..499 -> null to true
            else -> null to false
        }
    } catch (e: Exception) {
        logger.debug("Kachel nicht geladen ({}): {}", url, e.message)
        null to false
    }

    companion object {
        const val MAX_ALTER_TAGE = 30
        const val USER_AGENT = "AMSEL (+https://github.com/Nikiphedia/AMSEL)"
    }
}
