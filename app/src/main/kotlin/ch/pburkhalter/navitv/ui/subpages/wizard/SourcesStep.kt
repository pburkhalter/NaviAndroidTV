package ch.pburkhalter.navitv.ui.subpages.wizard

import android.view.View
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.ExternalSource
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.TvRouting
import ch.pburkhalter.navitv.ui.dp

/**
 * Quellen (draft e8): the external sources as a list — the box's own input, each source with its input (✓), hidden
 * ones faint, „Neue Quelle“. OK on a source: detect its input (switch the TV to it; Navi reads the TV's input and
 * switches back), its category, hide/show. Passed over by itself without a TV that switches inputs (after „nur
 * HDMI-CEC“).
 */
class SourcesStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.SOURCES
    override val name get() = t("wizard.sources.name")
    override val hint get() = t("wizard.sources.hint")
    override val later get() = t("wizard.later.sources")
    override val icon get() = R.drawable.ic_sports_esports

    private val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private val foot = para(act, t("wizard.sources.foot"), 10.5f)
    @Volatile private var detecting: String? = null
    private var firstRow: View? = null

    override fun title() = t("wizard.sources.title")
    override fun text() = t("wizard.sources.text")

    override fun done(): Boolean {
        val s = cfg.sources.filter { it.enabled }
        return s.isNotEmpty() && s.all { it.source.isNotEmpty() }
    }

    override fun summary() = t("wizard.sources.summary", cfg.sources.count { it.enabled && it.source.isNotEmpty() })

    override fun build() {
        body.addView(caption(act, t("wizard.sources.caption")))
        body.addView(rows)
        body.addView(foot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 6.dp })
    }

    override fun enter(forward: Boolean) {
        val tvReady = PluginRegistry.tv()?.status()?.ready == true
        if (cfg.tvPlugin == Config.TV_NONE || (!tvReady && !cfg.demo)) { h.notNeeded(this); return }
        showList()
    }

    override fun exit() { detecting = null; super.exit() }

    override fun focus(): View? = if (done()) null else firstRow

    override fun onBack(): Boolean {
        if (foot.visibility == View.VISIBLE) return false
        showList(); firstRow?.requestFocus()
        return true
    }

    private fun row(title: String, sub: String, icon: Int, trail: String = "", trailColor: Int = 0xFFFFFFFF.toInt(), go: (() -> Unit)?): RowCard {
        val r = RowCard(act, 38, info = go == null)
        r.icon = act.getDrawable(icon); r.title = title; r.subtitle = sub; r.trail = trail; r.trailColor = trailColor
        r.onClick = go
        rows.addRow(r, rows.childCount == 0, r.glowPad, gap = 5)
        if (firstRow == null && go != null) firstRow = r
        return r
    }

    private fun clear(withFoot: Boolean) {
        rows.removeAllViews()
        firstRow = null
        foot.visibility = if (withFoot) View.VISIBLE else View.GONE
    }

    private fun showList() {
        clear(true)
        val box = cfg.boxSource.substringAfter(':', "")
        row(t("wizard.sources.box"), "Navi", R.drawable.ic_tv, input(box).ifEmpty { "?" }, h.green, null).faint = true
        for (c in cfg.sources) {
            val waiting = detecting == c.id
            val sub = buildString {
                append(ExternalSource.categoryName(c.category))
                if (!c.enabled) append(" · ").append(t("wizard.sources.hidden"))
                if (waiting) append(" · ").append(t("wizard.sources.switch_now_short"))
            }
            val (trail, color) = when {
                waiting -> t("wizard.sources.waiting") to h.accent
                !c.enabled -> "–" to 0xB3FFFFFF.toInt()
                c.source.isNotEmpty() -> "${input(c.source.substringAfter(':'))} ✓" to h.green
                else -> "?" to 0xB3FFFFFF.toInt()
            }
            row(c.name, sub, iconOf(c.category), trail, color) { menu(c) }.faint = !c.enabled
        }
        row(t("wizard.sources.new"), t("wizard.sources.new_hint"), R.drawable.ic_add, go = { categories() }).chevron = true
        h.changed(this)
    }

    /** An input as people read it: „HDMI3“ → „HDMI 3“. */
    private fun input(s: String) = s.replace(Regex("^HDMI(\\d)"), "HDMI $1")

    private fun iconOf(cat: String) = when (cat) {
        ExternalSource.CONSOLE -> R.drawable.ic_sports_esports
        ExternalSource.PLAYER -> R.drawable.ic_video_library
        ExternalSource.LIVE -> R.drawable.ic_tv
        else -> R.drawable.ic_input
    }

    /** OK on a source: what to do with it. */
    private fun menu(c: ExternalSource) {
        clear(false)
        val cats = ExternalSource.CATEGORIES
        val nextCat = cats[(cats.indexOf(c.category) + 1).mod(cats.size)]
        row(t("wizard.sources.detect"), c.name, R.drawable.ic_input) { detect(c) }
        row(t("wizard.sources.category", ExternalSource.categoryName(c.category), ExternalSource.categoryName(nextCat)), "", iconOf(nextCat)) {
            update(c.id) { it.copy(category = nextCat) }; showList()
        }
        row(if (c.enabled) t("wizard.sources.hide") else t("wizard.sources.show"), "", R.drawable.ic_remove) {
            update(c.id) { it.copy(enabled = !it.enabled) }; showList()
        }
        row(t("common.back"), "", R.drawable.ic_arrow_back_ios_new) { showList(); firstRow?.requestFocus() }
        firstRow?.requestFocus()
    }

    private fun update(id: String, f: (ExternalSource) -> ExternalSource) = cfg.setSources(cfg.sources.map { if (it.id == id) f(it) else it })

    private fun categories() {
        clear(false)
        for (cat in ExternalSource.CATEGORIES) row(ExternalSource.categoryName(cat), "", iconOf(cat)) { presets(cat) }
        row(t("common.back"), "", R.drawable.ic_arrow_back_ios_new) { showList(); firstRow?.requestFocus() }
        firstRow?.requestFocus()
    }

    private fun presets(cat: String) {
        clear(false)
        for (p in presets().filter { it.category == cat }) row(p.name, "", iconOf(cat)) { add(p) }
        row(t("common.back"), "", R.drawable.ic_arrow_back_ios_new) { categories() }
        firstRow?.requestFocus()
    }

    private fun add(p: ExternalSource) {
        val ids = cfg.sources.map { it.id }.toSet()
        var id = p.id
        var n = 2
        while (id in ids) id = "${p.id}${n++}"
        val src = p.copy(id = id, enabled = true)
        cfg.setSources(cfg.sources + src)
        detect(src)
    }

    /** Waits (2 min at most) until the TV is on another input than the box's, takes it, and puts the TV back on the box. */
    private fun detect(c: ExternalSource) {
        detecting = c.id
        showList()
        val boxRef = cfg.boxSource
        Bg.flows.execute {
            val until = System.currentTimeMillis() + 120_000
            var found: String? = null
            while (detecting == c.id && System.currentTimeMillis() < until) {
                Thread.sleep(1500)
                val cur = TvRouting.currentRef() ?: continue
                if (cur != boxRef) { found = cur; break }
            }
            val ref = found
            if (ref != null) {
                val hdmi = ref.substringAfter("HDMI", "0").toIntOrNull() ?: 0
                Bg.main.post { update(c.id) { it.copy(source = ref, hdmi = hdmi, enabled = true, hint = "") } }
                Thread.sleep(1500)
                TvRouting.showBoxQuietly(act)
            }
            Bg.main.post {
                if (detecting == c.id) detecting = null
                if (h.all.getOrNull(h.steps.index) === this && foot.visibility == View.VISIBLE) showList()
            }
        }
    }

    private companion object {
        fun preset(cat: String, id: String, name: String, short: String, color: Int) =
            ExternalSource(id, name, short, 0, color, true, "", "", short, cat)

        /** New sources to pick from; names in the UI language (stored as typed, changeable through the API). */
        fun presets() = listOf(
            preset(ExternalSource.CONSOLE, "ps5", "PlayStation 5", "PS5", 0xFF1E3F9A.toInt()),
            preset(ExternalSource.CONSOLE, "switch", "Nintendo Switch", "Switch", 0xFFC0283A.toInt()),
            preset(ExternalSource.CONSOLE, "xbox", "Xbox", "Xbox", 0xFF1F7A34.toInt()),
            preset(ExternalSource.CONSOLE, "pc", t("wizard.preset.pc"), "PC", 0xFF4A3A8C.toInt()),
            preset(ExternalSource.CONSOLE, "console", t("wizard.preset.console"), t("wizard.preset.console_short"), 0xFF3A4A6A.toInt()),
            preset(ExternalSource.PLAYER, "appletv", "Apple TV", "Apple TV", 0xFF3A3A44.toInt()),
            preset(ExternalSource.PLAYER, "bluray", t("wizard.preset.bluray"), t("wizard.preset.bluray_short"), 0xFF1B4F9C.toInt()),
            preset(ExternalSource.PLAYER, "streaming", t("wizard.preset.streaming"), t("wizard.preset.streaming_short"), 0xFF6A3A8C.toInt()),
            preset(ExternalSource.PLAYER, "player", t("wizard.preset.player"), t("wizard.preset.player_short"), 0xFF3A5A6A.toInt()),
            preset(ExternalSource.OTHER, "camera", t("wizard.preset.camera"), t("wizard.preset.camera_short"), 0xFF5A4A3A.toInt()),
            preset(ExternalSource.OTHER, "laptop", t("wizard.preset.laptop"), t("wizard.preset.laptop_short"), 0xFF3A4A5A.toInt()),
            preset(ExternalSource.OTHER, "other", t("wizard.preset.other"), t("wizard.preset.other_short"), 0xFF4A4A5A.toInt()),
            preset(ExternalSource.LIVE, "live", t("source.category.live"), t("source.category.live"), 0xFF2E4A78.toInt()),
        )
    }
}
