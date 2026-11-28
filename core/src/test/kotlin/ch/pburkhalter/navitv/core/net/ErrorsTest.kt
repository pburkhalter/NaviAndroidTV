package ch.pburkhalter.navitv.core.net

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.t
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/** What a failure reads like on the TV: never the platform's English ("failed to connect to /127.0.0.1 (port 8096)"). */
class ErrorsTest {
    companion object {
        /** The core's German texts, as on the owner's box (a test before may have loaded others: compare with t()). */
        @BeforeClass @JvmStatic fun texts() {
            val o = JSONObject(File("src/main/assets/i18n/core/de.json").readText())
            val texts = o.keys().asSequence().associateWith { o.getString(it) }
            for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
        }
    }

    @Test fun networkFailuresInPlainWords() {
        assertEquals("Keine Verbindung. Stimmt die Adresse, und ist das Gerät eingeschaltet?",
            Errors.text(ConnectException("Failed to connect to /127.0.0.1:8096")))
        assertEquals(t("net.timeout"), Errors.text(SocketTimeoutException("failed to connect to /10.0.0.5 (port 1515) after 4000ms")))
        assertEquals(t("net.unknown_host"), Errors.text(UnknownHostException("Unable to resolve host jellyfin.local")))
        assertEquals(t("net.secure"), Errors.text(SSLHandshakeException("certificate changed")))
        assertEquals(t("net.dropped"), Errors.text(SocketException("Connection reset")))
        assertEquals(t("net.bad_answer"), Errors.text(JSONException("Value <html> of type java.lang.String cannot be converted")))
    }

    @Test fun aServiceStatusByItsMeaning() {
        assertEquals("Der Dienst hat die Anfrage abgelehnt (HTTP 404).", Errors.text(Http.StatusError(404, "Quick Connect")))
        assertEquals(t("net.server_error", 503), Errors.text(Http.StatusError(503, "Login")))
        assertEquals(t("net.login_refused"), Errors.text(Http.Unauthorized("Login")))
        // The technical message stays for logs and the API.
        assertEquals("Quick Connect: HTTP 404", Http.StatusError(404, "Quick Connect").message)
    }

    @Test fun navisOwnTextsStayAsTheyAre() {
        assertEquals("Am Fernseher abgelehnt", Errors.text(IOException("Am Fernseher abgelehnt")))
        assertEquals("Token ungültig", Errors.text(AuthExpired("Token ungültig")))
        assertEquals(t("common.error"), Errors.text(IllegalStateException()))
    }

    /** No answer at all (the wizard then offers the remote access); an answer the server gave is not that. */
    @Test fun unreachableIsNoAnswerAtAll() {
        assertTrue(Errors.unreachable(ConnectException("Failed to connect to /100.88.1.2:443")))
        assertTrue(Errors.unreachable(SocketTimeoutException("connect timed out")))
        assertTrue(Errors.unreachable(UnknownHostException("media.tail1234.ts.net")))
        assertFalse(Errors.unreachable(Http.StatusError(502, "Quick Connect")))
        assertFalse(Errors.unreachable(SSLHandshakeException("certificate changed")))
        assertFalse(Errors.unreachable(SocketException("Connection reset")))
    }
}
