package de.m3n5ch.rohrpost.server

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * FCM ohne Netz: JWT für das Zugriffstoken und Form der Nachricht. Der Schlüssel entsteht im Test neu und wird
 * nirgends gespeichert (AGENTS.md, Regel 3), Adresse und Projekt sind erfunden.
 */
class FcmTest {
    private val paar = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    @Test
    fun jwtIstRs256MitDenFeldernVonGoogle() {
        val jwt = Fcm.jwt("dienst@beispiel.invalid", "schluessel-1", paar.private, "https://oauth2.googleapis.com/token", 1_800_000_000)
        val teile = jwt.split('.')
        assertEquals(3, teile.size)
        val dekodieren = { t: String -> json.parseToJsonElement(String(Base64.getUrlDecoder().decode(t))).jsonObject }
        val kopf = dekodieren(teile[0])
        assertEquals("RS256", kopf["alg"]!!.jsonPrimitive.content)
        assertEquals("schluessel-1", kopf["kid"]!!.jsonPrimitive.content)
        val inhalt = dekodieren(teile[1])
        assertEquals("dienst@beispiel.invalid", inhalt["iss"]!!.jsonPrimitive.content)
        assertEquals(Fcm.BEREICH, inhalt["scope"]!!.jsonPrimitive.content)
        assertEquals("https://oauth2.googleapis.com/token", inhalt["aud"]!!.jsonPrimitive.content)
        assertEquals(3600, inhalt["exp"]!!.jsonPrimitive.long - inhalt["iat"]!!.jsonPrimitive.long)
        val pruefung = Signature.getInstance("SHA256withRSA").apply {
            initVerify(paar.public)
            update("${teile[0]}.${teile[1]}".toByteArray())
        }
        assertTrue(pruefung.verify(Base64.getUrlDecoder().decode(teile[2])))
    }

    @Test
    fun nachrichtNurDatenMitHoherPrioritaet() {
        val nachricht = Fcm.nachricht("tok", mapOf("k" to "1"), dringend = true).toString()
        assertEquals(
            "{\"message\":{\"fid\":\"tok\",\"data\":{\"k\":\"1\"},\"android\":{\"priority\":\"HIGH\",\"ttl\":\"2419200s\"}}}",
            nachricht,
        )
        // Bestätigungen und Kopien an eigene Geräte: normale Priorität, sonst stuft Android die App zurück.
        val leise = Fcm.nachricht("tok", mapOf("k" to "1"), dringend = false).toString()
        assertEquals(
            "{\"message\":{\"fid\":\"tok\",\"data\":{\"k\":\"1\"},\"android\":{\"priority\":\"NORMAL\",\"ttl\":\"2419200s\"}}}",
            leise,
        )
        // Altes Registrierungstoken (onNewToken, mit Doppelpunkt) geht als `token`.
        val alt = Fcm.nachricht("abc:def", mapOf("k" to "1"), dringend = true).toString()
        assertTrue(alt.startsWith("{\"message\":{\"token\":\"abc:def\""))
    }

    @Test
    fun dienstkontoWirdGelesenUndGeprueft() {
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(paar.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        val datei = Files.createTempFile("dienstkonto", ".json")
        try {
            fun schreiben(tokenUri: String) = Files.writeString(
                datei,
                kotlinx.serialization.json.buildJsonObject {
                    put("type", kotlinx.serialization.json.JsonPrimitive("service_account"))
                    put("project_id", kotlinx.serialization.json.JsonPrimitive("projekt-erfunden"))
                    put("private_key_id", kotlinx.serialization.json.JsonPrimitive("schluessel-1"))
                    put("private_key", kotlinx.serialization.json.JsonPrimitive(pem))
                    put("client_email", kotlinx.serialization.json.JsonPrimitive("dienst@beispiel.invalid"))
                    put("token_uri", kotlinx.serialization.json.JsonPrimitive(tokenUri))
                }.toString(),
            )
            schreiben("https://oauth2.googleapis.com/token")
            assertEquals("Fcm", Fcm.aus(datei).toString())
            schreiben("https://anderswo.invalid/token")
            val fehler = assertFailsWith<IllegalStateException> { Fcm.aus(datei) }
            assertTrue("BEGIN" !in fehler.message.orEmpty())
            Files.writeString(datei, "kein json")
            assertFailsWith<IllegalStateException> { Fcm.aus(datei) }
        } finally {
            Files.deleteIfExists(datei)
        }
    }

    /** Ins Protokoll kommen nur feste Fehlerwörter von Google, nie Teile der Antwort (AGENTS.md, Regel 4). */
    @Test
    fun fehlerwoerterNurAusDerListe() {
        val mismatch = """{"error":{"code":403,"message":"SenderId mismatch for projekt-erfunden","status":"PERMISSION_DENIED",""" +
            """"details":[{"@type":"type.googleapis.com/google.firebase.fcm.v1.FcmError","errorCode":"SENDER_ID_MISMATCH"}]}}"""
        assertEquals("SENDER_ID_MISMATCH", Fcm.fehlerwort(mismatch))
        assertEquals("UNREGISTERED", Fcm.fehlerwort("""{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}"""))
        assertEquals("PERMISSION_DENIED", Fcm.fehlerwort("""{"error":{"status":"PERMISSION_DENIED"}}"""))
        assertEquals("unbekannt", Fcm.fehlerwort("""{"error":{"status":"geheim-123","details":[{"errorCode":"abc@example.org"}]}}"""))
        assertEquals("unbekannt", Fcm.fehlerwort("kein json"))
        assertEquals("invalid_grant", Fcm.oauthWort("""{"error":"invalid_grant","error_description":"Invalid JWT"}"""))
        assertEquals("unbekannt", Fcm.oauthWort("""{"error":"etwas anderes"}"""))
    }
}
