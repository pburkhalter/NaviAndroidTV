package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.ProfileAddSheet
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/*
 * Profiles (owner 2026-11-29, I1, drafts i1-profile, i1-profile-pin, i1-profil-wechseln): „Wer sieht gerade fern?“ —
 * the profiles' circles; a PIN where one is set; the choice switches the library's account and opens Start.
 */

/**
 * The picker as a page of its own (no header tools: the choice comes first); it replaced the accounts page „Profil“
 * (owner 2026-11-29), whose accounts live on in Einstellungen → Dienste & Zugänge („Konten und Dienste ›“).
 */
class ProfilesScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "profile"
    override val fullscreen: Boolean get() = true

    init { begin(ProfilePickerPage(this)) }
}

/** A profile's initial: the first letter of its name (the guest's „G“ of „Gast“). */
internal fun initialOf(p: Profiles.Profile): String = nameOf(p).trim().take(1).uppercase()

/** The name a profile shows: its name in Navi ([Profiles.displayName]), the guest's „Gast“. */
internal fun nameOf(p: Profiles.Profile): String = if (p.guest) t("profiles.guest") else p.name

/**
 * A profile's circle (i1: 200 px): its picture, else its initial on one of three calm colours; the name under it with a
 * lock when it has a PIN; the rim around the circle when focused.
 */
@SuppressLint("ViewConstructor")
class ProfileAvatar(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var name = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var initial = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var lock = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** Which of the calm colours an initial sits on. */
    var tone = 0
        set(v) { if (v == field) return; field = v; invalidate() }
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    /** The account has a picture: while it loads, the circle stays without a letter. */
    var pictured = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** „Profil hinzufügen“ (owner 2026-12-05): a calm circle with a plus instead of a profile's face. */
    var adding = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val calm = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.calm }
    private val plus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(6f); strokeCap = Paint.Cap.ROUND; color = th.ink
    }
    private val round = RoundImage()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letter = textPaint(th.px(84f), th.light, 700, Paint.Align.CENTER)
    private val namePaint = textPaint(th.px(26f), th.ink, 700, Paint.Align.CENTER)
    private val lockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.2f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val lockPath = Path()
    private val circle = RectF()

    init { fairyX = 0.85f; fairyY = 0.08f; fairyScale = 0.5f }

    override fun sized() {
        val r = th.px(RADIUS)
        circle.set(box.centerX() - r, box.top, box.centerX() + r, box.top + 2 * r)
        radius = r
    }

    /** The rim goes around the circle; the name stays under it. */
    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) rimOuter(canvas, circle, radius)
        val bmp = image
        // The picture or the initial, never both (owner 2026-11-29).
        if (adding) {
            canvas.drawOval(circle, calm)
            val arm = th.px(PLUS_ARM)
            canvas.drawLine(circle.centerX() - arm, circle.centerY(), circle.centerX() + arm, circle.centerY(), plus)
            canvas.drawLine(circle.centerX(), circle.centerY() - arm, circle.centerX(), circle.centerY() + arm, plus)
        } else if (bmp != null) round.draw(canvas, bmp, circle, radius)
        else {
            fill.color = TONES[tone % TONES.size]
            canvas.drawOval(circle, fill)
            letter.color = if (tone % TONES.size == 2) th.ink else th.light
            if (!pictured) canvas.drawText(initial, circle.centerX(), circle.centerY() + letter.textSize * 0.36f, letter)
        }
        if (f) rimInner(canvas, circle, radius)
        drawOver(canvas, box, f)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val base = circle.bottom + th.px(52f)
        val w = namePaint.measureText(name)
        val lockW = if (lock) th.px(26f) else 0f
        val x = circle.centerX() - lockW / 2
        canvas.drawText(name, x, base, namePaint)
        if (lock) {
            val lx = x + w / 2 + th.px(12f)
            val ly = base - th.px(17f)
            lockPath.rewind()
            lockPath.addRoundRect(RectF(lx, ly + th.px(7f), lx + th.px(14f), ly + th.px(18f)), th.px(2f), th.px(2f), Path.Direction.CW)
            lockPath.addArc(RectF(lx + th.px(3f), ly, lx + th.px(11f), ly + th.px(12f)), 180f, 180f)
            canvas.drawPath(lockPath, lockPaint)
        }
    }

    companion object {
        const val RADIUS = 100f
        /** The cell: the circle and the name under it. */
        const val HEIGHT = 270f
        private const val PLUS_ARM = 34f
        /** i1's calm colours for an initial (the last one light, with ink letters). */
        private val TONES = intArrayOf(0xFF7899BD.toInt(), 0xFF34466A.toInt(), 0xFFF4F6FB.toInt())
    }
}

/**
 * „Wer sieht gerade fern?“ (i1-profile): the title, centred (no line under it: owner 2026-11-29); the profiles' circles
 * in a row, centred, 280 apart, the active one focused first. OK: a profile with a PIN asks for it ([PinSheet]); then its account
 * becomes the library's and Start opens. Back keeps the profile as it is.
 */
@SuppressLint("ViewConstructor")
class ProfilePickerPage(
    host: StackHost, private val accountsRow: Boolean = true,
    private val addSheet: (StackPage, View, (String) -> Unit) -> ProfileAddSheet = ::clearProfileAdd,
) : StackPage(host) {
    private val title = text(textPaint(th.title, th.ink, 700, Paint.Align.CENTER), px(960f), px(TITLE_Y), px(1600f), text = t("profiles.title"))
    private val cells = ArrayList<ProfileAvatar>()
    private var shown: List<Profiles.Profile> = emptyList()
    private val status = StatusBlock(this, th)
    /** The accounts and services (Einstellungen → Dienste & Zugänge), under the profiles. */
    private val accounts = item(ListRow(context, th, th.calm).apply { title = t("profiles.accounts"); link = true },
        px(960f - 260f), px(ACCOUNTS_Y), px(520f), px(76f))
    /** „Profil hinzufügen“ after the profiles (owner 2026-12-05), while the library can add accounts. */
    private val add = item(ProfileAvatar(context, th).apply { adding = true; name = t("profiles.add.tile") },
        0f, px(AVATARS_Y), px(260f), px(ProfileAvatar.HEIGHT))
    /** The sheet [add] opens, built in an idle moment after the picker first showed and kept. */
    private var adder: ProfileAddSheet? = null
    /** The account to focus once the list shows it (one just added). */
    private var focusNext: String? = null

    init {
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
        add.visibility = GONE
        add.onClick = { openAdd() }
        accounts.onClick = { host.main.kit.openServices(host.main) }
        ch.pburkhalter.navitv.data.Config.get(act).onChange(act) {
            if (isShown && shown.isNotEmpty() && status.visibility != VISIBLE) {
                val names = Profiles.refreshNames(act)
                if (names.map { it.id } == shown.map { it.id } && names.map { it.name } != shown.map { it.name }) {
                    shown = names
                    names.forEachIndexed { i, profile ->
                        cells[i].payload = profile
                        cells[i].name = nameOf(profile)
                        cells[i].initial = initialOf(profile)
                    }
                }
                // An account added on the phone page (its name lands in the library's settings): the list follows.
                if (sheet == null) reload(null)
            }
        }
        // A design that shows the profiles alone (Fokus: the accounts live in Einstellungen → Dienste & Zugänge).
        if (!accountsRow) { accounts.visibility = GONE; accounts.isFocusable = false }
    }

    override val art: String? get() = th.pages["profile"] ?: th.pages["settings"]

    override fun defaultFocus(): View? {
        val active = Profiles.active(act)
        return cells.getOrNull(shown.indexOfFirst { it.id == active }.coerceAtLeast(0))?.takeIf { it.visibility == VISIBLE }
            ?: status.primary.takeIf { status.visibility == VISIBLE } ?: add.takeIf { it.visibility == VISIBLE }
            ?: accounts.takeIf { accountsRow }
    }

    /**
     * The profiles last read bind at once, so the focus (the rim) lands on the active profile in the first frame; the
     * list asked anew follows (a new PIN, another account).
     */
    override fun onShown() {
        if (Profiles.known.isNotEmpty()) bind(Profiles.known)
        reload(null)
        // „Profil hinzufügen“'s sheet, ahead of its first OK (a dozen views; nothing made in the key's frame).
        if (adder == null) Looper.myQueue().addIdleHandler {
            if (adder == null && isAttachedToWindow && MediaRepo.library(act)?.addsAccounts == true) adder = addSheet(this, add) { id -> reload(id) }
            false
        }
    }

    /**
     * Asks the list anew and binds it; [focus]: the account to focus once it is there (one just added), else the focus
     * goes to the active profile only when nothing of the picker has it yet.
     */
    private fun reload(focus: String?) {
        if (focus != null) focusNext = focus
        Profiles.list(act) { list ->
            if (!isAttachedToWindow) return@list
            if (list == null) {
                status.bindUnreachable(MediaRepo.status(act)?.name.orEmpty(), MediaRepo.lastError) { onShown() }
                status.visibility = VISIBLE
                cells.forEach { it.visibility = GONE }
                add.visibility = GONE
                if (isShown && unchosen()) status.primary.requestFocus()
                return@list
            }
            status.visibility = GONE
            bind(list)
            val next = focusNext?.let { id -> cells.getOrNull(list.indexOfFirst { it.id == id }) }
            if (next != null) { focusNext = null; if (isShown && sheet == null) next.requestFocus(); return@list }
            // Nothing of the picker focused yet (the start's parking spot, the header's tool): the active profile.
            val f = act.root.findFocus()
            if (isShown && (f == null || !ch.pburkhalter.navitv.ui.Ui.contains(this, f) || f === accounts && list.isNotEmpty()))
                defaultFocus()?.requestFocus()
        }
    }

    /**
     * Right on the row's last tile („Profil hinzufügen“, else the last profile) stays there like a row's last card; the
     * geometric search took it up into Fokus's header tools.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        if (direction == FOCUS_RIGHT && focused != null && focused === lastTile()) return focused
        return super.focusSearch(focused, direction)
    }

    private fun lastTile(): View? = add.takeIf { it.visibility == VISIBLE } ?: cells.lastOrNull { it.visibility == VISIBLE }

    private fun openAdd() {
        val s = adder ?: addSheet(this, add) { id -> reload(id) }.also { adder = it }
        s.start()
        openSheet(s)
    }

    private fun bind(list: List<Profiles.Profile>) {
        shown = list
        val step = px(280f)
        // The add tile is the row's last cell (owner 2026-12-05) and centres with the profiles.
        val n = list.size + if (MediaRepo.library(act)?.addsAccounts == true) 1 else 0
        val x0 = px(960f) - (n - 1) * step / 2
        list.forEachIndexed { i, p ->
            val c = cells.getOrNull(i) ?: item(ProfileAvatar(context, th), 0f, px(AVATARS_Y), px(260f), px(ProfileAvatar.HEIGHT)).also { a ->
                cells += a
                a.onClick = { (a.payload as? Profiles.Profile)?.let { chosen(it, a) } }
            }
            move(c, x0 + i * step - px(130f), px(AVATARS_Y))
            c.visibility = VISIBLE
            c.payload = p
            c.name = nameOf(p)
            c.initial = initialOf(p)
            c.lock = p.pin
            c.tone = if (p.guest) 2 else i % 2
            c.pictured = p.account.image != null
            c.loadPicture(p.account.image, px(200f).toInt(), px(200f).toInt()) { b -> c.image = b }
        }
        for (i in list.size until cells.size) cells[i].visibility = GONE
        val adds = MediaRepo.library(act)?.addsAccounts == true
        add.visibility = if (adds) VISIBLE else GONE
        add.isFocusable = adds
        if (adds) move(add, x0 + list.size * step - px(130f), px(AVATARS_Y))
    }

    private fun chosen(p: Profiles.Profile, from: View) {
        if (p.pin) openSheet(PinSheet(this, from, p) { use(p) }) else use(p)
    }

    private fun use(p: Profiles.Profile) {
        Profiles.use(act, p.id) { ok ->
            if (!ok) { act.say(t("profiles.failed"), 4); return@use }
            Profiles.askDue = false
            act.goHome()
        }
    }

    /** Back: the picker goes, the profile stays. */
    override fun dismiss(): Boolean {
        Profiles.askDue = false
        return false
    }

    private companion object {
        /** i1 without the line under the title (its 42 px gone): the title, the circles and the accounts row. */
        const val TITLE_Y = 300f
        const val AVATARS_Y = 388f
        const val ACCOUNTS_Y = 738f
    }
}

/**
 * The PIN (i1-profile-pin): the profile's circle small, its name and „PIN eingeben“, four dots and the keypad
 * (1–9, ⌫, 0, OK); the remote's digits type too. Four digits are checked at once; a wrong PIN says so and clears.
 */
@SuppressLint("ViewConstructor")
class PinSheet(page: StackPage, from: View?, private val p: Profiles.Profile, private val ok: () -> Unit) : Sheet(page, null) {
    private val keys = ArrayList<KeyButton>()
    private var digits = ""
    private val line: BaselineText
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotsY: Float
    private val avatarFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF34466A.toInt() }
    private val avatarLetter = textPaint(px(32f), th.light, 700, Paint.Align.CENTER)
    private val avatar = RectF()

    init {
        val w = px(560f)
        val h = px(640f)
        place(w, h)
        val x = box.left
        val y = box.top
        avatar.set(x + px(36f), y + px(36f), x + px(116f), y + px(116f))
        text(textPaint(px(30f), th.ink, 700), x + px(136f), y + px(70f), px(380f), text = nameOf(p))
        line = text(textPaint(th.body, th.ink), x + px(136f), y + px(104f), px(380f), text = t("profiles.pin"))
        dotsY = y + px(172f)
        val labels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
        labels.forEachIndexed { i, l ->
            val k = KeyButton(context, th, if (l == "⌫") "" else l, th.calm, th.focusFill, th.bodyLarge, th.keyRadius, backspace = l == "⌫")
            item(k, x + px(72f) + (i % 3) * px(144f), y + px(222f) + (i / 3) * px(92f), px(128f), px(76f))
            k.onClick = { press(l) }
            keys += k
        }
    }

    override fun first(): View = keys[4]

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawOval(avatar, avatarFill)
        canvas.drawText(initialOf(p), avatar.centerX(), avatar.centerY() + avatarLetter.textSize * 0.36f, avatarLetter)
        val cx = box.centerX()
        for (i in 0 until 4) {
            dots.color = if (i < digits.length) th.ink else 0x40101D39
            canvas.drawCircle(cx - px(72f) + i * px(48f), dotsY, px(10f), dots)
        }
    }

    /** The remote's digits type, Del erases. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val c = event.keyCode
            if (c in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) { press(('0' + (c - KeyEvent.KEYCODE_0)).toString()); return true }
            if (c == KeyEvent.KEYCODE_DEL) { press("⌫"); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun press(k: String) {
        when (k) {
            "⌫" -> digits = digits.dropLast(1)
            "OK" -> if (digits.length == 4) check()
            else -> if (digits.length < 4) digits += k
        }
        line.text = t("profiles.pin")
        invalidate()
        if (k != "OK" && k != "⌫" && digits.length == 4) check()
    }

    private fun check() {
        if (Profiles.pinOk(context, p.id, digits)) { page.closeSheet(focusBack = false); ok(); return }
        digits = ""
        line.text = t("profiles.pin_wrong")
        invalidate()
    }
}

/** Klar's „Profil hinzufügen“ ([ProfileAddSheet]): the design's type and its pill buttons, „Neuer Code“ the primary one. */
internal fun clearProfileAdd(page: StackPage, from: View, added: (String) -> Unit): ProfileAddSheet {
    val th = page.host.th
    return ProfileAddSheet(page, from, ProfileAddSheet.Look(
        title = th.displaySmall, head = th.bodyLarge, body = th.body, caption = th.caption, code = th.px(84f), titleY = 97f,
        buttonH = th.buttonHeight,
    ) { label, primary -> TextButton(page.context, th, label, primary).let { b -> b to b.widthFor() } }, added)
}
