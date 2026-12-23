package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Anhangsstand
import kotlin.test.Test
import kotlin.test.assertEquals

class AnhangsansichtTest {
    private fun info(art: String, name: String?, groesse: Long, stand: Anhangsstand) = arrayOf<Any?>(art, name, groesse, stand)
    private fun anhangszeile(i: Array<Any?>) = anhangszeile(i[0] as String, i[1] as String?, i[2] as Long, i[3] as Anhangsstand)

    @Test
    fun zeileNenntArtGroesseUndStand() {
        assertEquals("Foto (2 KB)", anhangszeile(info("image/jpeg", null, 2048, Anhangsstand.DA)))
        assertEquals("Video wird geladen …", anhangszeile(info("video/mp4", null, 5, Anhangsstand.WARTET)))
        assertEquals("plan.pdf (3,0 MB)", anhangszeile(info("application/pdf", "plan.pdf", 3L * 1024 * 1024, Anhangsstand.ANTIPPEN)))
        assertEquals("Sprachnachricht nicht mehr beim Server", anhangszeile(info("audio/mp4", null, 9, Anhangsstand.ABGELAUFEN)))
        assertEquals("Datei ist beschädigt", anhangszeile(info("application/octet-stream", null, 9, Anhangsstand.KAPUTT)))
    }
}
