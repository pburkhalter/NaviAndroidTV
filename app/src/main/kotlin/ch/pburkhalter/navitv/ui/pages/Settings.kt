package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.settings.SettingItem
import ch.pburkhalter.navitv.settings.SettingsCategory
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.host.settingsHost

/**
 * Einstellungen (docs/design.md → Einstellungen; design 17 areas, 31–35 a category, 49/50/190–194 choice pages): the
 * [SettingsModel] drawn as the design's split list. The first view lists the
 * categories ("Bereiche") with the focused one explained in the panel on the left; a category is a list of its rows
 * ("Bildmodus · Standard") under its section headings, the panel explaining the focused row and offering its action; a
 * choice opens the choice page (selected ✓ vs. focus), the apps of a page a list to tick. Toggles switch in place,
 * volumes move with Left/Right on their row, removable entries take OK twice.
 */
class SettingsScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "settings"
    private val categories = SettingsModel.categories(settingsHost(act))
    private val first = AreasPage(this, categories)

    // Back from a subpage (the wizard, the phone page, a plugin's setup) returns to the category it was opened from.
    init { begin(first) }

    /** Opens the category [section] (a [SettingsCategory.id]: the API's navigate with a category). */
    override fun showSection(section: String) {
        val c = categories.firstOrNull { it.id == section } ?: return
        popToFirst()
        first.open(c)
    }
}

/** Geometry of the design's split list (render.py `split-list`), shared by the settings' views. */
@SuppressLint("ViewConstructor")
abstract class SettingsSplitPage(host: StackHost) : StackPage(host) {
    protected val backItem = back()
    protected val head = heading("", "")
    private val panel = put(PanelSurface(context, th.panel, th.panelRadius), m, px(278f), px(570f), px(540f))
    protected val hero = text(textPaint(th.displaySmall, th.ink, 700), m + px(36f), px(350f), px(498f), maxLines = 2)
    protected val meta = text(textPaint(th.body, th.muted), m + px(36f), px(398f), px(498f))
    private val desc2 = text(textPaint(th.body, th.ink), m + px(36f), px(453f), px(498f), maxLines = 2)
    private val desc4 = text(textPaint(th.body, th.ink), m + px(36f), px(453f), px(498f), maxLines = 4)
    /** A longer explanation (a7: six lines, the action at the panel's foot). */
    private val desc6 = text(textPaint(th.body, th.ink), m + px(36f), px(453f), px(498f), maxLines = 6)
    protected val action = TextButton(context, th, "", primary = true)
    protected val listX = m + px(646f)
    protected val list = ScrollList(context)
    protected val pad = rimPad(th)
    /** The row the panel explains (the focused one, or the last one before the focus went to the panel's action). */
    protected var shownRow: View? = null

    init {
        item(action, m + px(36f), px(520f), px(160f), th.buttonHeight)
        put(list, listX - pad, px(LIST_TOP) - pad, right - listX + 2 * pad, px(CONTENT_BOTTOM - LIST_TOP) + 2 * pad)
        // From the panel's action Right goes back to the row it explains (geometry would pick the nearest row); Up stays
        // (the geometry found a row of the list a few px higher and switched the explained row, V6).
        keys(action) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP ||
                code == KeyEvent.KEYCODE_DPAD_RIGHT && (shownRow?.takeIf { it.isShown }?.requestFocus() ?: list.first()?.requestFocus()) == true
        }
    }

    override val art: String? get() = th.pages["settings"]

    /** The panel: [label] (hero), [value] (muted), [text] (up to two lines with an action, four without), the action. */
    /** The panel's text runs to six lines and its action sits at the panel's foot (a7: the order page). */
    protected var longText = false

    protected fun panel(label: String, value: String, text: String, actionLabel: String, onAction: (() -> Unit)?) {
        val long = longText
        // A long name wraps to a second line in its size (render.py's word wrap; the type scale stays), and the panel's
        // lines and action below move down by one line.
        hero.text = label
        val shift = if (label.indexOf(' ') >= 0 && hero.paint.measureText(label) > px(498f)) hero.lineHeight else 0f
        if (meta.translationY != shift) { meta.translationY = shift; desc2.translationY = shift; desc4.translationY = shift; desc6.translationY = shift }
        meta.text = value
        val withAction = actionLabel.isNotEmpty() && onAction != null
        desc2.text = if (withAction && !long) text else ""
        desc4.text = if (withAction || long) "" else text
        desc6.text = if (long) text else ""
        action.visibility = if (withAction) VISIBLE else INVISIBLE
        if (withAction) {
            action.label = actionLabel
            action.onClick = onAction
            resize(action, action.widthFor())
            move(action, m + px(36f), px(if (long) 744f else 520f) + if (long) 0f else shift)
        }
    }

    /** A section heading in the list: [first] sits on the design's row title line (302), the others 32 px below a row. */
    protected fun headingView(text: String, first: Boolean, reuse: SlotText? = null): Pair<View, Int> {
        val v = reuse ?: SlotText(context, textPaint(th.section, th.ink, 700), 0f, pad.toFloat())
        v.baseline = px(if (first) 40f else 50f) + pad
        v.text = text
        v.layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
        return v to px(if (first) 70f else 80f).toInt()
    }

    /** A list row of the split list: 82 px in a slot of 100. */
    protected fun rowLayout(r: ListRow): Pair<View, Int> {
        r.layoutParams = android.view.ViewGroup.LayoutParams((right - listX).toInt() + 2 * pad, px(82f).toInt() + 2 * pad)
        return r to px(100f).toInt()
    }

    companion object {
        /** The list's top: the first heading's slot starts here (its baseline at 302, the first row at 332). */
        const val LIST_TOP = 262f
    }
}

/** The areas (17): the categories as rows, the focused one explained in the panel ("Anzeige öffnen"). */
@SuppressLint("ViewConstructor")
class AreasPage(host: StackHost, private val categories: List<SettingsCategory>) : SettingsSplitPage(host) {
    private val rows = categories.map { c -> ListRow(context, th).apply { title = c.label; link = true; payload = c } }
    /** The section headings per category ("Sprache · Bedienung · TV-Box"), made when the page is shown. */
    private val sections = HashMap<String, String>()

    init {
        head.first.text = t("settings.title")
        head.second.text = t("settings.subtitle")
        list.set(listOf(headingView(t("settings.areas"), true)) + rows.map { rowLayout(it) })
        rows.forEach { r ->
            r.onClick = { open(r.payload as SettingsCategory) }
            r.onFocusChangeListener = View.OnFocusChangeListener { v, has -> if (has) explain(v as ListRow) }
        }
        explain(rows[0])
    }

    override fun defaultFocus(): View = rows.firstOrNull { it === shownRow } ?: rows[0]

    override fun onShown() {
        sections.clear()
        (shownRow as? ListRow)?.let { explain(it) }
    }

    private fun explain(r: ListRow) {
        shownRow = r
        val c = r.payload as SettingsCategory
        val meta = sections.getOrPut(c.id) { c.headings().take(3).joinToString(" · ") }
        panel(c.label, meta, categoryText(c.id), t("settings.open_area", c.label)) { open(c) }
    }

    /** Opens [c]'s rows; Back returns here with [c] explained. */
    fun open(c: SettingsCategory) {
        rows.firstOrNull { it.payload === c }?.let { explain(it); if (isShown) it.requestFocus() }
        host.push(host.page(CategoryPage::class.java) { CategoryPage(host) }.also { it.bind(c) })
    }
}

/** One line about a category (the areas' panel and the category's subtitle). */
internal fun categoryText(id: String): String = when (id) {
    "general" -> t("settings.text.general")
    "look" -> t("settings.text.look")
    "sounds" -> t("settings.text.sounds")
    "watch" -> t("settings.text.watch")
    "music" -> t("settings.text.music")
    "sources" -> t("settings.text.sources")
    "home" -> t("settings.text.home")
    "services" -> t("settings.text.services")
    else -> t("settings.text.system")
}

/**
 * One entry of a category's list ([categoryEntries]): a section heading, or a row for [item] ([index] in the category's
 * items) with its section's heading and the notes before it (the panel shows them for a row without a line of its own).
 */
internal class CategoryEntry(val item: SettingItem, val index: Int, val section: String, val note: String)

/**
 * A category's list: its headings and a row per setting; a section's notes go to the panel of its rows. A section of
 * notes alone („Noch keine Quellen eingerichtet.“, no paired devices, the licences) lists each note as a row that only
 * reads, or nothing would reach it: no focus could go there and the panel would never show it. Actions that do not
 * apply now ([SettingItem.Action.visible]) are left out.
 */
internal fun categoryEntries(items: List<SettingItem>): List<CategoryEntry> {
    val out = ArrayList<CategoryEntry>(items.size)
    val notes = ArrayList<CategoryEntry>(2)
    var section = ""
    var note = ""
    var rows = 0
    fun closeSection() {
        if (rows == 0) out += notes
        notes.clear()
        rows = 0
    }
    for ((i, item) in items.withIndex()) {
        when (item) {
            is SettingItem.Heading -> {
                closeSection()
                section = item.text
                note = ""
                out += CategoryEntry(item, i, section, "")
            }
            is SettingItem.Note -> {
                notes += CategoryEntry(item, i, section, "")
                note = if (note.isEmpty()) item.text else note + " " + item.text
            }
            else -> {
                if (item is SettingItem.Action && !item.visible()) continue
                rows++
                out += CategoryEntry(item, i, section, note)
            }
        }
    }
    closeSection()
    return out
}

/**
 * A category (31–35): its rows under its section headings ("Anzeigesprache · Deutsch ›"); the panel explains the focused
 * row with its action (Ändern, Einschalten, Öffnen, Entfernen …). Rows are kept in a pool and rebound per category.
 */
@SuppressLint("ViewConstructor")
class CategoryPage(host: StackHost) : SettingsSplitPage(host) {
    private var category: SettingsCategory? = null
    private var items: List<SettingItem> = emptyList()
    private val rowPool = ArrayList<ListRow>()
    private val headPool = ArrayList<SlotText>()
    /** Each row's entry: its item, its section's heading and note. */
    private val bound = HashMap<ListRow, CategoryEntry>()
    private var armed: ListRow? = null

    override fun defaultFocus(): View? = shownRow?.takeIf { it.isShown && it.isFocusable } ?: list.first() ?: backItem

    fun bind(c: SettingsCategory) {
        if (category !== c) shownRow = null
        category = c
        head.first.text = c.label
        head.second.text = categoryText(c.id)
        rebuild()
    }

    /** Shown again (back from a choice): values and rows that come and go follow what changed. */
    override fun onShown() { if (category != null && bound.isNotEmpty()) rebuild(keep = true) }

    override fun onHidden() { disarm() }

    private fun rebuild(keep: Boolean = false) {
        val c = category ?: return
        val focusAt = (shownRow as? ListRow)?.let { r -> bound[r]?.index } ?: -1
        items = c.items()
        bound.clear()
        armed = null
        val views = ArrayList<Pair<View, Int>>()
        var rows = 0
        var heads = 0
        var target: ListRow? = null
        for (e in categoryEntries(items)) {
            val item = e.item
            if (item is SettingItem.Heading) {
                val h = headPool.getOrNull(heads) ?: SlotText(context, textPaint(th.section, th.ink, 700), 0f, pad.toFloat()).also { headPool += it }
                heads++
                views += headingView(item.text, views.isEmpty(), h)
                continue
            }
            val r = rowPool.getOrNull(rows) ?: newRow().also { rowPool += it }
            rows++
            bound[r] = e
            bindRow(r, item)
            views += rowLayout(r)
            // The focused row, or the one before it when it went (a reset that hides itself).
            if (e.index <= focusAt) target = r
        }
        list.set(views, keepScroll = keep)
        val first = target ?: list.first() as? ListRow
        shownRow = first
        first?.let { explain(it) } ?: panel(c.label, "", categoryText(c.id), "", null)
        if (keep && target != null && isShown) target.requestFocus()
    }

    private fun newRow(): ListRow = ListRow(context, th).also { r ->
        r.onClick = { activate(r) }
        r.onFocusChangeListener = View.OnFocusChangeListener { v, has ->
            if (has) explain(v as ListRow) else if (armed === v) disarm()
        }
        keys(r) { code -> slide(r, code) }
    }

    private fun bindRow(r: ListRow, item: SettingItem) {
        r.faded = false
        r.level = -1
        r.checked = false
        r.isFocusable = true
        when (item) {
            is SettingItem.Choice -> { r.title = item.label; r.value = item.current(); r.link = true }
            is SettingItem.Toggle -> { r.title = item.label; r.value = onOff(item.get()); r.link = false }
            is SettingItem.Slider -> { r.title = item.label; r.value = t("format.percent", item.get()); r.level = item.get(); r.link = false }
            is SettingItem.Action -> { r.title = item.label; r.value = item.value; r.link = item.run != null && item.chevron }
            is SettingItem.Removable -> { r.title = item.label; r.value = item.sub; r.link = false }
            is SettingItem.Info -> { r.title = item.label; r.value = item.value.replace("​", ""); r.link = false; r.isFocusable = item.stacked }
            is SettingItem.Apps -> { r.title = t("settings.apps_row"); r.value = ""; r.link = true; countApps(r, item) }
            is SettingItem.Order -> { r.title = item.label; r.value = orderValue(item); r.link = true }
            // A note of a section without rows ([categoryEntries]): it only reads, the panel shows it whole.
            is SettingItem.Note -> { r.title = item.text; r.value = ""; r.link = false }
            else -> {}
        }
    }

    private fun countApps(r: ListRow, item: SettingItem.Apps) =
        item.all(act) { all ->
            val n = all.count { item.isOn(it) }
            if (bound[r]?.item === item) r.value = if (n == 1) t("settings.n_apps_one", n) else t("settings.n_apps", n)
        }

    private fun onOff(on: Boolean) = if (on) t("common.on") else t("common.off")

    /** The panel explains [r]: its label, its value, its second line or its section's note, and its action. */
    private fun explain(r: ListRow) {
        shownRow = r
        val b = bound[r] ?: return
        val note = b.note
        when (val item = b.item) {
            is SettingItem.Choice -> panel(item.label, item.current(), item.describe?.invoke(item.get())?.ifEmpty { null } ?: note.ifEmpty { t("settings.choice_text") },
                t("settings.change")) { activate(r) }
            is SettingItem.Toggle -> panel(item.label, onOff(item.get()), item.subtitle().ifEmpty { note },
                if (item.get()) t("home.turn_off") else t("home.turn_on")) { activate(r) }
            is SettingItem.Slider -> panel(item.label, t("format.percent", item.get()), t("settings.slider_text"), "", null)
            is SettingItem.Action -> panel(item.label, item.value, item.sub.ifEmpty { note }, if (item.run != null) t("settings.open") else "", item.run?.let { { activate(r) } })
            is SettingItem.Removable -> panel(item.label, item.sub, note,
                if (armed === r) t("settings.remove_confirm") else if (r.faded) "" else t("settings.remove")) { activate(r) }
            is SettingItem.Info -> panel(item.label, "", item.value, "", null)
            is SettingItem.Apps -> panel(t("settings.apps_row"), r.value, note, t("settings.choose_apps")) { activate(r) }
            is SettingItem.Order -> panel(item.label, orderValue(item), item.text, t("settings.open")) { activate(r) }
            is SettingItem.Note -> panel(b.section.ifEmpty { category?.label.orEmpty() }, "", item.text, "", null)
            else -> {}
        }
    }

    /** OK on a row (or the panel's action for it). */
    private fun activate(r: ListRow) {
        val b = bound[r] ?: return
        when (val item = b.item) {
            is SettingItem.Choice -> host.push(host.page(ChoicePage::class.java) { ChoicePage(host) }.also {
                it.bindChoice(item, pathOf(b.section))
            })
            is SettingItem.Toggle -> { item.set(!item.get()); r.value = onOff(item.get()); refreshVisible(); explain(r) }
            // A row that comes or goes with it (the weather pictures' reset) follows at once.
            is SettingItem.Action -> { item.run?.invoke(); refreshVisible() }
            is SettingItem.Removable -> {
                if (r.faded) return
                if (armed !== r) { disarm(); armed = r; r.value = t("settings.remove_confirm") }
                else { item.remove(); armed = null; r.faded = true; r.value = t("common.removed") }
                explain(r)
            }
            is SettingItem.Apps -> host.push(host.page(ChoicePage::class.java) { ChoicePage(host) }.also {
                it.bindApps(item, pathOf(b.section))
            })
            is SettingItem.Order -> host.push(host.page(OrderPage::class.java) { OrderPage(host) }.also {
                it.bindOrder(item, category?.label.orEmpty(), categoryText(category?.id.orEmpty()))
            })
            else -> {}
        }
    }

    /** „3 von 4 sichtbar“. */
    private fun orderValue(item: SettingItem.Order): String = item.get().let { l -> t("settings.order.value", l.count { it.second }, l.size) }

    /** "Ansehen · Untertitel", or the category alone for rows without a heading (Fee). */
    private fun pathOf(section: String): String = category?.label.orEmpty().let { l -> if (section.isEmpty()) l else t("path", l, section) }

    /** Leaving an armed entry cancels the removal. */
    private fun disarm() {
        val r = armed ?: return
        armed = null
        (bound[r]?.item as? SettingItem.Removable)?.let { if (!r.faded) r.value = it.sub }
    }

    /** A toggle or choice may show or hide a row (the restart after a language change): rebuilt when that happens. */
    private fun refreshVisible() {
        val shown = bound.values.map { it.item }.toSet()
        if (items.any { it is SettingItem.Action && it.visible() != (it in shown) }) rebuild(keep = true)
    }

    /** Left/Right on a volume change it in its steps (the row stays focused at 0 and 100). */
    private fun slide(r: ListRow, code: Int): Boolean {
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
 * A choice (49/50, 190–194; render.py `choice`): "<Einstellung> wählen", what the value means, one row per value — the
 * chosen one with ✓, the focus its own rim. OK chooses and stays (Back returns). The apps of a page use the same view
 * with a ✓ per app that is on the page (OK adds or removes it).
 */
@SuppressLint("ViewConstructor")
class ChoicePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", "")
    private val hero = text(textPaint(th.displaySmall, th.ink, 700), m, px(332f), px(1400f))
    private val description = text(textPaint(th.body, th.muted), m, px(382f), px(1400f))
    private val list = ScrollList(context)
    private val pad = rimPad(th)
    private val pool = ArrayList<ListRow>()
    private var choice: SettingItem.Choice? = null
    private var apps: SettingItem.Apps? = null
    private var entries: List<AppEntry> = emptyList()

    init {
        put(list, m - pad, px(435f) - pad, px(1000f) + 2 * pad, px(CONTENT_BOTTOM - 435f) + 2 * pad)
    }

    override val art: String? get() = th.pages["settings"]

    override fun defaultFocus(): View? = rows().firstOrNull { it.checked && choice != null } ?: rows().firstOrNull() ?: backItem

    private fun rows(): List<ListRow> = (0 until list.childCount).mapNotNull { list.getChildAt(it) as? ListRow }

    private fun row(i: Int): ListRow = pool.getOrNull(i) ?: ListRow(context, th, th.calm).also { r ->
        pool += r
        r.layoutParams = android.view.ViewGroup.LayoutParams(px(1000f).toInt() + 2 * pad, px(80f).toInt() + 2 * pad)
        r.onClick = { picked(r) }
    }

    fun bindChoice(c: SettingItem.Choice, path: String) {
        choice = c
        apps = null
        head.first.text = c.label
        head.second.text = path
        hero.text = t("settings.choose", c.label)
        describe()
        list.set(c.options.mapIndexed { i, (value, label) ->
            row(i).apply { title = label; value.let { payload = it }; this.value = ""; link = false; level = -1; faded = false; checked = value == c.get() } to px(100f).toInt()
        })
    }

    fun bindApps(a: SettingItem.Apps, path: String) {
        choice = null
        apps = a
        head.first.text = if (a.page == "watch") t("settings.apps.watch") else t("settings.apps.music")
        head.second.text = path
        hero.text = t("settings.choose_apps")
        description.text = t("settings.apps.hint")
        list.set(emptyList())
        a.all(act) { all ->
            if (apps !== a) return@all
            entries = all
            list.set(all.mapIndexed { i, e ->
                row(i).apply { title = e.label; payload = e; value = ""; link = false; level = -1; faded = false; checked = a.isOn(e) } to px(100f).toInt()
            })
            if (isShown && unchosen()) list.first()?.requestFocus()
        }
    }

    private fun describe() {
        val c = choice ?: return
        description.text = c.describe?.invoke(c.get())?.ifEmpty { null } ?: t("settings.choice_text")
    }

    private fun picked(r: ListRow) {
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
 * A list to switch on and off and put in order (owner 2026-11-29, draft a7: Für dich's rows): the panel says what it is,
 * how many show, how to move one and offers „Standard wiederherstellen“; each row is its number, its name (a muted hint
 * after it), „An“ / „Aus“ and the ⇅ handle. OK on a row switches it; Right reaches its handle, OK there lifts the row,
 * Up/Down move it, OK puts it down, Back puts it back where it was. Every change is kept at once.
 */
@SuppressLint("ViewConstructor")
class OrderPage(host: StackHost) : SettingsSplitPage(host) {
    private var item: SettingItem.Order? = null
    private var rows: List<Pair<String, Boolean>> = emptyList()
    private val views = ArrayList<OrderRow>()
    private val title = SlotText(context, textPaint(th.section, th.ink, 700), 0f, pad.toFloat())
    /** The row being moved (its index now) and the order before it was lifted. */
    private var lifted = -1
    private var before: List<Pair<String, Boolean>> = emptyList()

    init { longText = true }

    override fun defaultFocus(): View? = views.firstOrNull() ?: backItem

    fun bindOrder(o: SettingItem.Order, category: String, text: String) {
        item = o
        head.first.text = category
        head.second.text = text
        lifted = -1
        rows = o.get()
        while (views.size < rows.size) views += OrderRow(context, th).also { r -> r.onClick = { clicked(r) }; keys(r) { code -> key(r, code) } }
        list.set(listOf(headingView(o.label, true, title)) + views.take(rows.size).map { r ->
            r.layoutParams = android.view.ViewGroup.LayoutParams((right - listX).toInt() + 2 * pad, px(82f).toInt() + 2 * pad)
            r to px(100f).toInt()
        })
        show()
    }

    /** Rows and panel for [rows]. */
    private fun show() {
        val o = item ?: return
        rows.forEachIndexed { i, (id, on) ->
            val (name, hint) = o.names(id)
            views[i].bind(i + 1, name, hint, on, lifted == i)
        }
        panel(o.title, o.meta?.invoke(rows.size, rows.count { it.second }) ?: t("settings.for_you.meta", rows.size, rows.count { it.second }, o.what),
            o.text, t("settings.order.reset")) {
            o.set(null)
            rows = o.get()
            lifted = -1
            show()
        }
    }

    private fun clicked(r: OrderRow) {
        val o = item ?: return
        val i = views.indexOf(r)
        if (i !in rows.indices) return
        when {
            lifted == i -> { lifted = -1; o.set(rows) }
            r.onHandle -> { lifted = i; before = rows }
            else -> { rows = rows.toMutableList().also { it[i] = it[i].first to !it[i].second }; o.set(rows) }
        }
        show()
    }

    /** Right/Left between the row and its handle; Up/Down move a lifted row. */
    private fun key(r: OrderRow, code: Int): Boolean {
        val i = views.indexOf(r)
        if (lifted == i) {
            val to = when (code) { KeyEvent.KEYCODE_DPAD_UP -> i - 1; KeyEvent.KEYCODE_DPAD_DOWN -> i + 1; else -> return code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT }
            if (to !in rows.indices) return true
            rows = rows.toMutableList().also { val x = it[i]; it[i] = it[to]; it[to] = x }
            lifted = to
            show()
            views[to].onHandle = true
            views[to].requestFocus()
            return true
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (!r.onHandle) r.onHandle = true; true }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (r.onHandle) { r.onHandle = false; true } else false
            else -> false
        }
    }

    /** Back while a row is lifted puts it back where it was. */
    override fun dismiss(): Boolean {
        if (lifted < 0) return false
        val at = before.indexOfFirst { it.first == rows[lifted].first }
        rows = before
        lifted = -1
        show()
        views.getOrNull(at)?.requestFocus()
        return true
    }
}

/**
 * One row of an [OrderPage] (a7): the number on an ink disc (faint when off), the name (and a hint), „An“/„Aus“ and the
 * ⇅ handle; focused it is the rows' light fill with the rim, or, on its handle ([onHandle]), the handle has the rim;
 * lifted it is the primary fill with the rim and a soft shadow.
 */
@SuppressLint("ViewConstructor")
class OrderRow(ctx: android.content.Context, th: ch.pburkhalter.navitv.theme.Theme) : FocusItem(ctx, th) {
    var onHandle = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private var n = 0
    private var name = ""
    private var hint = ""
    private var on = true
    private var lifted = false
    private val fillOn = fillPaint(th.rowFill)
    private val fillOff = fillPaint(th.veil)
    private val focusFill = fillPaint(th.focusFill)
    private val liftFill = fillPaint(th.primary)
    private val shadow = fillPaint(withAlpha(th.ink, 0x1F))
    private val disc = fillPaint(th.ink)
    private val num = textPaint(th.caption, th.light, 700, android.graphics.Paint.Align.CENTER)
    private val label = textPaint(th.bodyLarge, th.ink, 600)
    private val hintPaint = textPaint(th.px(21f), th.muted)
    private val state = textPaint(th.px(22f), th.ink, 600, android.graphics.Paint.Align.RIGHT)
    private val handle = fillPaint(withAlpha(th.light, 0x80))
    private val handleOn = fillPaint(th.light)
    private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND; color = th.ink
    }
    private val icon = android.graphics.Path()
    private val handleBox = android.graphics.RectF()
    private val shadowBox = android.graphics.RectF()

    init {
        radius = th.rowRadius
        fairyX = 0.97f; fairyY = 0.06f; fairyScale = 0.4f
    }

    fun bind(n: Int, name: String, hint: String, on: Boolean, lifted: Boolean) {
        this.n = n; this.name = name; this.hint = hint; this.on = on; this.lifted = lifted
        contentDescription = name
        if (!lifted && !isFocused) onHandle = false
        invalidate()
    }

    override fun sized() {
        val cx = box.right - th.px(60f)
        val r = th.px(26f)
        handleBox.set(cx - r, box.centerY() - r, cx + r, box.centerY() + r)
        icon.rewind()
        val s = th.px(24f)
        Glyphs.add(icon, Glyphs.UPDOWN, cx - s / 2, box.centerY() - s / 2, s)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (!gainFocus && !lifted) onHandle = false
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        // The rim goes around the row, or around the handle while it has the focus (not lifted).
        if (isFocused && onHandle && !lifted) {
            drawOver(canvas, box, true)
            rimOuter(canvas, handleBox, handleBox.height() / 2)
            canvas.drawCircle(handleBox.centerX(), handleBox.centerY(), handleBox.height() / 2, handleOn)
            canvas.drawPath(icon, stroke)
            rimInner(canvas, handleBox, handleBox.height() / 2)
            return
        }
        if (lifted) { shadowBox.set(box); shadowBox.offset(th.px(6f), th.px(10f)); canvas.drawRoundRect(shadowBox, radius, radius, shadow) }
        super.onDraw(canvas)
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, when { lifted -> liftFill; focused -> focusFill; on -> fillOn; else -> fillOff })
        val cy = r.centerY()
        val dx = r.left + th.px(40f)
        disc.alpha = if (on) 0xE6 else 0x40
        canvas.drawCircle(dx, cy, th.px(17f), disc)
        num.color = if (on) th.light else th.ink
        canvas.drawText(n.toString(), dx, cy + num.textSize * 0.36f, num)
        val base = cy + label.textSize * 0.36f
        label.color = if (on) th.ink else th.muted
        label.typeface = weight(if (on) 600 else 400)
        val x = r.left + th.px(76f)
        canvas.drawText(name, x, base, label)
        if (hint.isNotEmpty()) canvas.drawText(hint, x + label.measureText(name) + th.px(16f), base, hintPaint)
        state.color = if (on) th.ink else th.muted
        state.typeface = weight(if (on) 600 else 400)
        canvas.drawText(if (on) t("common.on") else t("common.off"), r.right - th.px(120f), base, state)
        canvas.drawCircle(handleBox.centerX(), handleBox.centerY(), handleBox.height() / 2, if (lifted) handleOn else handle)
        canvas.drawPath(icon, stroke)
    }
}

