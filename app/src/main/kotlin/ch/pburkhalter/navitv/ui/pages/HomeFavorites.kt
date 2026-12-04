package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * „Favoriten bearbeiten“ (Zuhause's „Favoriten bearbeiten ›“, a full list's link): the favourites as on Zuhause (one
 * row of tiles at 350) with „Entfernen“ under each. OK picks a tile up (`primary`), the arrows move it (Left/Up one place
 * earlier, Right/Down one later), OK puts it down; the order is stored then, and when the view is left with one still
 * picked up. The ways to add one: „Alle Geräte“ and „Szenen“ (owner 2026-11-28: scenes are favourites too; there OK
 * opens a device's or a scene's page with „☆ Zu Favoriten“), under „Weitere hinzufügen“, or under the sentence while
 * there are none; with six, none.
 */
@SuppressLint("ViewConstructor")
class FavoritesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("home.edit_title"), t("path", t("home.title"), t("home.favorites")))
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW * 0.6f, text = t("home.favorites"))
    private val count = text(textPaint(th.caption, th.muted, 400, android.graphics.Paint.Align.RIGHT), right, px(310f), px(400f))
    private val tileW = (contentW - (HomeFavorites.MAX - 1) * th.cardGap) / HomeFavorites.MAX
    private val tiles = List(HomeFavorites.MAX) { i ->
        item(FavoriteTile(context, th).apply { onClick = { pick(i) } }, m + i * (tileW + th.cardGap), px(350f), tileW, px(190f))
    }
    private val removes = List(HomeFavorites.MAX) { i ->
        val p = IconPill(context, th, t("home.remove"), R.drawable.ic_home_remove, th.caption, px(22f), px(18f), px(10f), px(22f), th.calm)
        val w = p.widthFor()
        item(p.apply { onClick = { remove(i) } }, m + i * (tileW + th.cardGap) + (tileW - w) / 2, px(564f), w, px(48f))
    }
    private val hint = text(textPaint(th.body, th.muted), m, px(690f), contentW)
    private val empty = text(textPaint(th.bodyLarge, th.muted), m, px(390f), contentW, text = t("home.edit_empty"))
    private val addTitle = text(textPaint(th.section, th.ink, 700), m, px(790f), contentW * 0.6f, text = t("home.fav_more"))
    private val allButton = TextButton(context, th, t("home.all"), primary = true)
    private val scenesButton = TextButton(context, th, t("home.scenes"), primary = false)
    private val binder = FavoriteBinder(act, th)
    private var list: List<String> = emptyList()
    /** The home has scenes to offer („Szenen“ shows then). */
    private var hasScenes = false
    private var picked = -1
    private var watch: AutoCloseable? = null

    init {
        item(allButton, m, px(440f), allButton.widthFor(), th.buttonHeight)
        item(scenesButton, m + allButton.widthFor() + px(20f), px(440f), scenesButton.widthFor(), th.buttonHeight)
        allButton.onClick = { showAllDevices(act) }
        scenesButton.onClick = { host.push(host.page(ScenesPage::class.java) { ScenesPage(host) }.also { it.bind(null) }) }
        // Carrying a tile: the arrows move it (and only it) until OK puts it down.
        tiles.forEachIndexed { i, tile -> keys(tile) { code -> picked == i && carry(code) } }
    }

    override val art: String? get() = th.pages["home"]

    override fun defaultFocus(): View? = if (list.isEmpty()) allButton else tiles[0]

    override fun onShown() {
        picked = -1
        list = HomeRepo.favorites(act)
        HomeRepo.rooms(act) { r -> if (r != null) { binder.rooms = r; bindTiles() } }
        HomeRepo.scenes(act, null) { s -> hasScenes = !s.isNullOrEmpty(); bindTiles() }
        bindTiles()
        watch?.close()
        watch = HomeRepo.watch(act, list) { s -> list.indexOf(s.id).takeIf { it >= 0 }?.let { i -> binder.bind(tiles[i], s.id) { bindTiles() } } }
    }

    override fun onHidden() {
        drop()
        watch?.close()
        watch = null
    }

    private fun bindTiles() {
        tiles.forEachIndexed { i, tile ->
            val id = list.getOrNull(i)
            val v = if (id == null) INVISIBLE else VISIBLE
            if (tile.visibility != v) tile.visibility = v
            if (removes[i].visibility != v) removes[i].visibility = v
            tile.picked = i == picked
            if (id != null) binder.bind(tile, id) { bindTiles() }
        }
        val none = list.isEmpty()
        val full = list.size >= HomeFavorites.MAX
        count.text = t("home.n_of_max", list.size, HomeFavorites.MAX)
        empty.visibility = if (none) VISIBLE else INVISIBLE
        addTitle.visibility = if (none || full) INVISIBLE else VISIBLE
        // The ways to add: under the sentence without favourites, under „Weitere hinzufügen“ with some, none with six.
        val y = px(if (none) 440f else 830f)
        move(allButton, m, y)
        move(scenesButton, m + allButton.widthFor() + px(20f), y)
        allButton.visibility = if (full) INVISIBLE else VISIBLE
        scenesButton.visibility = if (full || !hasScenes) INVISIBLE else VISIBLE
        hint.text = when {
            none -> ""
            picked >= 0 -> t("home.edit_moving", label(list[picked]))
            else -> t("home.edit_hint")
        }
    }

    private fun label(id: String) = binder.scene(id)?.name ?: HomeRepo.name(id)

    /** OK on a tile: picks it up, or puts the one carried down. */
    private fun pick(i: Int) {
        if (picked == i) { drop(); return }
        if (picked >= 0 || i >= list.size) return
        picked = i
        bindTiles()
    }

    /** An arrow while a tile is carried: it moves one place (and the focus with it); the row is not left. */
    private fun carry(code: Int): Boolean {
        val d = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> return false
        }
        val to = (picked + d).coerceIn(0, list.size - 1)
        if (to != picked) {
            list = HomeFavorites.move(list, picked, to)
            picked = to
            bindTiles()
            tiles[to].requestFocus()
        }
        return true
    }

    /** Puts the carried tile down and stores the order. */
    private fun drop() {
        if (picked < 0) return
        picked = -1
        HomeRepo.setFavorites(act, list)
        bindTiles()
    }

    private fun remove(i: Int) {
        drop()
        val id = list.getOrNull(i) ?: return
        list = HomeFavorites.remove(list, id)
        HomeRepo.setFavorites(act, list)
        bindTiles()
        // The focus stays in the row: "Entfernen" at the same place, else the last one, else "Alle Geräte".
        (if (list.isEmpty()) allButton else removes[minOf(i, list.size - 1)]).requestFocus()
    }
}

/** Zuhause's Alle Geräte (from the edit page without favourites, wherever it was opened). */
internal fun showAllDevices(act: PageActivity) {
    act.navigate("home")
    (act.current as? HomeScreen)?.showAllDevices()
}
