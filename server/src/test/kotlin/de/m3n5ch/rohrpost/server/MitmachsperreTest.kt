package de.m3n5ch.rohrpost.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MitmachsperreTest {
    private var jetzt = 1_000_000L
    private val sperre = Mitmachsperre { jetzt }

    @Test
    fun dreiFehlerInEinerStundeSperrenEineStunde() {
        assertFalse(sperre.fehlversuch("a"))
        assertFalse(sperre.fehlversuch("a"))
        assertTrue(sperre.fehlversuch("a"))
        assertTrue(sperre.gesperrt("a"))
        assertFalse(sperre.gesperrt("b"))
        jetzt += Mitmachsperre.DAUER_MS - 1
        assertTrue(sperre.gesperrt("a"))
        jetzt += 1
        assertFalse(sperre.gesperrt("a"))
    }

    @Test
    fun fehlerAusDerVorigenStundeZaehlenNicht() {
        sperre.fehlversuch("a")
        sperre.fehlversuch("a")
        jetzt += Mitmachsperre.DAUER_MS + 1
        assertFalse(sperre.fehlversuch("a"))
        assertFalse(sperre.gesperrt("a"))
    }

    @Test
    fun ipv6ZaehltJeVierundsechziger() {
        sperre.fehlversuch("2001:db8:1:2::1")
        sperre.fehlversuch("2001:db8:1:2::2")
        assertTrue(sperre.fehlversuch("2001:db8:1:2:ffff::3"))
        assertTrue(sperre.gesperrt("2001:db8:1:2::99"))
        assertFalse(sperre.gesperrt("2001:db8:1:3::1"))
    }

    @Test
    fun gesamtdeckelGiltAuchBeiVielenAdressen() {
        repeat(Mitmachsperre.GLOBAL_VERSUCHE - 1) { assertFalse(sperre.fehlversuch("adresse-$it")) }
        assertFalse(sperre.gesperrt("neu"))
        assertTrue(sperre.fehlversuch("noch-eine"))
        assertTrue(sperre.gesperrt("ganz-neu"))
        jetzt += Mitmachsperre.DAUER_MS + 1
        assertFalse(sperre.gesperrt("ganz-neu"))
    }

    @Test
    fun nurEchteIpAdressenGelten() {
        assertTrue(istIpAdresse("203.0.113.7"))
        assertTrue(istIpAdresse("2001:db8::1"))
        assertFalse(istIpAdresse("example.com"))
        assertFalse(istIpAdresse("1.2.3"))
        assertFalse(istIpAdresse("999.1.1.1"))
        assertTrue(istIpAdresse("::ffff:127.0.0.1"))
        assertFalse(istIpAdresse("<script>"))
        assertFalse(istIpAdresse(""))
    }
}
