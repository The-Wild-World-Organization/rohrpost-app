package de.m3n5ch.rohrpost.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KopplungsbremseTest {
    private var jetzt = 1_000_000L
    private val bremse = Kopplungsbremse { jetzt }

    @Test
    fun jeAdresseBegrenztBisDieAeltesteAblaeuft() {
        assertTrue(bremse.erlaubt("192.0.2.1"))
        jetzt += 1000
        repeat(Kopplungsbremse.ANZAHL - 1) { assertTrue(bremse.erlaubt("192.0.2.1")) }
        assertFalse(bremse.erlaubt("192.0.2.1"))
        assertTrue(bremse.erlaubt("192.0.2.2"))
        jetzt += KOPPLUNG_MS - 1000
        assertFalse(bremse.erlaubt("192.0.2.1"))
        // Nur die erste ist abgelaufen, also genau eine neue.
        jetzt += 1
        assertTrue(bremse.erlaubt("192.0.2.1"))
        assertFalse(bremse.erlaubt("192.0.2.1"))
    }

    @Test
    fun abgelehnteVerlaengernDieWartezeitNicht() {
        repeat(Kopplungsbremse.ANZAHL) { assertTrue(bremse.erlaubt("192.0.2.1")) }
        jetzt += KOPPLUNG_MS
        repeat(50) { assertFalse(bremse.erlaubt("192.0.2.1")) }
        jetzt += 1
        assertTrue(bremse.erlaubt("192.0.2.1"))
    }

    @Test
    fun ipv6ZaehltJeVierundsechziger() {
        repeat(Kopplungsbremse.ANZAHL) { assertTrue(bremse.erlaubt("2001:db8:1:2::${it + 1}")) }
        assertFalse(bremse.erlaubt("2001:db8:1:2:ffff::1"))
        assertTrue(bremse.erlaubt("2001:db8:1:3::1"))
    }
}
