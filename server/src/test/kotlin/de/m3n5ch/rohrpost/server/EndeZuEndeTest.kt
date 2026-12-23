package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Inhalt
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ziel von M3: zwei Clients (Alex und Mia, synthetisch) mit dem Kern aus M2 tauschen über den echten Server
 * Nachrichten, auch mit gekoppeltem Zweitgerät, Kopie an die eigenen Geräte und Neueinrichtung eines Handys.
 */
class EndeZuEndeTest {
    @Test
    fun alexUndMiaSchreibenSich() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())

        alex.text(mia.adresse.konto, "Hallo Mia")
        assertEquals(listOf("Hallo Mia"), mia.texte())
        mia.text(alex.adresse.konto, "Hallo Alex")
        mia.text(alex.adresse.konto, "Wie geht's?")
        assertEquals(listOf("Hallo Alex", "Wie geht's?"), alex.texte())

        // Zugestellt heißt gelöscht
        assertEquals(emptyList(), mia.abholen())
        assertEquals(0, server.dienst.speicher.warteschlange())
    }

    @Test
    fun einladungNenntDenEinladenden() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val antwort = client.json("POST", "/v1/konten", KontoAnlegen(einladung = alex.einladen(), zugang = Zugang.zufall()))
        assertEquals(alex.adresse.konto, antwort.als<KontoAngelegt>().eingeladenVon)
    }

    @Test
    fun zweitgeraetBekommtAllesUndKopien() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.text(alex.adresse.konto, "vorher")
        assertEquals(listOf("vorher"), alex.texte())

        val tablet = Handy.gekoppelt(client, alex)
        assertEquals(2, tablet.adresse.geraet)
        assertEquals(listOf(1, 2), mia.geraete(alex.adresse.konto))

        // Mia kennt das Tablet noch nicht: Der Server meldet es als fehlend, Mia fasst nach
        mia.text(alex.adresse.konto, "an beide")
        assertEquals(listOf("an beide"), alex.texte())
        assertEquals(listOf("an beide"), tablet.texte())

        // Alex schreibt vom Handy, das Tablet bekommt eine Kopie
        alex.text(mia.adresse.konto, "vom Handy")
        alex.text(alex.adresse.konto, "vom Handy", kopieFuer = mia.adresse.konto)
        assertEquals(listOf("vom Handy"), mia.texte())
        val kopie = tablet.abholen().single() as Inhalt.Text
        assertEquals(mia.adresse.konto, kopie.kopieFuer)

        // Vom Tablet an Mia, Mia antwortet an beide Geräte
        tablet.text(mia.adresse.konto, "vom Tablet")
        assertEquals(listOf("vom Tablet"), mia.texte())
        mia.text(alex.adresse.konto, "an euch beide")
        assertEquals(listOf("an euch beide"), alex.texte())
        assertEquals(listOf("an euch beide"), tablet.texte())
    }

    @Test
    fun entferntesGeraetIstUeberzaehlig() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val tablet = Handy.gekoppelt(client, alex)
        mia.text(alex.adresse.konto, "an beide")
        assertEquals(listOf("an beide"), tablet.texte())

        // Das Handy sieht seine Geräte mit dem Zeitpunkt des Koppelns, andere Konten sehen ihn nicht.
        val eigene = client.holen("/v1/geraete", alex.anmeldung).als<Geraeteliste>().geraete
        assertEquals(listOf(1, 2), eigene.map { it.geraet })
        assertTrue(eigene.all { it.bereit && it.angelegt != null })
        val fremde = client.holen("/v1/konten/${alex.adresse.konto}/geraete", mia.anmeldung).als<Geraeteliste>().geraete
        assertTrue(fremde.all { it.angelegt == null })

        val weg = client.loeschen("/v1/geraete/2", alex.anmeldung)
        assertEquals(204, weg)
        assertEquals(listOf(1), mia.geraete(alex.adresse.konto))
        // Mia hat noch eine Sitzung mit dem Tablet: Der Server meldet es als überzählig
        mia.text(alex.adresse.konto, "nur noch Handy")
        assertEquals(listOf("an beide", "nur noch Handy"), alex.texte())
    }

    @Test
    fun neuEingerichtetesHandyIstVeraltet() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        alex.text(mia.adresse.konto, "vorher")
        assertEquals(listOf("vorher"), mia.texte())

        // Mias Handy wird ohne Sicherung neu eingerichtet: Alex lädt sie für ihr altes Konto neu ein
        val neu = Handy.eingeladen(client, alex.einladen(ersetzt = mia.adresse.konto))
        assertEquals(mia.adresse, neu.adresse)
        // Alex’ Sitzung ist veraltet (neue Registrierung), er verwirft sie und baut eine neue auf
        alex.text(mia.adresse.konto, "nachher")
        assertEquals(listOf("nachher"), neu.texte())
        assertEquals(listOf(mia.adresse.konto), alex.geraet.schluesselwechsel())
        // Das alte Handy kommt nicht mehr hinein
        val alt = client.get("/v1/nachrichten") { header(HttpHeaders.Authorization, mia.anmeldung) }
        assertEquals(401, alt.status.value)
    }

    @Test
    fun prekeysWerdenVerbrauchtUndNachgefuellt() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val vorher = client.get("/v1/prekeys") { header(HttpHeaders.Authorization, mia.anmeldung) }.als<Vorrat>()
        assertEquals(100, vorher.einmal)
        assertEquals(100, vorher.kyber)
        alex.text(mia.adresse.konto, "eins")
        val nachher = client.get("/v1/prekeys") { header(HttpHeaders.Authorization, mia.anmeldung) }.als<Vorrat>()
        assertEquals(99, nachher.einmal)
        assertEquals(99, nachher.kyber)
        assertTrue(mia.texte().isNotEmpty())
    }
}
