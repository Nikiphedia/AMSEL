package ch.etasystems.amsel.core

/**
 * Versionsnummer von AMSEL. Gradle schreibt sie beim Build als Ressource "amsel-version.txt"
 * (Quelle: version in build.gradle.kts). Fehlt sie (z.B. in einer IDE ohne Gradle-Build): "dev".
 */
object AppVersion {
    val nummer: String by lazy {
        AppVersion::class.java.getResourceAsStream("/amsel-version.txt")
            ?.bufferedReader()?.use { it.readText().trim() }
            ?.takeIf { it.isNotEmpty() }
            ?: "dev"
    }
}
