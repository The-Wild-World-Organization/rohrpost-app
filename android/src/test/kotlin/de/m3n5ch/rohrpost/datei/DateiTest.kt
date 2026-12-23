package de.m3n5ch.rohrpost.datei

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DateiTest {
    @Test
    fun nameOhnePfadUndSteuerzeichen() {
        assertEquals("Rechnung.pdf", Datei.name("Rechnung.pdf"))
        assertEquals("passwd", Datei.name("../../etc/passwd"))
        assertEquals("boot.ini", Datei.name("C:\\Windows\\boot.ini"))
        assertEquals("ZeileZwei.txt", Datei.name("Zeile\nZwei.txt"))
        assertEquals("Tab.txt", Datei.name("\tTab.txt\u0000"))
        assertEquals("versteckt", Datei.name(".versteckt"))
        assertEquals("Größe ß – Ünïcödé 📎.txt", Datei.name("Größe ß – Ünïcödé 📎.txt"))
    }

    @Test
    fun nameOhneUmkehrDerSchreibrichtung() {
        // „rechnung‮fdp.exe“ sähe sonst aus wie „rechnungexe.pdf“.
        assertEquals("rechnungfdp.exe", Datei.name("rechnung\u202Efdp.exe"))
        assertEquals("ab.txt", Datei.name("a\u2066\u200Fb\u2069.txt"))
        assertEquals("x.txt", Datei.name("\uFEFFx.txt"))
    }

    @Test
    fun leerWirdNull() {
        assertNull(Datei.name(null))
        assertNull(Datei.name(""))
        assertNull(Datei.name("   "))
        assertNull(Datei.name("dir/"))
        assertNull(Datei.name("\u202E\u0007"))
        assertNull(Datei.name(".."))
    }

    @Test
    fun langeNamenBehaltenDieEndung() {
        val lang = "a".repeat(400) + ".pdf"
        val k = Datei.name(lang)!!
        assertEquals(255, k.encodeToByteArray().size)
        assertTrue(k.endsWith(".pdf"))
        // Mehrbyte-Zeichen werden nicht zerschnitten.
        val umlaute = Datei.name("ä".repeat(200) + ".txt")!!
        assertTrue(umlaute.encodeToByteArray().size <= 255)
        assertEquals("ä".repeat(125) + ".txt", umlaute)
        val emoji = Datei.name("📎".repeat(100))!!
        assertEquals("📎".repeat(63), emoji)
    }

    @Test
    fun artNurGueltigeTypen() {
        assertEquals("application/pdf", Datei.art("application/pdf"))
        assertEquals("text/plain", Datei.art("Text/Plain; charset=UTF-8"))
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", Datei.art("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(Datei.UNBEKANNT, Datei.art(null))
        assertEquals(Datei.UNBEKANNT, Datei.art(""))
        assertEquals(Datei.UNBEKANNT, Datei.art("*/*"))
        assertEquals(Datei.UNBEKANNT, Datei.art("image/*"))
        assertEquals(Datei.UNBEKANNT, Datei.art("pdf"))
        assertEquals(Datei.UNBEKANNT, Datei.art("text/plain\nX-Kopf: 1"))
        assertEquals(Datei.UNBEKANNT, Datei.art("a/" + "b".repeat(200)))
    }

    @Test
    fun fotosNurGewoehnlicheBilder() {
        assertTrue(Datei.alsFoto("image/jpeg"))
        assertTrue(Datei.alsFoto("image/heic"))
        assertFalse(Datei.alsFoto("image/gif"))
        assertFalse(Datei.alsFoto("image/svg+xml"))
        assertFalse(Datei.alsFoto("application/pdf"))
    }

    @Test
    fun nurContentAdressenAndererApps() {
        val p = "de.m3n5ch.rohrpost"
        assertTrue(Datei.erlaubt("content", "com.android.providers.media.documents", p))
        assertTrue(Datei.erlaubt("content", "0@media", p))
        assertTrue(Datei.erlaubt("CONTENT", "com.google.android.apps.docs.storage", p))
        assertFalse(Datei.erlaubt("file", null, p))
        assertFalse(Datei.erlaubt("file", "", p))
        assertFalse(Datei.erlaubt("android.resource", "de.m3n5ch.rohrpost", p))
        assertFalse(Datei.erlaubt("http", "example.org", p))
        assertFalse(Datei.erlaubt(null, "media", p))
        assertFalse(Datei.erlaubt("content", null, p))
        assertFalse(Datei.erlaubt("content", "de.m3n5ch.rohrpost", p))
        assertFalse(Datei.erlaubt("content", "de.m3n5ch.rohrpost.firebaseinitprovider", p))
        assertFalse(Datei.erlaubt("content", "0@de.m3n5ch.rohrpost.androidx-startup", p))
        assertFalse(Datei.erlaubt("content", "De.M3n5ch.Rohrpost.x", p))
        // Ein anderes Paket, das nur gleich anfängt, ist eine andere App.
        assertTrue(Datei.erlaubt("content", "de.m3n5ch.rohrpostfremd", p))
    }

    @Test
    fun groesseDeutsch() {
        assertEquals("0 Bytes", Datei.groesse(0))
        assertEquals("999 Bytes", Datei.groesse(999))
        assertEquals("1 KB", Datei.groesse(1000))
        assertEquals("12 KB", Datei.groesse(12_345))
        assertEquals("999 KB", Datei.groesse(999_499))
        assertEquals("1 MB", Datei.groesse(999_500))
        assertEquals("2,4 MB", Datei.groesse(2_400_000))
        assertEquals("10 MB", Datei.groesse(9_990_000))
        assertEquals("86 MB", Datei.groesse(86_000_000))
        assertEquals("90 MB", Datei.groesse(90_000_000))
        assertEquals("1,5 GB", Datei.groesse(1_500_000_000))
    }
}
