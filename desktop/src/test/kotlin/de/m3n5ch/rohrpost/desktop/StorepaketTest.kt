package de.m3n5ch.rohrpost.desktop

import java.io.File
import java.io.IOException
import java.nio.file.Paths
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.w3c.dom.Element

class StorepaketTest {
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("msix/AppxManifest.xml"))

    private fun alle(name: String): List<Element> = manifest.getElementsByTagName(name).let { l -> (0 until l.length).map { l.item(it) as Element } }

    @Test
    fun nurDieFreigegebenenFaehigkeiten() {
        assertEquals(listOf("runFullTrust"), alle("rescap:Capability").map { it.getAttribute("Name") })
        assertEquals(listOf("microphone", "webcam"), alle("DeviceCapability").map { it.getAttribute("Name") })
        assertEquals(emptyList(), alle("Capability").map { it.getAttribute("Name") })
    }

    @Test
    fun autostartNutztDieZweiteStartdatei() {
        val e = alle("desktop:Extension").single()
        assertEquals("windows.startupTask", e.getAttribute("Category"))
        assertEquals("RohrpostHintergrund.exe", e.getAttribute("Executable"))
        assertEquals("Rohrpost.exe", alle("Application").single().getAttribute("Executable"))
    }

    @Test
    fun jedesGenannteBildLiegtInRichtigerGroesseBereit() {
        val v = alle("uap:VisualElements").single()
        val genannt = mapOf(
            alle("Logo").single().textContent to 50,
            v.getAttribute("Square44x44Logo") to 44,
            v.getAttribute("Square150x150Logo") to 150,
        )
        for ((pfad, groesse) in genannt) {
            val datei = File("msix/bilder", pfad.removePrefix("Bilder\\"))
            assertEquals(groesse, ImageIO.read(datei).width, datei.name)
            assertEquals(2 * groesse, ImageIO.read(File(datei.path.replace(".png", ".scale-200.png"))).width, datei.name)
        }
    }

    @Test
    fun nurEineEchtePaketfamilieZaehlt() {
        assertEquals("Rohrpost.Test_8wekyb3d8bbwe", Storepaket.familie("Rohrpost.Test_8wekyb3d8bbwe"))
        assertNull(Storepaket.familie(null))
        assertNull(Storepaket.familie(""))
        assertNull(Storepaket.familie("..\\..\\Rohrpost_8wekyb3d8bbwe"))
    }

    @Test
    fun imPaketLiegenDieDatenInDessenEigenemOrdner() {
        assertEquals(Paths.get("lokal", "Packages", "R_x", "LocalState"), Storepaket.datenordner("R_x", "lokal"))
        assertNull(Storepaket.datenordner(null, "lokal"))
        assertNull(Storepaket.datenordner("R_x", null))
    }

    @Test
    fun autostartOeffnetDieWindowsEinstellungen() {
        var befehl = emptyList<String>()
        assertTrue(Storepaket.autostartSeiteOeffnen { befehl = it })
        assertEquals("ms-settings:startupapps", befehl.last())
        assertFalse(Storepaket.autostartSeiteOeffnen { throw IOException() })
    }
}
