package de.m3n5ch.rohrpost.kern

/**
 * Ein Server im Speicher, nur für Tests: Prekey-Verzeichnis und Postfächer, so einfach wie möglich und so,
 * wie M3 es machen soll. Er sieht nur, was ein echter Server auch sähe: öffentliche Prekeys und Umschläge.
 */
internal class Testserver {
    private class Eintrag(
        val identitaet: ByteArray,
        val registrierung: Int,
        var signiert: OeffentlicherPrekey,
        var kyberLetzterAusweg: OeffentlicherPrekey,
        val einmal: ArrayDeque<OeffentlicherPrekey> = ArrayDeque(),
        val einmalKyber: ArrayDeque<OeffentlicherPrekey> = ArrayDeque(),
    )

    private val geraete = HashMap<Geraeteadresse, Eintrag>()
    private val postfaecher = HashMap<Geraeteadresse, ArrayDeque<Eingang>>()

    /** Neues oder neu eingerichtetes Gerät: ersetzt alles, was es zu dieser Adresse gab. */
    fun registrieren(adresse: Geraeteadresse, paket: Prekeypaket) {
        check(paket.signaturenStimmen())
        geraete[adresse] = Eintrag(paket.identitaet, paket.registrierung, paket.signiert!!, paket.kyberLetzterAusweg!!)
        hochladen(adresse, paket)
    }

    fun hochladen(adresse: Geraeteadresse, paket: Prekeypaket?) {
        if (paket == null) return
        // Wie ein echter Server: nur Bytes, die über das Netz kämen
        val ueberDasNetz = Prekeypaket.lesen(paket.zuBytes())
        check(ueberDasNetz.signaturenStimmen())
        val eintrag = geraete.getValue(adresse)
        ueberDasNetz.signiert?.let { eintrag.signiert = it }
        ueberDasNetz.kyberLetzterAusweg?.let { eintrag.kyberLetzterAusweg = it }
        eintrag.einmal.addAll(ueberDasNetz.einmal)
        eintrag.einmalKyber.addAll(ueberDasNetz.einmalKyber)
    }

    fun entfernen(adresse: Geraeteadresse) {
        geraete.remove(adresse)
        postfaecher.remove(adresse)
    }

    fun geraete(konto: String): List<Geraeteadresse> = geraete.keys.filter { it.konto == konto }.sortedBy { it.geraet }

    fun einmalUebrig(adresse: Geraeteadresse): Int = geraete.getValue(adresse).einmal.size

    /** Gibt einmalige Prekeys aus, solange es sie gibt, sonst den Kyber-Prekey für den letzten Ausweg. */
    fun buendel(adresse: Geraeteadresse): Schluesselbuendel? {
        val eintrag = geraete[adresse] ?: return null
        val buendel = Schluesselbuendel(
            eintrag.registrierung, adresse.geraet, eintrag.identitaet, eintrag.signiert,
            eintrag.einmalKyber.removeFirstOrNull() ?: eintrag.kyberLetzterAusweg,
            eintrag.einmal.removeFirstOrNull(),
        )
        return Schluesselbuendel.lesen(buendel.zuBytes())
    }

    /**
     * Stellt zu wie Signal: Passt die Registrierungsnummer nicht (Gerät neu eingerichtet) oder gibt es das Gerät
     * nicht mehr, nimmt der Server nichts an und nennt die veralteten Geräte.
     */
    fun senden(absender: Geraeteadresse, umschlaege: List<Umschlag>): List<Geraeteadresse> {
        val veraltet = umschlaege.filter { geraete[it.ziel]?.registrierung != it.zielRegistrierung }.map { it.ziel }
        if (veraltet.isNotEmpty()) return veraltet
        for (umschlag in umschlaege) {
            postfaecher.getOrPut(umschlag.ziel) { ArrayDeque() }
                .add(Eingang(absender, umschlag.art, umschlag.daten.copyOf()))
        }
        return emptyList()
    }

    fun abholen(adresse: Geraeteadresse): List<Eingang> = postfaecher.remove(adresse)?.toList() ?: emptyList()
}
