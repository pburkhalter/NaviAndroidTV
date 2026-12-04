package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.settingsHost
import ch.pburkhalter.navitv.settings.SettingsCategory
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.categoryText
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackScreen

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
