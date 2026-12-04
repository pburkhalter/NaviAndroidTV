package ch.pburkhalter.navitv.api.setup

import android.content.Context
import ch.pburkhalter.navitv.api.HttpServer
import ch.pburkhalter.navitv.api.setup.SetupHtml.esc
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.plugins.PluginRegistry

/**
 * The services' sections (each plugin's [PhoneStep]s; no HTML in plugins). In the wizard's order, then the rest. A
 * section shows what is done first (✓), then its steps: the plugin's own numbering („1. …“) becomes a numbered step,
 * consecutive fields of the plugin are one form with one button (Home Assistant's address and token), a saved secret
 * reads „gespeichert“ and is never sent back, the first action is the section's one primary button and a sign-out or
 * reset is outlined in red.
 */
internal object SetupSections {
    /** The wizard's order (TV, remote access, library, Spotify, home), then the rest; unknown plugins after these. */
    val ORDER = listOf("samsungtv", "cec", "tailscale", "jellyfin", "spotify", "homeassistant", "seerr", "psn", "nintendo", "swisscomtv")

    /** A key of an action that undoes something (signs out, removes, resets): a red outline, never the primary button. */
    private val DESTRUCTIVE = Regex("(?i)sign_?out|log_?out|remove|reset|clear|delete|forget|unpair")
    /** A plugin's own step number („3. Den Wert einfügen“). */
    private val NUMBERED = Regex("^(\\d{1,2})\\.\\s+(.+)$", RegexOption.DOT_MATCHES_ALL)
    private const val SHORT_MAX = 24

    /** A plugin as the page shows it; plain data, so the rendering is tested without a box. */
    class PluginView(
        val id: String,
        val name: String,
        val description: String,
        val ready: Boolean,
        val text: String,
        val short: String?,
        val steps: List<PhoneStep>,
        /** The plugin's [ch.pburkhalter.navitv.core.Field] keys (stored by Navi: consecutive ones share one form). */
        val fieldKeys: Set<String>,
        /** Current plain values (never a secret's). */
        val values: Map<String, String>,
        /** Secret inputs that hold a value (shown as „gespeichert“). */
        val savedSecrets: Set<String>,
    )

    fun views(app: Context, askedFor: Set<String>): List<PluginView> {
        val cfg = Config.get(app)
        return PluginRegistry.toSetUp(askedFor).mapNotNull { p ->
            val steps = try { p.phoneSteps() } catch (e: Exception) { android.util.Log.w(HttpServer.TAG, "${p.id}: phone steps failed: ${e.message}"); emptyList() }
            if (steps.isEmpty()) return@mapNotNull null
            val st = try { p.status() } catch (e: Exception) { null }
            val inputs = steps.filterIsInstance<PhoneStep.Input>()
            val settings = cfg.plugin(p.id)
            PluginView(p.id, p.name, description(p), st?.ready == true, st?.text.orEmpty(), st?.short, steps, p.fields.map { it.key }.toSet(),
                inputs.filter { !it.secret }.associate { it.key to settings.optString(it.key) },
                inputs.filter { it.secret && Secrets.has(app, "${p.id}.${it.key}") }.map { it.key }.toSet())
        }.sortedBy { v -> ORDER.indexOf(v.id).let { if (it < 0) ORDER.size else it } }
    }

    private fun description(p: Plugin) = try { p.description } catch (e: Exception) { "" }

    fun section(v: PluginView): SetupHtml.Section {
        val chip = chip(v)
        return SetupHtml.Section(v.id, v.name, chip, if (v.ready) "ok" else "warn", sub(v, chip), v.ready) { render(it, v) }
    }

    /** The short status for the chip (≤ [SHORT_MAX] characters): the plugin's short one, else its status' first part. */
    fun chip(v: PluginView): String {
        v.short?.takeIf { it.isNotBlank() }?.let { return it.take(SHORT_MAX + 8) }
        val head = v.text.substringBefore(" · ").trim()
        return if (head.isNotEmpty() && head.length <= SHORT_MAX) head else t(if (v.ready) "web.status.ready" else "web.status.open")
    }

    /** The summary's line: when set up, the rest of the status („Verbunden mit …“), else what the service is for. */
    fun sub(v: PluginView, chip: String): String {
        if (!v.ready) return v.description
        val rest = if (v.text.startsWith(chip)) v.text.removePrefix(chip).trimStart(' ', '·').trim() else v.text.trim()
        return rest.ifEmpty { v.description }
    }

    /** Steps grouped for the page: done ones first, consecutive field inputs in one form. */
    class Block(val steps: List<PhoneStep>) {
        val first get() = steps.first()
        val actionable get() = first is PhoneStep.Link || first is PhoneStep.Input || first is PhoneStep.Action
        val destructive get() = (first as? PhoneStep.Action)?.let { DESTRUCTIVE.containsMatchIn(it.key) } == true
    }

    fun blocks(steps: List<PhoneStep>, fieldKeys: Set<String>): List<Block> {
        val out = ArrayList<Block>()
        val ordered = steps.filterIsInstance<PhoneStep.Done>() + steps.filter { it !is PhoneStep.Done }
        var form: MutableList<PhoneStep>? = null
        for (s in ordered) {
            if (s is PhoneStep.Input && s.key in fieldKeys) {
                val f = form
                if (f != null && f.isNotEmpty() && NUMBERED.find(s.label) == null) { f += s; continue }
                form = mutableListOf<PhoneStep>(s).also { out += Block(it) }
                continue
            }
            form = null
            out += Block(listOf(s))
        }
        return out
    }

    /** „3. Den Wert einfügen“ → ("3", "Den Wert einfügen"); else (null, text). */
    fun numbered(text: String): Pair<String?, String> =
        NUMBERED.find(text.trim())?.let { it.groupValues[1] to it.groupValues[2] } ?: (null to text)

    fun render(sb: StringBuilder, v: PluginView) {
        val blocks = blocks(v.steps, v.fieldKeys)
        val primary = blocks.indexOfFirst { it.actionable && !it.destructive }
        var n = 0
        for ((i, b) in blocks.withIndex()) {
            val kind = if (i == primary) "pri" else if (b.destructive) "bad" else ""
            val s = b.first
            val (num, label) = when (s) {
                is PhoneStep.Text -> numbered(s.text)
                is PhoneStep.Link -> numbered(s.label)
                is PhoneStep.Input -> numbered(s.label)
                is PhoneStep.Action -> numbered(s.label)
                else -> null to ""
            }
            if (num != null) sb.append("<div class=\"step\"><span class=\"n\" aria-hidden=\"true\">").append(num).append("</span><div class=\"st\">")
            when (s) {
                is PhoneStep.Done -> sb.append("<p class=\"done\">").append(esc(s.text)).append("</p>")
                is PhoneStep.Text -> sb.append("<p>").append(esc(label)).append("</p>")
                // Only web pages, and they learn nothing about this page (no opener, no referrer).
                is PhoneStep.Link -> if (s.url.startsWith("https://") || s.url.startsWith("http://"))
                    sb.append("<a class=\"btn ext").append(if (kind.isNotEmpty()) " $kind" else "").append("\" target=\"_blank\" rel=\"noopener noreferrer\" href=\"")
                        .append(esc(s.url)).append("\">").append(esc(label)).append("</a>")
                is PhoneStep.Copy -> {
                    val id = "${v.id}-c${n++}"
                    sb.append("<p class=\"lab\">").append(esc(s.label)).append("</p><div class=\"copy\"><code id=\"").append(esc(id)).append("\">")
                        .append(esc(s.value)).append("</code><button type=\"button\" class=\"mini\" data-copy=\"").append(esc(id)).append("\">")
                        .append(esc(t("web.copy"))).append("</button></div>")
                }
                is PhoneStep.Input -> n = form(sb, v, b.steps.filterIsInstance<PhoneStep.Input>(), label, kind, n)
                is PhoneStep.Action -> {
                    SetupHtml.form(sb, "/setup/input", v.id)
                    sb.append(SetupHtml.hidden("plugin", v.id)).append(SetupHtml.hidden("key", s.key)).append(SetupHtml.hidden("value", "1"))
                        .append(SetupHtml.hidden("action", "1"))
                    SetupHtml.button(sb, label, kind)
                    sb.append("</form>")
                }
            }
            if (num != null) sb.append("</div></div>")
        }
    }

    /**
     * One form for [inputs] (`v.<key>` each, in order: an address before its token). Beside each field „Einfügen“ (the
     * clipboard where the browser lets the page read it, else the field focused with a hint to paste by hand). A saved
     * secret's field stays empty with „gespeichert“; empty keeps it.
     */
    private fun form(sb: StringBuilder, v: PluginView, inputs: List<PhoneStep.Input>, firstLabel: String, kind: String, start: Int): Int {
        var n = start
        SetupHtml.form(sb, "/setup/input", v.id)
        sb.append(SetupHtml.hidden("plugin", v.id))
        for ((i, s) in inputs.withIndex()) {
            val id = "${v.id}-f${n++}"
            val saved = s.secret && s.key in v.savedSecrets
            sb.append("<label class=\"lab\" for=\"").append(esc(id)).append("\">").append(esc(if (i == 0) firstLabel else s.label)).append("</label>")
                .append("<div class=\"field\"><input id=\"").append(esc(id)).append("\" name=\"v.").append(esc(s.key))
                .append("\" autocomplete=\"off\" autocapitalize=\"none\" autocorrect=\"off\" spellcheck=\"false\" ")
            if (s.secret) sb.append("type=\"password\"").append(if (saved) " placeholder=\"${esc(t("web.saved_secret"))}\"" else " required")
            else sb.append("type=\"text\" value=\"").append(esc(v.values[s.key].orEmpty())).append("\" required")
            sb.append("><button type=\"button\" class=\"mini\" data-paste=\"").append(esc(id)).append("\">").append(esc(t("web.paste"))).append("</button></div>")
                .append("<small class=\"hint\" id=\"").append(esc(id)).append("-p\" hidden></small>")
            if (saved) sb.append("<small class=\"hint ok\">✓ ").append(esc(t("web.secret_saved"))).append("</small>")
            if (s.hint.isNotEmpty()) sb.append("<small class=\"hint\">").append(esc(s.hint)).append("</small>")
        }
        val label = inputs.lastOrNull { it.button.isNotEmpty() }?.button
            ?: if (inputs.size > 1 && !v.ready) t("web.connect") else t("web.save")
        SetupHtml.button(sb, label, kind)
        sb.append("</form>")
        return n
    }
}
