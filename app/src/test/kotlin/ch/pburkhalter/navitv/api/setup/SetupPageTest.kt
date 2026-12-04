package ch.pburkhalter.navitv.api.setup

import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.t
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone page's rendering and parsing (docs/api.md → Phone setup page), without a box. */
class SetupPageTest {
    private fun view(
        steps: List<PhoneStep>, ready: Boolean = false, text: String = "Nicht eingerichtet · am Handy einrichten", short: String? = null,
        fields: Set<String> = emptySet(), values: Map<String, String> = emptyMap(), saved: Set<String> = emptySet(),
    ) = SetupSections.PluginView("homeassistant", "Home Assistant", "Licht und Szenen", ready, text, short, steps, fields, values, saved)

    private fun html(v: SetupSections.PluginView) = StringBuilder().also { SetupSections.render(it, v) }.toString()

    private val haSteps = listOf(
        PhoneStep.Input("url", "Adresse", hint = "z. B. http://192.168.1.20:8123"),
        PhoneStep.Input("token", "Langzeit-Token", secret = true),
    )

    @After fun reset() { WebSetup.tvStep = null }

    /** Home Assistant's address and token are one form with one button; a saved token is never sent back. */
    @Test fun fieldsShareOneForm() {
        val h = html(view(haSteps, fields = setOf("url", "token"), values = mapOf("url" to "http://192.168.1.20:8123"), saved = setOf("token")))
        assertEquals(1, Regex("<form ").findAll(h).count())
        assertTrue(h.contains("name=\"v.url\""))
        assertTrue(h.contains("name=\"v.token\""))
        assertTrue(h.contains("value=\"http://192.168.1.20:8123\""))
        assertEquals(1, Regex("<button class=\"btn").findAll(h).count())
        // The token's field stays empty: no value attribute, „gespeichert“ as its placeholder, not required.
        val token = Regex("<input[^>]*name=\"v.token\"[^>]*>").find(h)!!.value
        assertFalse(token.contains("value="))
        assertFalse(token.contains("required"))
        assertTrue(token.contains("placeholder="))
    }

    /** Inputs that are no plugin fields (a pasted address) keep their own form. */
    @Test fun otherInputsStayApart() {
        val steps = listOf(PhoneStep.Input("paste", "Adresse aus der Adresszeile"), PhoneStep.Input("clientId", "Client-ID (nur zum Ändern)"))
        val blocks = SetupSections.blocks(steps, setOf("clientId"))
        assertEquals(2, blocks.size)
        assertEquals(2, Regex("<form ").findAll(html(view(steps, fields = setOf("clientId")))).count())
    }

    /** What is done comes first; the plugin's „N. …“ becomes a numbered step; one primary button; sign-out in red. */
    @Test fun stepsDonePrimaryAndDestructive() {
        val steps = listOf(
            PhoneStep.Input("url", "Jellyfin-Adresse"),
            PhoneStep.Done("Verbunden mit http://192.168.1.20:8096"),
            PhoneStep.Link("1. Bei PlayStation anmelden", "https://example.com/login"),
            PhoneStep.Action("sign_out", "Abmelden"),
        )
        val blocks = SetupSections.blocks(steps, setOf("url"))
        assertTrue(blocks.first().first is PhoneStep.Done)
        val h = html(view(steps, ready = true, fields = setOf("url")))
        assertTrue(h.indexOf("class=\"done\"") < h.indexOf("<form"))
        assertEquals(1, Regex("class=\"btn[^\"]*\\bpri\\b").findAll(h).count())
        assertTrue(Regex("<button class=\"btn bad\">Abmelden</button>").containsMatchIn(h))
        assertTrue(h.contains("<span class=\"n\" aria-hidden=\"true\">1</span>"))
        assertTrue(h.contains(">Bei PlayStation anmelden</a>"))
        assertTrue(h.contains("rel=\"noopener noreferrer\""))
    }

    @Test fun onlyWebLinks() {
        val h = html(view(listOf(PhoneStep.Link("Öffnen", "javascript:alert(1)"))))
        assertFalse(h.contains("javascript:"))
    }

    @Test fun numbering() {
        assertEquals("3" to "Den Wert einfügen", SetupSections.numbered("3. Den Wert einfügen"))
        assertEquals(null to "Neu: 1. Bei Nintendo anmelden", SetupSections.numbered("Neu: 1. Bei Nintendo anmelden"))
        assertEquals(null to "Version 2.0 ist da", SetupSections.numbered("Version 2.0 ist da"))
    }

    /** The chip is the short status (the badge that ran past a phone's edge held the whole text). */
    @Test fun shortStatus() {
        assertEquals("Nicht eingerichtet", SetupSections.chip(view(emptyList(), short = "Nicht eingerichtet")))
        assertEquals("Nicht eingerichtet", SetupSections.chip(view(emptyList())))
        val long = view(emptyList(), ready = true, text = "Verbunden mit http://192.168.1.20:8123")
        assertEquals(t("web.status.ready"), SetupSections.chip(long))
        assertEquals("Verbunden mit http://192.168.1.20:8123", SetupSections.sub(long, SetupSections.chip(long)))
        // Not set up: what the service is for (not „am Handy einrichten“ on the phone itself).
        assertEquals("Licht und Szenen", SetupSections.sub(view(emptyList()), "Nicht eingerichtet"))
    }

    /** No inline code anywhere: the CSP allows only the page's own files. */
    @Test fun noInlineCode() {
        val v = view(haSteps + PhoneStep.Copy("Redirect-URI", "https://navi.example.com/callback/spotify") + PhoneStep.Action("sign_out", "Abmelden"),
            fields = setOf("url", "token"))
        val page = String(SetupHtml.page("Wohnzimmer", listOf(SetupSections.section(v)), emptyList(), emptyList(), null, null, "", "abc").body)
        assertFalse(Regex("\\son[a-z]+=", RegexOption.IGNORE_CASE).containsMatchIn(page))
        assertFalse(Regex("<script(?![^>]*(src=|type=\"application/json\"))").containsMatchIn(page))
        assertFalse(page.contains(" style="))
        assertFalse(SetupHtml.CSP.contains("unsafe"))
        assertTrue(SetupHtml.CSP.contains("script-src 'self'"))
        assertTrue(SetupHtml.CSP.contains("frame-ancestors 'none'"))
        val r = SetupHtml.page("TV", emptyList(), emptyList(), emptyList(), null, null, "", "")
        assertEquals(SetupHtml.CSP, r.headers["Content-Security-Policy"])
        assertEquals("DENY", r.headers["X-Frame-Options"])
    }

    /** The wizard's step on top, its section open; without a wizard the first open service. */
    @Test fun tvStepOpensItsSection() {
        val a = SetupSections.section(view(haSteps, fields = setOf("url", "token")))
        val b = SetupSections.section(SetupSections.PluginView("spotify", "Spotify", "Musik", false, "Nicht angemeldet", null,
            listOf(PhoneStep.Text("x")), emptySet(), emptyMap(), emptySet()))
        WebSetup.tvStep = WebSetup.TvStep("spotify", 8, 10, "Spotify")
        val page = String(SetupHtml.page("TV", listOf(a, b), emptyList(), emptyList(), null, null, "", "").body)
        assertTrue(page.contains(SetupHtml.esc(t("web.now.step", 8, 10))))
        assertTrue(page.contains("<details class=\"sec\" id=\"spotify\" open>"))
        assertTrue(page.contains("<details class=\"sec\" id=\"homeassistant\">"))
        WebSetup.tvStep = null
        val plain = String(SetupHtml.page("TV", listOf(a, b), emptyList(), emptyList(), null, null, "", "").body)
        assertTrue(plain.contains("<details class=\"sec\" id=\"homeassistant\" open>"))
    }

    /** A save that connected its service: the success view with the next open service as the button. */
    @Test fun successPointsToNext() {
        val a = SetupSections.section(view(haSteps, ready = true, text = "Verbunden", fields = setOf("url", "token")))
        val b = SetupSections.section(SetupSections.PluginView("spotify", "Spotify", "Musik", false, "Nicht angemeldet", null,
            listOf(PhoneStep.Text("x")), emptySet(), emptyMap(), emptySet()))
        val flash = SetupSessions.Flash("Home Assistant ist verbunden.", true, "homeassistant", connected = true)
        val page = String(SetupHtml.page("TV", listOf(a, b), emptyList(), emptyList(), "homeassistant", flash, "", "").body)
        assertTrue(page.contains("class=\"success\""))
        assertTrue(page.contains("data-open=\"spotify\""))
    }

    @Test fun anchorsAndForms() {
        assertEquals("spotify", SetupPage.anchor("spotify"))
        assertEquals("", SetupPage.anchor("x\r\nSet-Cookie: a=b"))
        assertEquals("", SetupPage.anchor("../x"))
        assertEquals("", SetupPage.anchor(null))
        assertEquals(listOf("fav" to "a", "fav" to "b", "v.url" to "http://x/"), SetupPage.parseMulti("fav=a&fav=b&bad=%zz&v.url=http%3A%2F%2Fx%2F"))
        assertNull(SetupPage.parseForm("a=1")["b"])
    }

    /** The page's own files, versioned; others are not served from here. */
    @Test fun assets() {
        val css = SetupAssets.serve(SetupAssets.CSS_PATH)!!
        assertTrue(css.contentType.startsWith("text/css"))
        assertTrue(SetupAssets.serve(SetupAssets.JS_PATH)!!.contentType.startsWith("text/javascript"))
        assertNull(SetupAssets.serve("/setup/other.js"))
        assertFalse(SetupAssets.JS.contains("eval("))
        assertTrue(SetupAssets.CSS.contains(".chip{") && SetupAssets.CSS.contains("text-overflow:ellipsis"))
    }
}
