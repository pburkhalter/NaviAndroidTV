package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.settings.SettingItem
import ch.pburkhalter.navitv.settings.SettingsCategory
import ch.pburkhalter.navitv.settings.SettingsLive
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.SlotText
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.pages.categoryEntries
import ch.pburkhalter.navitv.ui.pages.categoryText
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint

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

    override fun onShown() {
        if (category != null && bound.isNotEmpty()) rebuild(keep = true)
        follow()
    }

    override fun onHidden() {
        disarm()
        SettingsLive.unlisten(this)
    }

    /** Rows that change by themselves (an update found, [SettingsLive]) are built again while the category shows. */
    private fun follow() = SettingsLive.listen(this) { id -> if (id == category?.id && isShown) rebuild(keep = true) }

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
        keys(r) { code -> slide(r, code) }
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
            is SettingItem.Action -> explainText(item.label, item.value, item.sub.ifEmpty { note })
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
        label = SettingsModel.appsTitle(a.page)
        explainText(t("settings.choose_apps"), path, SettingsModel.appsHint(a.page))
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
