package de.m3n5ch.rohrpost.push

import android.content.pm.ApplicationInfo
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Paket „Android Auto“: Nur Android Auto vom Handy hebt das Verdecken auf, und nur, wenn eine App des Systems antwortet.
class AutoverbindungTest {
    @Test
    fun nurAndroidAutoVomHandyZaehlt() {
        assertTrue(Autoverbindung.stand(2))
        assertFalse(Autoverbindung.stand(0), "nicht verbunden")
        assertFalse(Autoverbindung.stand(1), "Auto mit eigenem Android zeigt keine Benachrichtigungen des Handys")
        assertFalse(Autoverbindung.stand(null), "keine Antwort")
        assertFalse(Autoverbindung.stand(7))
    }

    @Test
    fun nurEinAnbieterDesSystemsZaehlt() {
        assertTrue(Autoverbindung.vomSystem(ApplicationInfo.FLAG_SYSTEM))
        assertTrue(Autoverbindung.vomSystem(ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
        assertFalse(Autoverbindung.vomSystem(0), "eine nachinstallierte App könnte „im Auto“ vortäuschen")
    }
}
