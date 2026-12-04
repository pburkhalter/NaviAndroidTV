package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.settingsHost
import ch.pburkhalter.navitv.settings.SettingItem
import ch.pburkhalter.navitv.settings.SettingsCategory
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.BaselineText
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.ui.pages.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.pages.Fitted
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.ScrollList
import ch.pburkhalter.navitv.ui.pages.SlotText
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.StackScreen
import ch.pburkhalter.navitv.ui.pages.categoryEntries
import ch.pburkhalter.navitv.ui.pages.categoryText
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.keys
import ch.pburkhalter.navitv.ui.pages.textPaint
import ch.pburkhalter.navitv.ui.pages.wrap

/** Fokus's Einstellungen (docs/designs/fokus/einstellungen*.png); null never: the settings always exist. */
internal fun focusSettings(act: PageActivity, th: Theme): Screen = FocusSettingsScreen(act, th)

/**
 * Einstellungen in Fokus (docs/designs.md → Fokus): the [SettingsModel] as a split list the other way round — the rows
 * at the left (categories, then a category's rows under small headings), the focused one explained at the right in
 * plain text (no panel, no action button: OK on the row does what the panel's action did in Klar). A choice's values
 * are listed under the explanation with the current one marked; OK opens Klar's choice page (it works under Fokus).
 */
class FocusSettingsScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "settings"
    private val categories = SettingsModel.categories(settingsHost(act))
    private val first = FocusAreasPage(this, categories)

    init { begin(first) }

    override fun showSection(section: String) {
        val c = categories.firstOrNull { it.id == section } ?: return
        popToFirst()
        first.open(c)
    }
}

/** The geometry of Fokus's split list: rows at the left, the explanation at the right. */
@SuppressLint("ViewConstructor")
abstract class FocusSplitPage(host: StackHost) : StackPage(host) {
    protected val rowW = px(720f)
    protected val rowH = px(58f)
    protected val list = ScrollList(context)
    protected val rimRoom = FRow.room(th)
    private val textX = m + px(864f)
    private val textW = px(760f)
    private val hero = text(textPaint(th.px(52f), th.ink, 700), textX, px(195f), textW, maxLines = 2)
    private val meta = text(textPaint(th.px(24f), th.muted), textX, px(240f), textW)
    private val desc = text(textPaint(th.px(24f), th.ink, 300), textX, px(292f), textW, maxLines = 5)
    /** A choice's values under the explanation: name, description, the current one's dot. */
    private val optNames = ArrayList<BaselineText>()
    private val optDescs = ArrayList<BaselineText>()
    private val optDots = ArrayList<Dot>()
    private val optBacks = ArrayList<View>()
    protected val detailAction = FButton(context, th, t("focus.system.open_instructions"), centred = true)
    private val technical = text(textPaint(px(23f), th.ink).apply {
        typeface = android.graphics.Typeface.MONOSPACE
    }, textX, px(292f), textW, maxLines = 6)
    /** The row the right side explains. */
    protected var shownRow: View? = null

    init {
        put(list, m - rimRoom, px(LIST_TOP) - rimRoom, rowW + 2 * rimRoom, px(CONTENT_BOTTOM - LIST_TOP) + 2 * rimRoom)
        list.pad = rimRoom.toInt()
        for (i in 0 until MAX_OPTIONS) {
            val y = px(OPTIONS_TOP + i * OPTION_GAP)
            optBacks += put(View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(th.calm)
                    cornerRadius = px(12f)
                }
            }, textX, y - px(38f), px(680f), px(56f))
            optNames += text(textPaint(th.px(26f), th.ink, 400), textX + px(20f), y, px(560f))
            optDescs += text(textPaint(th.px(20f), th.muted), textX + px(20f), y, px(520f))
            optDots += put(Dot(context, th), textX + px(640f), y - px(14f), px(16f), px(16f))
        }
        val h = px(58f)
        item(detailAction, textX, px(395f), detailAction.wantedWidth(h), h)
        detailAction.visibility = GONE
        keys(detailAction) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT && shownRow?.requestFocus() == true }
        showOptions(emptyList(), "")
    }

    /** The right side: [label] big, [value] muted, [text] up to five lines. */
    protected fun explainText(label: String, value: String, text: String) {
        hero.text = label
        technical.text = ""
        detailAction.visibility = GONE
        meta.text = value
        desc.text = text
        val headingLines = wrap(label, hero.paint, textW, 2).size
        val headingShift = (headingLines - 1).coerceAtLeast(0) * hero.lineHeight
        meta.translationY = headingShift
        desc.translationY = headingShift
        val lines = if (text.isEmpty()) 0 else wrap(text, desc.paint, textW, 5).size
        val shift = headingShift + desc.lineHeight * (lines - 2).coerceAtLeast(0)
        for (v in optNames) v.translationY = shift
        for (v in optDots) v.translationY = shift
        for (v in optBacks) v.translationY = shift
        technical.translationY = headingShift
        detailAction.translationY = headingShift
        for (i in optDescs.indices) optDescs[i].translationY = shift
    }

    /** A choice's [options] (value → label) with their descriptions; [current] marked. Empty: none shown. */
    protected fun explainTechnical(label: String, value: String) {
        explainText(label, "", "")
        technical.text = value.replace('​', ' ')
    }

    protected fun showOptions(options: List<Triple<String, String, String>>, current: String, compact: Boolean = false) {
        for (i in 0 until MAX_OPTIONS) {
            val o = options.getOrNull(i)
            optNames[i].text = o?.second.orEmpty()
            optDescs[i].text = o?.third.orEmpty()
            optDescs[i].translationX = if (o == null) 0f else optNames[i].paint.measureText(o.second) + px(16f)
            val selected = o != null && o.first == current
            optDots[i].check = compact
            optDots[i].alpha = if (selected) 1f else 0f
            optBacks[i].visibility = if (compact && selected) VISIBLE else INVISIBLE
        }
    }

    /** A section heading in the list (small, muted). */
    protected fun headingView(text: String, first: Boolean, reuse: SlotText? = null): Pair<View, Int> {
        val v = reuse ?: SlotText(context, textPaint(th.px(21f), th.muted, 500), 0f, rimRoom)
        v.baseline = px(if (first) 22f else 44f) + rimRoom
        v.text = text
        v.layoutParams = ViewGroup.LayoutParams(-1, -1)
        return v to px(if (first) 34f else 56f).toInt()
    }

    protected fun rowLayout(r: FRow): Pair<View, Int> {
        r.layoutParams = ViewGroup.LayoutParams((rowW + 2 * rimRoom).toInt(), (rowH + 2 * rimRoom).toInt())
        // The slot holds the row with its rim room (ScrollList draws whole children only: an overlap hid them all).
        return r to (rowH + 2 * rimRoom + px(2f)).toInt()
    }

    /** The muted dot that marks a choice's current value. */
    @SuppressLint("ViewConstructor")
    private class Dot(ctx: Context, th: Theme) : View(ctx) {
        private val p = fillPaint(th.ink)
        var check = false
            set(value) { if (field != value) { field = value; invalidate() } }
        override fun onDraw(canvas: Canvas) {
            if (!check) canvas.drawCircle(width / 2f, height / 2f, width / 3f, p)
            else {
                p.strokeWidth = 2f
                canvas.drawLine(width * .10f, height * .52f, width * .38f, height * .79f, p)
                canvas.drawLine(width * .38f, height * .79f, width * .9f, height * .19f, p)
            }
        }
    }

    companion object {
        /** The list's top (design px): under the header line. */
        const val LIST_TOP = 150f
        private const val MAX_OPTIONS = 6
        private const val OPTIONS_TOP = 420f
        private const val OPTION_GAP = 64f
    }
}

/** The categories: one row each, the focused one explained (its sections and one line about it). */
@SuppressLint("ViewConstructor")
class FocusAreasPage(host: StackHost, private val categories: List<SettingsCategory>) : FocusSplitPage(host) {
    private val rows = categories.map { c -> FRow(context, th).apply { title = c.label; link = true; payload = c } }
    private val sections = HashMap<String, String>()

    override val crumb: String get() = t("settings.title")

    init {
        list.set(rows.map { rowLayout(it) })
        rows.forEach { r ->
            r.onClick = { open(r.payload as SettingsCategory) }
            r.onFocusChangeListener = View.OnFocusChangeListener { v, has -> if (has) explain(v as FRow) }
        }
        explain(rows[0])
    }

    override fun defaultFocus(): View = rows.firstOrNull { it === shownRow } ?: rows[0]

    override fun onShown() {
        sections.clear()
        (shownRow as? FRow)?.let { explain(it) }
    }

    private fun explain(r: FRow) {
        shownRow = r
        val c = r.payload as SettingsCategory
        explainText(c.label, sections.getOrPut(c.id) { c.headings().take(4).joinToString(" · ") }, categoryText(c.id))
    }

    /** Opens [c]'s rows; Back returns here with [c] focused. */
    fun open(c: SettingsCategory) {
        rows.firstOrNull { it.payload === c }?.let { explain(it); if (isShown) it.requestFocus() }
        host.push(host.page(FocusCategoryPage::class.java) { FocusCategoryPage(host) }.also { it.bind(c) })
    }
}

/**
 * A category: its rows under their headings; the focused row explained at the right (a choice with its values). The
 * behaviour is Klar's CategoryPage: toggles switch in place, volumes move with Left/Right, removable entries take OK
 * twice, a choice, the apps of a page and an order open their own page.
 */
@SuppressLint("ViewConstructor")
class FocusCategoryPage(host: StackHost) : FocusSplitPage(host) {
    private var category: SettingsCategory? = null
    private var items: List<SettingItem> = emptyList()
    private val rowPool = ArrayList<FRow>()
    private val headPool = ArrayList<SlotText>()
    private val bound = HashMap<FRow, ch.pburkhalter.navitv.ui.pages.CategoryEntry>()
    private var armed: FRow? = null

    override val crumb: String? get() = category?.label

    override fun defaultFocus(): View? = shownRow?.takeIf { it.isShown && it.isFocusable } ?: list.first()

    fun bind(c: SettingsCategory) {
        if (category !== c) shownRow = null
        category = c
        rebuild()
    }

    override fun onShown() { if (category != null && bound.isNotEmpty()) rebuild(keep = true) }

    override fun onHidden() { disarm() }

    private fun rebuild(keep: Boolean = false) {
        val c = category ?: return
        val focusAt = (shownRow as? FRow)?.let { r -> bound[r]?.index } ?: -1
        items = c.items()
        bound.clear()
        armed = null
        val views = ArrayList<Pair<View, Int>>()
        var rows = 0
        var heads = 0
        var target: FRow? = null
        for (e in categoryEntries(items)) {
            val item = e.item
            if (item is SettingItem.Heading) {
                val h = headPool.getOrNull(heads) ?: SlotText(context, textPaint(th.px(21f), th.muted, 500), 0f, rimRoom).also { headPool += it }
                heads++
                views += headingView(item.text, views.isEmpty(), h)
                continue
            }
            val r = rowPool.getOrNull(rows) ?: newRow().also { rowPool += it }
            rows++
            bound[r] = e
            bindRow(r, item)
            views += rowLayout(r)
            if (e.index <= focusAt) target = r
        }
        list.set(views, keepScroll = keep)
        val first = target ?: list.first() as? FRow
        shownRow = first
        first?.let { explain(it) } ?: explainText(c.label, "", categoryText(c.id))
        if (keep && target != null && isShown) target.requestFocus()
    }

    private fun newRow(): FRow = FRow(context, th).also { r ->
        r.onClick = { activate(r) }
        r.onFocusChangeListener = View.OnFocusChangeListener { v, has ->
            if (has) explain(v as FRow) else if (armed === v) disarm()
        }
        keys(r) { code ->
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT && detailAction.isShown) detailAction.requestFocus()
            else slide(r, code)
        }
    }

    private fun bindRow(r: FRow, item: SettingItem) {
        r.faded = false
        r.level = -1
        r.toggle = null
        r.isFocusable = true
        when (item) {
            is SettingItem.Choice -> { r.title = item.label; r.value = item.current(); r.link = false }
            is SettingItem.Toggle -> { r.title = item.label; r.value = ""; r.toggle = item.get(); r.link = false }
            is SettingItem.Slider -> { r.title = item.label; r.value = t("format.percent", item.get()); r.level = item.get(); r.link = false }
            is SettingItem.Action -> { r.title = item.label; r.value = item.value; r.link = item.run != null && item.chevron }
            is SettingItem.Removable -> { r.title = item.label; r.value = item.sub; r.link = false }
            is SettingItem.Info -> { r.title = item.label; r.value = if (item.stacked) "" else item.value; r.link = item.stacked; r.isFocusable = item.stacked }
            is SettingItem.Apps -> { r.title = t("settings.apps_row"); r.value = ""; r.link = true; countApps(r, item) }
            is SettingItem.Order -> { r.title = item.label; r.value = orderValue(item); r.link = true }
            is SettingItem.Note -> { r.title = item.text; r.value = ""; r.link = false }
            else -> {}
        }
    }

    private fun countApps(r: FRow, item: SettingItem.Apps) =
        item.all(act) { all ->
            val n = all.count { item.isOn(it) }
            if (bound[r]?.item === item) r.value = if (n == 1) t("settings.n_apps_one", n) else t("settings.n_apps", n)
        }

    private fun onOff(on: Boolean) = if (on) t("common.on") else t("common.off")

    private fun explain(r: FRow) {
        shownRow = r
        val b = bound[r] ?: return
        val note = b.note
        var options = emptyList<Triple<String, String, String>>()
        var current = ""
        var compact = false
        when (val item = b.item) {
            is SettingItem.Choice -> {
                compact = item.label == t("settings.start_style.label")
                val description = item.describe?.invoke(item.get())?.ifEmpty { null }
                explainText(item.label, if (compact) "" else item.current(), description ?: note.ifEmpty { t("settings.choice_text") })
                options = item.options.map { (v, l) -> Triple(v, l, if (compact) "" else item.describe?.invoke(v).orEmpty()) }
                current = item.get()
            }
            is SettingItem.Toggle -> explainText(item.label, onOff(item.get()), item.subtitle().ifEmpty { note })
            is SettingItem.Slider -> explainText(item.label, t("format.percent", item.get()), t("settings.slider_text"))
            is SettingItem.Action -> {
                val install = item.label == t("share.install_other")
                explainText(if (install) t("focus.system.install_title") else item.label, item.value, item.sub.ifEmpty { note })
                if (install && item.run != null) {
                    detailAction.onClick = item.run
                    detailAction.visibility = VISIBLE
                }
            }
            is SettingItem.Removable -> explainText(item.label, if (armed === r) t("settings.remove_confirm") else item.sub, note)
            is SettingItem.Info -> explainTechnical(item.label, item.value)
            is SettingItem.Apps -> explainText(t("settings.apps_row"), r.value, note)
            is SettingItem.Order -> explainText(item.label, orderValue(item), item.text)
            is SettingItem.Note -> explainText(b.section.ifEmpty { category?.label.orEmpty() }, "", item.text)
            else -> {}
        }
        // A long list of values (languages, players) stays on its own page: only a few are listed here.
        showOptions(if (options.size in 2..6) options else emptyList(), current, compact)
    }

    private fun activate(r: FRow) {
        val b = bound[r] ?: return
        when (val item = b.item) {
            is SettingItem.Choice -> host.push(host.page(FocusChoicePage::class.java) { FocusChoicePage(host) }.also { it.bindChoice(item, pathOf(b.section)) })
            is SettingItem.Toggle -> { item.set(!item.get()); r.toggle = item.get(); refreshVisible(); explain(r) }
            is SettingItem.Action -> { item.run?.invoke(); refreshVisible() }
            is SettingItem.Removable -> {
                if (r.faded) return
                if (armed !== r) { disarm(); armed = r; r.value = t("settings.remove_confirm") }
                else { item.remove(); armed = null; r.faded = true; r.value = t("common.removed") }
                explain(r)
            }
            is SettingItem.Apps -> host.push(host.page(FocusChoicePage::class.java) { FocusChoicePage(host) }.also { it.bindApps(item, pathOf(b.section)) })
            is SettingItem.Order -> host.push(host.page(FocusOrderPage::class.java) { FocusOrderPage(host) }.also {
                it.bindOrder(item, category?.label.orEmpty(), categoryText(category?.id.orEmpty()))
            })
            else -> {}
        }
    }

    private fun orderValue(item: SettingItem.Order): String = item.get().let { l -> t("settings.order.value", l.count { it.second }, l.size) }

    private fun pathOf(section: String): String = category?.label.orEmpty().let { l -> if (section.isEmpty()) l else t("path", l, section) }

    private fun disarm() {
        val r = armed ?: return
        armed = null
        (bound[r]?.item as? SettingItem.Removable)?.let { if (!r.faded) r.value = it.sub }
    }

    private fun refreshVisible() {
        val shown = bound.values.map { it.item }.toSet()
        if (items.any { it is SettingItem.Action && it.visible() != (it in shown) }) rebuild(keep = true)
    }

    private fun slide(r: FRow, code: Int): Boolean {
        val item = bound[r]?.item as? SettingItem.Slider ?: return false
        val d = when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> -item.step; KeyEvent.KEYCODE_DPAD_RIGHT -> item.step; else -> return false }
        val v = (item.get() + d).coerceIn(0, 100)
        if (v != item.get()) item.set(v)
        r.level = item.get()
        r.value = t("format.percent", item.get())
        explain(r)
        return true
    }
}

/**
 * Fokus's list row: the title at the left, the value muted at the right (a switch for a toggle, a bar for a volume, ›
 * for a link); idle no fill, focused a white fill with dark text (the design's focus for rows). Paints change only
 * when the focus changes; the title is cut once per text and width.
 */
@SuppressLint("ViewConstructor")
class FRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var link = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A toggle's state (a switch at the right); null: no switch. */
    var toggle: Boolean? = null
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A volume 0..100 (a bar at the right); < 0: none. */
    var level = -1
        set(v) { if (v == field) return; field = v; invalidate() }
    var faded = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The chosen value of a choice, an app on the page (a ✓ at the right). */
    var checked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** An order's row: its grip ⇅ at the right; [gripFocus] while the focus is on it; [lifted] while it moves. */
    var grip = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var gripFocus = false
        set(v) { if (v == field) return; field = v; recolor(isFocused); invalidate() }
    var lifted = false
        set(v) { if (v == field) return; field = v; recolor(isFocused); invalidate() }

    private val titleFit = Fitted(textPaint(th.px(24f), th.ink, 400))
    private val valuePaint = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
    private val valueFit = Fitted(valuePaint)
    private val chevron = textPaint(th.px(26f), th.muted, 400, Paint.Align.RIGHT)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val trackOff = fillPaint(0x33FFFFFF)
    private val trackOn = fillPaint(th.on)
    private val knob = fillPaint(th.ink)
    private val bar = fillPaint(th.ink)
    private val barTrack = fillPaint(th.track)
    private val sw = RectF()
    private val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val checkPath = android.graphics.Path()
    private val gripText = textPaint(th.px(26f), th.ink, 400, Paint.Align.CENTER)
    private val gripDisc = fillPaint(th.ink)

    init {
        radius = th.px(10f)
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (!gainFocus && !lifted) gripFocus = false
        recolor(gainFocus)
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** Dark text on the white fill (the row focused, not on its grip; or lifted), else the page's ink. */
    private fun recolor(focused: Boolean) {
        val dark = focused && !gripFocus || lifted
        val ink = if (dark) FocusHeader.FOCUS_INK else th.ink
        val muted = if (dark) DARK_MUTED else th.muted
        titleFit.paint.color = ink
        valuePaint.color = muted
        chevron.color = muted
        knob.color = ink
        bar.color = ink
        check.color = ink
    }

    override fun onDraw(canvas: Canvas) {
        val r = box
        val f = isFocused
        if (f && !gripFocus || lifted) canvas.drawRoundRect(r, radius, radius, lit)
        val base = r.centerY() - (valuePaint.ascent() + valuePaint.descent()) / 2
        var right = r.right - th.px(20f)
        if (link) { canvas.drawText("›", right, base, chevron); right -= th.px(30f) }
        if (grip) {
            val cx = right - th.px(18f)
            val dark = f && !gripFocus || lifted
            if (gripFocus && !lifted) canvas.drawCircle(cx, r.centerY(), th.px(24f), gripDisc)
            gripText.color = if (dark || gripFocus) FocusHeader.FOCUS_INK else th.ink
            canvas.drawText("⇅", cx, base, gripText)
            right -= th.px(60f)
        }
        if (checked) {
            val cx = right - th.px(14f)
            val cy = r.centerY()
            checkPath.rewind()
            checkPath.moveTo(cx - th.px(10f), cy); checkPath.lineTo(cx - th.px(3f), cy + th.px(8f)); checkPath.lineTo(cx + th.px(11f), cy - th.px(10f))
            canvas.drawPath(checkPath, check)
            right -= th.px(44f)
        }
        toggle?.let { on ->
            val w = th.px(50f)
            val h = th.px(28f)
            sw.set(right - w, r.centerY() - h / 2, right, r.centerY() + h / 2)
            canvas.drawRoundRect(sw, h / 2, h / 2, if (on) trackOn else trackOff)
            val k = h / 2 - th.px(3f)
            canvas.drawCircle(if (on) sw.right - h / 2 else sw.left + h / 2, sw.centerY(), k, knob)
            right -= w + th.px(20f)
        }
        if (level >= 0) {
            val w = th.px(200f)
            val h = th.px(6f)
            val cy = r.centerY()
            canvas.drawRoundRect(right - w, cy - h / 2, right, cy + h / 2, h / 2, h / 2, barTrack)
            canvas.drawRoundRect(right - w, cy - h / 2, right - w + w * level / 100f, cy + h / 2, h / 2, h / 2, bar)
            right -= w + th.px(20f)
        }
        val x = r.left + th.px(20f)
        if (value.isNotEmpty() && right > x) {
            val shown = valueFit.of(value, (right - x) * .66f)
            canvas.drawText(shown, right, base, valuePaint)
            right -= valuePaint.measureText(shown) + th.px(24f)
        }
        val p = titleFit.paint
        p.alpha = if (faded) 0x80 else 0xFF
        canvas.drawText(titleFit.of(title, right - x), x, r.centerY() - (p.ascent() + p.descent()) / 2, p)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        /** The muted text on a focused (white) row. */
        private const val DARK_MUTED = 0xFF3A3D44.toInt()

        /** Room around a row for its rim (the list's padding). */
        fun room(th: Theme): Float = ch.pburkhalter.navitv.ui.pages.rimPad(th).toFloat()
    }
}


/**
 * A choice in Fokus (Klar's ChoicePage, in rows): the values at the left, the chosen one with ✓; at the right the
 * setting and what the chosen value means. OK chooses and stays (Back returns). The apps of a page the same way, a ✓
 * per app that is on the page (OK adds or removes it).
 */
@SuppressLint("ViewConstructor")
class FocusChoicePage(host: StackHost) : FocusSplitPage(host) {
    private val pool = ArrayList<FRow>()
    private var choice: SettingItem.Choice? = null
    private var apps: SettingItem.Apps? = null
    private var label = ""

    override val crumb: String get() = label

    override fun defaultFocus(): View? = rows().firstOrNull { it.checked && choice != null } ?: rows().firstOrNull()

    private fun rows(): List<FRow> = (0 until list.childCount).mapNotNull { list.getChildAt(it) as? FRow }

    private fun row(i: Int): FRow = pool.getOrNull(i) ?: FRow(context, th).also { r ->
        pool += r
        r.onClick = { picked(r) }
    }

    fun bindChoice(c: SettingItem.Choice, path: String) {
        choice = c
        apps = null
        label = c.label
        describe(path)
        list.set(c.options.mapIndexed { i, (value, l) ->
            rowLayout(row(i).apply { title = l; payload = value; this.value = ""; link = false; level = -1; toggle = null; faded = false; checked = value == c.get() })
        })
    }

    fun bindApps(a: SettingItem.Apps, path: String) {
        choice = null
        apps = a
        label = if (a.page == "watch") t("settings.apps.watch") else t("settings.apps.music")
        explainText(t("settings.choose_apps"), path, t("settings.apps.hint"))
        list.set(emptyList())
        a.all(act) { all ->
            if (apps !== a) return@all
            list.set(all.mapIndexed { i, e: AppEntry ->
                rowLayout(row(i).apply { title = e.label; payload = e; value = ""; link = false; level = -1; toggle = null; faded = false; checked = a.isOn(e) })
            })
            if (isShown && unchosen()) list.first()?.requestFocus()
        }
    }

    private fun describe(path: String = "") {
        val c = choice ?: return
        explainText(t("settings.choose", c.label), path.ifEmpty { c.current() },
            c.describe?.invoke(c.get())?.ifEmpty { null } ?: t("settings.choice_text"))
    }

    private fun picked(r: FRow) {
        val c = choice
        if (c != null) {
            val v = r.payload as? String ?: return
            if (v != c.get()) c.set(v)
            rows().forEach { it.checked = it.payload == c.get() }
            describe()
            return
        }
        val a = apps ?: return
        val e = r.payload as? AppEntry ?: return
        r.checked = a.toggle(e)
    }
}

/**
 * A list to switch on and off and put in order (Klar's OrderPage, in Fokus's rows): „1  Weiterschauen · An“ with its
 * grip ⇅. OK on a row switches it; Right reaches its grip, OK there lifts the row (white), Up/Down move it, OK puts it
 * down, Back puts it back where it was. At the right what it is, how many show and how to move one; „Standard
 * wiederherstellen“ as a button under it. Every change is kept at once.
 */
@SuppressLint("ViewConstructor")
class FocusOrderPage(host: StackHost) : FocusSplitPage(host) {
    private var item: SettingItem.Order? = null
    private var rows: List<Pair<String, Boolean>> = emptyList()
    private val views = ArrayList<FRow>()
    private var lifted = -1
    private var before: List<Pair<String, Boolean>> = emptyList()
    private var category = ""
    private val reset = item(FButton(context, th, t("settings.order.reset")), m + px(864f), px(560f), px(380f), px(56f))

    override val crumb: String? get() = item?.label

    init {
        reset.onClick = {
            item?.let { o ->
                o.set(null)
                rows = o.get()
                lifted = -1
                show()
            }
        }
    }

    override fun defaultFocus(): View? = views.firstOrNull()

    fun bindOrder(o: SettingItem.Order, category: String, text: String) {
        item = o
        this.category = category
        lifted = -1
        rows = o.get()
        while (views.size < rows.size) views += FRow(context, th).also { r -> r.grip = true; r.onClick = { clicked(r) }; keys(r) { code -> key(r, code) } }
        list.set(views.take(rows.size).map { rowLayout(it) })
        show()
    }

    private fun show() {
        val o = item ?: return
        rows.forEachIndexed { i, (id, on) ->
            val (name, hint) = o.names(id)
            val v = views[i]
            v.title = "${i + 1}   " + if (hint.isNotEmpty()) "$name · $hint" else name
            v.value = if (on) t("common.on") else t("common.off")
            v.faded = !on
            v.lifted = lifted == i
        }
        explainText(o.title, o.meta?.invoke(rows.size, rows.count { it.second }) ?: t("settings.for_you.meta", rows.size, rows.count { it.second }, o.what), o.text)
    }

    private fun clicked(r: FRow) {
        val o = item ?: return
        val i = views.indexOf(r)
        if (i !in rows.indices) return
        when {
            lifted == i -> { lifted = -1; r.gripFocus = false; o.set(rows) }
            r.gripFocus -> { lifted = i; before = rows }
            else -> { rows = rows.toMutableList().also { it[i] = it[i].first to !it[i].second }; o.set(rows) }
        }
        show()
    }

    private fun key(r: FRow, code: Int): Boolean {
        val i = views.indexOf(r)
        if (lifted == i) {
            val to = when (code) { KeyEvent.KEYCODE_DPAD_UP -> i - 1; KeyEvent.KEYCODE_DPAD_DOWN -> i + 1; else -> return code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT }
            if (to !in rows.indices) return true
            rows = rows.toMutableList().also { val x = it[i]; it[i] = it[to]; it[to] = x }
            lifted = to
            r.gripFocus = false
            show()
            views[to].gripFocus = true
            views[to].requestFocus()
            return true
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (!r.gripFocus) { r.gripFocus = true; true } else false }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (r.gripFocus) { r.gripFocus = false; true } else false
            else -> false
        }
    }

    override fun dismiss(): Boolean {
        if (lifted < 0) return false
        val at = before.indexOfFirst { it.first == rows[lifted].first }
        rows = before
        lifted = -1
        for (v in views) v.gripFocus = false
        show()
        views.getOrNull(at)?.requestFocus()
        return true
    }
}
