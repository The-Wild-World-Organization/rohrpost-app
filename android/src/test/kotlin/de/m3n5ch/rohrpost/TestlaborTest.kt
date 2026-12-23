package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TestlaborTest {
    @Test
    fun nurDasWortTrueZaehlt() {
        assertTrue(Testlabor.erkannt("true"))
        assertFalse(Testlabor.erkannt(null))
        assertFalse(Testlabor.erkannt(""))
        assertFalse(Testlabor.erkannt("false"))
        assertFalse(Testlabor.erkannt("TRUE"))
        assertEquals("firebase.test.lab", Testlabor.EINSTELLUNG)
    }
}
