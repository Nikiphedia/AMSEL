package ch.etasystems.amsel.core.classifier

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** BirdNET-Labels: Suche im Ordner des gewaehlten Modells und verstaendliche Meldung, wenn sie fehlen. */
class BirdNetLabelSucheTest {

    private fun ordner(): File = Files.createTempDirectory("amsel_labels").toFile().apply { deleteOnExit() }

    @Test
    fun `bekannter Name hat Vorrang vor aehnlichem`() {
        val o = ordner()
        File(o, "BirdNET+_V3.0-preview2_Global_11K_Labels.csv").writeText("x")
        File(o, "birdnet_v3_labels.csv").writeText("x")
        assertEquals("birdnet_v3_labels.csv", OnnxBirdNetV3.findLabels(o)?.name)
    }

    @Test
    fun `andere Vorabversion wird gefunden, fremde CSV nicht`() {
        val o = ordner()
        File(o, "perch_v2_labels.csv").writeText("x")
        assertNull(OnnxBirdNetV3.findLabels(o))
        File(o, "BirdNET+_V3.0-preview2_Global_11K_Labels.csv").writeText("x")
        assertEquals("BirdNET+_V3.0-preview2_Global_11K_Labels.csv", OnnxBirdNetV3.findLabels(o)?.name)
    }

    @Test
    fun `Modell im Ordner nimmt die Labels aus demselben Ordner`() {
        val o = ordner()
        File(o, "BirdNET+_V3.0-preview3_Global_11K_FP16.onnx").writeBytes(ByteArray(4))
        val ohne = assertNotNull(OnnxBirdNetV3.fuerDatei("BirdNET+_V3.0-preview3_Global_11K_FP16.onnx", o))
        assertFalse(ohne.isAvailable())
        val grund = assertNotNull(ohne.pruefen())
        assertTrue(o.path in grund, grund)
        assertTrue("BirdNET+_V3.0-preview3_Global_11K_Labels.csv" in grund, grund)

        File(o, "BirdNET+_V3.0-preview3_Global_11K_Labels.csv").writeText("x")
        val mit = assertNotNull(OnnxBirdNetV3.fuerDatei("BirdNET+_V3.0-preview3_Global_11K_FP16.onnx", o))
        assertTrue(mit.isAvailable())
    }
}
