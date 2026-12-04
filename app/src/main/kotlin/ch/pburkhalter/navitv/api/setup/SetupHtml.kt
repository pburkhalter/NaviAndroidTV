package ch.pburkhalter.navitv.api.setup

import android.content.Context
import ch.pburkhalter.navitv.api.Response
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import java.security.MessageDigest

/**
 * The phone page's HTML: one page, top to bottom — which TV and which wizard step the person is at (the „now“ card),
 * then a section per service in the wizard's order („Einrichtung“), the things to adjust („Anpassen“) and the everyday
 * tools („Werkzeuge“). A section is a `<details>`: compact when done (its short status and „Ändern“), open when the TV
 * points at it, a save came from it or it is the next open one. Works without a script (plain forms, 303 back to the
 * section); [SetupAssets]' script saves in place and refreshes only that section.
 */
internal object SetupHtml {
    /** No inline code at all: the stylesheet and script are the page's own files ([SetupAssets]). */
    const val CSP = "default-src 'none'; style-src 'self'; script-src 'self'; img-src blob:; connect-src 'self'; " +
        "form-action 'self'; frame-ancestors 'none'; base-uri 'none'"

    /** One section of the page: [chip] the short status ([chipKind] "ok", "warn" or "" for neutral), [sub] one line. */
    class Section(
        val id: String,
        val title: String,
        val chip: String,
        val chipKind: String,
        val sub: String,
        /** True: set up; false: still open (counts for the progress and „next“); null: optional (Anpassen, Werkzeuge). */
        val ready: Boolean?,
        val body: (StringBuilder) -> Unit,
    )

    /** A page (status [status]): the document with the page's stylesheet, script and texts, and the headers. */
    fun shell(body: String, status: Int = 200, scripts: Boolean = true): Response {
        val texts = if (scripts) "<script type=\"application/json\" id=\"navi-texts\">${SetupAssets.texts()}</script>" +
            "<script src=\"${SetupAssets.JS_PATH}?v=${SetupAssets.jsVersion}\" defer></script>" else ""
        val html = "<!doctype html><html lang=\"${esc(I18n.language)}\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"color-scheme\" content=\"dark light\">" +
            "<title>${esc(t("web.title"))}</title><link rel=\"stylesheet\" href=\"${SetupAssets.CSS_PATH}?v=${SetupAssets.cssVersion}\">" +
            texts + "</head><body>$body</body></html>"
        return Response(status, "text/html; charset=utf-8", html.toByteArray(), mapOf(
            "Content-Security-Policy" to CSP,
            "X-Frame-Options" to "DENY",
            // Form submissions need a same-origin Origin header. External links still send no referrer.
            "Referrer-Policy" to "same-origin",
        ))
    }

    fun page403(message: String) = shell("<main><h1>${esc(t("web.title"))}</h1><p class=\"msg\">${esc(message)}</p></main>", 403, scripts = false)

    /** The PIN form; [at] the section to open after it. */
    fun pinPage(message: String?, at: String = ""): Response = shell(
        "<main class=\"pin\"><h1>${esc(t("web.title"))}</h1><p class=\"lead\">${esc(t("web.pin.intro"))}</p>" +
            (message?.let { "<p class=\"msg\" role=\"alert\">${esc(it)}</p>" } ?: "") +
            "<form method=\"post\" action=\"/setup\">" + (if (at.isNotEmpty()) hidden("at", at) else "") +
            "<label class=\"lab\" for=\"pin\">${esc(t("web.pin.label"))}</label>" +
            "<input id=\"pin\" name=\"pin\" inputmode=\"numeric\" pattern=\"[0-9]*\" maxlength=\"6\" autocomplete=\"one-time-code\" required>" +
            "<button class=\"btn pri\">${esc(t("common.next"))}</button></form>" +
            "<p class=\"hint\">${esc(t("web.pin.where"))}</p></main>", scripts = false)

    /** A small page with one message (end of a phone login): [ok] the plugin is ready now. */
    fun message(text: String, ok: Boolean): Response = shell(
        "<main><div class=\"result\">" + (if (ok) "<div class=\"tick\" aria-hidden=\"true\">✓</div>" else "") +
            "<p class=\"msg${if (ok) " ok" else ""}\" role=\"status\">${esc(text)}</p>" +
            "<a class=\"btn pri\" href=\"/setup\">${esc(t("web.back_to_setup"))}</a></div></main>", scripts = false)

    /**
     * The page: [device] the TV's name, [plugins] the services in order, [customize] and [tools] the other groups;
     * [at] the section asked for (the address' `at`), [flash] the last save's message, [tvAnchor] the section the TV's
     * QR code pointed at.
     */
    fun page(device: String, plugins: List<Section>, customize: List<Section>, tools: List<Section>,
             at: String?, flash: SetupSessions.Flash?, tvAnchor: String, sig: String): Response {
        val all = plugins + customize + tools
        val ids = all.map { it.id }.toSet()
        val step = WebSetup.tvStep
        val firstOpen = plugins.firstOrNull { it.ready == false }
        val open = at?.takeIf { it in ids } ?: step?.anchor?.takeIf { it in ids } ?: tvAnchor.takeIf { it in ids } ?: firstOpen?.id
        val sb = StringBuilder("<main data-sig=\"").append(esc(sig)).append("\">")
        sb.append("<p class=\"tv\">").append(esc(device)).append("</p><h1>").append(esc(t("web.title"))).append("</h1><p class=\"lead\">")
            .append(esc(t("web.intro"))).append("</p>")
        nowCard(sb, plugins, all, step, tvAnchor)
        group(sb, t("web.group.setup"), plugins, open, flash, plugins)
        group(sb, t("web.group.customize"), customize, open, flash, plugins)
        group(sb, t("web.group.tools"), tools, open, flash, plugins)
        sb.append("</main>")
        return shell(sb.toString())
    }

    /**
     * On top: the wizard's step the TV shows („Gerade am Fernseher · Schritt 8 von 10“, its section one tap away), else
     * the section the TV's QR code opened, else how much is set up and what comes next.
     */
    private fun nowCard(sb: StringBuilder, plugins: List<Section>, all: List<Section>, step: WebSetup.TvStep?, tvAnchor: String) {
        val readyCount = plugins.count { it.ready == true }
        val next = plugins.firstOrNull { it.ready == false }
        sb.append("<section id=\"now\" class=\"now")
        if (step != null) {
            val s = all.firstOrNull { it.id == step.anchor }
            sb.append(if (s?.ready == true) " done" else "").append("\"><p class=\"eyebrow\">").append(esc(t("web.now.step", step.index, step.count)))
                .append("</p><h2>").append(esc(step.title)).append("</h2>")
            when {
                s == null -> sb.append("<p>").append(esc(t("web.now.on_tv"))).append("</p>")
                s.ready == true -> sb.append("<p>✓ ").append(esc(t("web.now.step_done"))).append("</p>")
                else -> { sb.append("<p>").append(esc(s.sub)).append("</p>"); openLink(sb, s.id, t("web.now.open", s.title), true) }
            }
        } else if (tvAnchor.isNotEmpty() && all.any { it.id == tvAnchor }) {
            val s = all.first { it.id == tvAnchor }
            sb.append("\"><p class=\"eyebrow\">").append(esc(t("web.now.from_tv"))).append("</p><h2>").append(esc(s.title)).append("</h2>")
                .append("<p>").append(esc(s.sub)).append("</p>")
            openLink(sb, s.id, t("web.now.show", s.title), true)
        } else if (next != null) {
            sb.append("\"><p class=\"eyebrow\">").append(esc(t("web.now.progress", readyCount, plugins.size))).append("</p><h2>")
                .append(esc(t("web.now.next", next.title))).append("</h2><p>").append(esc(next.sub)).append("</p>")
            openLink(sb, next.id, t("web.now.open", next.title), true)
        } else {
            sb.append(" done\"><p class=\"eyebrow\">").append(esc(t("web.now.progress", readyCount, plugins.size))).append("</p><h2>")
                .append(esc(t("web.now.all_done"))).append("</h2><p>").append(esc(t("web.now.all_done_text"))).append("</p>")
        }
        sb.append("</section>")
    }

    private fun group(sb: StringBuilder, title: String, sections: List<Section>, open: String?, flash: SetupSessions.Flash?, plugins: List<Section>) {
        if (sections.isEmpty()) return
        sb.append("<h2 class=\"group\">").append(esc(title)).append("</h2>")
        for (s in sections) section(sb, s, s.id == open || flash?.at == s.id, flash?.takeIf { it.at == s.id }, plugins)
    }

    /** A section's frame: the summary (title, short status, one line, „Ändern“/„Einrichten“) and its body. */
    private fun section(sb: StringBuilder, s: Section, open: Boolean, flash: SetupSessions.Flash?, plugins: List<Section>) {
        sb.append("<details class=\"sec\" id=\"").append(esc(s.id)).append("\"").append(if (open) " open" else "").append("><summary>")
            .append("<span class=\"s-main\"><span class=\"s-title\">").append(esc(s.title)).append("</span><span class=\"s-line\">")
        if (s.chip.isNotEmpty()) sb.append("<span class=\"chip ").append(s.chipKind).append("\">").append(esc(s.chip)).append("</span>")
        if (s.sub.isNotEmpty()) sb.append("<span class=\"s-sub\">").append(esc(s.sub)).append("</span>")
        val go = when (s.ready) { true -> t("web.sum.change"); false -> t("web.sum.set_up"); null -> t("web.sum.open") }
        sb.append("</span></span><span class=\"s-go\">").append(esc(go)).append("</span></summary><div class=\"body\">")
        if (flash != null) flash(sb, flash, s, plugins)
        s.body(sb)
        sb.append("</div></details>")
    }

    /**
     * The last save's message in its section; a save that connected the service is the success view: a big ✓, the
     * message, where the TV goes on (during the wizard) and the next open service as the one button.
     */
    private fun flash(sb: StringBuilder, f: SetupSessions.Flash, s: Section, plugins: List<Section>) {
        if (!f.connected) {
            sb.append("<p class=\"msg").append(if (f.ok) " ok" else "").append("\" role=\"status\" tabindex=\"-1\" data-flash>")
                .append(esc(f.text)).append("</p>")
            return
        }
        val next = plugins.firstOrNull { it.ready == false && it.id != s.id }
        sb.append("<div class=\"success\" role=\"status\" tabindex=\"-1\" data-flash><div class=\"tick\" aria-hidden=\"true\">✓</div><h3>")
            .append(esc(f.text)).append("</h3>")
        if (WebSetup.tvStep != null) sb.append("<p class=\"muted\">").append(esc(t("web.success.tv"))).append("</p>")
        if (next != null) openLink(sb, next.id, t("web.success.next", next.title), true)
        else sb.append("<p class=\"muted\">").append(esc(t("web.now.all_done"))).append("</p>")
        sb.append("</div>")
    }

    /** A link that opens section [id] (`?at=` without a script; the script opens it in place). */
    fun openLink(sb: StringBuilder, id: String, label: String, primary: Boolean) {
        sb.append("<a class=\"btn").append(if (primary) " pri" else "").append(" go\" href=\"/setup?at=").append(esc(id)).append("#").append(esc(id))
            .append("\" data-open=\"").append(esc(id)).append("\">").append(esc(label)).append("</a>")
    }

    /**
     * What the page's script compares to notice a change made elsewhere (the TV went on, a service connected on the
     * TV): the wizard's step and every section's status, hashed.
     */
    fun signature(sections: List<Section>): String {
        val st = WebSetup.tvStep
        val s = buildString {
            append(st?.let { "${it.anchor}:${it.index}:${it.count}" } ?: "-")
            for (x in sections) append('|').append(x.id).append(':').append(x.ready).append(':').append(x.chip)
        }
        return MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    /** The TV's name for the line on top (the box's device name, else its model). */
    fun deviceName(app: Context): String = try {
        android.provider.Settings.Global.getString(app.contentResolver, "device_name")
    } catch (e: Exception) { null }?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: t("web.device")

    // ---- small pieces ----------------------------------------------------------------------------------------------

    fun hidden(name: String, value: String) = "<input type=\"hidden\" name=\"${esc(name)}\" value=\"${esc(value)}\">"

    fun option(sb: StringBuilder, value: String, label: String, selected: Boolean) {
        sb.append("<option value=\"").append(esc(value)).append("\"").append(if (selected) " selected" else "").append(">").append(esc(label)).append("</option>")
    }

    fun check(sb: StringBuilder, name: String, id: String, label: String, on: Boolean) {
        sb.append("<label class=\"check\"><input type=\"checkbox\" name=\"").append(esc(name)).append("\" value=\"").append(esc(id)).append("\"")
            .append(if (on) " checked" else "").append("><span>").append(esc(label))
        if (label != id) sb.append(" <span class=\"muted id\">").append(esc(id)).append("</span>")
        sb.append("</span></label>")
    }

    /** A button: [kind] "pri" (the section's one primary action), "" (secondary) or "bad" (destructive, red outline). */
    fun button(sb: StringBuilder, label: String, kind: String) {
        sb.append("<button class=\"btn").append(if (kind.isNotEmpty()) " $kind" else "").append("\">").append(esc(label)).append("</button>")
    }

    /** A form that posts to [action]; the script saves it in place and refreshes section [at]. */
    fun form(sb: StringBuilder, action: String, at: String) {
        sb.append("<form method=\"post\" action=\"").append(esc(action)).append("\" data-ajax data-at=\"").append(esc(at)).append("\">")
    }

    /** Texts for the page's script, as JSON (org.json escapes "/", so a text can never close the script element). */
    fun json(map: Map<String, String>): String = JSONObject(map).toString()

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
}
