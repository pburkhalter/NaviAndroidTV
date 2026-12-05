package ch.pburkhalter.navitv.settings

import android.content.Context
import ch.pburkhalter.navitv.data.AppEntry

/**
 * The settings as data (docs/design.md → Einstellungen): categories, each a list of items of one kind per kind of
 * setting. UI-free: Einstellungen renders them as the design's split lists and choice pages (ui/pages/Settings).
 * A setting is added once, here ([SettingsModel]).
 *
 * Getters are read where a value is shown (a renderer asks again after a change); texts are made when a category is
 * built ([SettingsCategory.items]), like every UI text.
 */
sealed class SettingItem {
    /** A section heading ("Sprache", "TV-Box"); never repeats the row under it. */
    class Heading(val text: String) : SettingItem()

    /** A short explanation of the section it follows (one or two lines). */
    class Note(val text: String) : SettingItem()

    /** On/off: OK switches. [sub] is a second line; [describe] one per state instead (what "off" stops), null = [sub]. */
    class Toggle(
        val label: String, val sub: String = "", val get: () -> Boolean, val describe: ((Boolean) -> String)? = null,
        val set: (Boolean) -> Unit,
    ) : SettingItem() {
        /** The second line for the current state. */
        fun subtitle(): String = describe?.invoke(get()) ?: sub
    }

    /** One of a few values ([options]: value → label); [describe] explains a value (a second line), null = nothing. */
    class Choice(
        val label: String, val options: List<Pair<String, String>>, val get: () -> String, val set: (String) -> Unit,
        val describe: ((String) -> String)? = null,
    ) : SettingItem() {
        fun current(): String = options.firstOrNull { it.first == get() }?.second ?: options.firstOrNull()?.second.orEmpty()
    }

    /** A level 0..100 in [step]s (Left/Right); [set] runs after every step. */
    class Slider(val label: String, val get: () -> Int, val step: Int = 5, val set: (Int) -> Unit) : SettingItem()

    /**
     * Opens or does something ([run]; null = nothing to do), with an optional status [value] ("bereit", "Einrichten").
     * [visible] hides it while it does not apply (the restart after a language change).
     */
    class Action(
        val label: String, val sub: String = "", val value: String = "", val chevron: Boolean = true,
        val visible: () -> Boolean = { true }, val run: (() -> Unit)?,
    ) : SettingItem()

    /** An entry that can be removed (a tile, a scene, a paired client): OK, then OK again. */
    class Removable(val label: String, val sub: String, val remove: () -> Unit) : SettingItem()

    /** Read-only: [label] and [value]; [stacked] for a long value (a fingerprint). */
    class Info(val label: String, val value: String, val stacked: Boolean = false) : SettingItem()

    /**
     * A list of parts to switch on and off and put in order (owner 2026-11-29, A7: Für dich's rows): [title] and
     * [text] explain it, [names] each id's label and a muted hint after it, [get] the ids in order with their state,
     * [set] keeps a new order (null: the standard).
     */
    class Order(
        val label: String, val title: String, val text: String, val what: String, val names: (String) -> Pair<String, String>,
        val get: () -> List<Pair<String, Boolean>>, val set: (List<Pair<String, Boolean>>?) -> Unit,
        /** The panel's count line for (parts, parts on); null: Für dich's („6 Reihen · 4 sichtbar · Filme“). */
        val meta: ((Int, Int) -> String)? = null,
    ) : SettingItem()

    /** Which apps a page (watch, music) shows: all apps, each on or off; [toggle] returns the new state. */
    class Apps(val page: String, val all: (Context, (List<AppEntry>) -> Unit) -> Unit, val isOn: (AppEntry) -> Boolean, val toggle: (AppEntry) -> Boolean) : SettingItem()
}

/**
 * A category of the settings ("Allgemein", "Klänge" …); [items] builds its rows (texts made now, values read later);
 * [headings] its section headings in order without building it (the areas' overview lists the first ones).
 */
class SettingsCategory(
    val id: String, val label: String, val icon: Int, val headings: () -> List<String>, val items: () -> List<SettingItem>,
)

/** What the settings need from the launcher, so the model stays free of views. */
interface SettingsHost {
    val context: Context
    /** Opens a page or subpage (wizard, phone, setup:<plugin>, share). */
    fun open(key: String)
    /** Relaunches Navi (a new language). */
    fun restart()
    /** The system Navi runs on (System's info); read ahead on a worker, never I/O here. */
    fun platform(): Platform
}

/**
 * The system under Navi as Einstellungen → System shows it (owner 2026-12-05): [os] its name and version („Android 12
 * (API 31)“; the Tizen app: „Tizen 5.0“), [osBuilt] the system's build date and [patch] its security patch (epoch ms;
 * null: none or not known), [kernel] the kernel's release („Linux 5.10.66“; null: not known) and [kernelBuilt] its
 * build date (null: not known). Facts only; the model words them.
 */
class Platform(val os: String, val osBuilt: Long?, val patch: Long?, val kernel: String?, val kernelBuilt: Long?)
