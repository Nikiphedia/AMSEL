package ch.etasystems.amsel.core

import kotlin.test.Test
import kotlin.test.assertTrue

class AppVersionTest {
    @Test
    fun `Versionsnummer kommt aus dem Build`() {
        // Gradle schreibt die Version als Ressource; ohne sie stuende "dev" im Bild-Export
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(AppVersion.nummer), "Version '${AppVersion.nummer}'")
    }
}
