package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.Person
import ch.pburkhalter.navitv.core.PersonDetails
import ch.pburkhalter.navitv.core.PersonKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.withAlpha
import ch.pburkhalter.navitv.ui.kit.wrap
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import java.util.Calendar

/*
 * Ansehen's cast and people (owner 2026-11-29, E2, drafts e2-besetzung and e2-person): the round portraits of a title's
 * cast, a person's page with the titles of the library they are in, the whole cast of a title.
 */

/**
 * One person of a cast (e2): the round portrait (160 px; the rim goes around it), the name and „als <Rolle>“ under it;
 * or, with [more] > 0, a calm circle with „+12“ and „Alle ansehen ›“.
 */
@SuppressLint("ViewConstructor")
class PersonCell(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var name = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var role = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    /** The rest of the cast (> 0: the „+n“ cell). */
    var more = 0
        set(v) { if (v == field) return; field = v; invalidate() }
    private val round = RoundImage()
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val calm = fillPaint(withAlpha(th.light, 0x66))
    private val nameFit = Fitted(textPaint(th.px(21f), th.ink, 600, Paint.Align.CENTER))
    private val roleFit = Fitted(textPaint(th.caption, th.muted, 400, Paint.Align.CENTER))
    private val count = textPaint(th.symbol, th.ink, 700, Paint.Align.CENTER)
    private val circle = RectF()

    init { fairyX = 0.85f; fairyY = 0.1f; fairyScale = 0.45f }

    override fun sized() {
        val r = th.px(RADIUS)
        circle.set(box.centerX() - r, box.top, box.centerX() + r, box.top + 2 * r)
        radius = r
        placeholder.shader = LinearGradient(circle.left, circle.top, circle.right, circle.bottom, th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
    }

    /** The rim goes around the portrait, the names stay under it. */
    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) rimOuter(canvas, circle, radius)
        if (more > 0) canvas.drawOval(circle, calm) else round.drawOr(canvas, image, circle, radius, placeholder)
        if (f) rimInner(canvas, circle, radius)
        drawOver(canvas, box, f)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val cx = r.centerX()
        val w = r.width() - th.px(8f)
        if (more > 0) {
            canvas.drawText("+$more", cx, circle.centerY() + count.textSize * 0.36f, count)
            canvas.drawText(nameFit.of(t("see_all") + "  ›", w), cx, circle.bottom + th.px(40f), nameFit.paint)
            return
        }
        canvas.drawText(nameFit.of(name, w), cx, circle.bottom + th.px(40f), nameFit.paint)
        if (role.isNotEmpty()) canvas.drawText(roleFit.of(role, w), cx, circle.bottom + th.px(68f), roleFit.paint)
    }

    companion object {
        const val RADIUS = 80f
        /** The cell's height: the portrait and two lines. */
        const val HEIGHT = 240f
    }
}

/** „als Mara Venn“ for an actor, the job for the crew („Regie“), "" when unknown. */
internal fun roleLine(p: Person): String = when (p.kind) {
    PersonKind.ACTOR, PersonKind.GUEST_STAR -> p.role?.takeIf { it.isNotBlank() }?.let { t("cast.as", it) }.orEmpty()
    else -> kindWord(p.kind)
}

/** What a person does on a title: „Schauspiel“, „Regie“ … ("" for other jobs). */
internal fun kindWord(k: PersonKind): String = when (k) {
    PersonKind.ACTOR -> t("cast.kind.actor")
    PersonKind.DIRECTOR -> t("cast.kind.director")
    PersonKind.WRITER -> t("cast.kind.writer")
    PersonKind.PRODUCER -> t("cast.kind.producer")
    PersonKind.GUEST_STAR -> t("cast.kind.guest")
    PersonKind.OTHER -> ""
}

/**
 * A row of a title's cast (e2: seven columns; more than seven: the first six and „+n Alle ansehen ›“). OK on a person
 * opens their page ([open]), on „+n“ the whole cast ([all]).
 */
internal fun castRow(page: StackPage, layer: FixedLayer, people: () -> List<Person>, y: Float, setup: (PersonCell) -> Unit,
                     open: (Person) -> Unit, all: () -> Unit): RecyclingRow<PersonCell> {
    val th = page.host.th
    val contentW = th.canvasW * th.scale - 2 * th.margin
    val w = (contentW - (CAST_COLUMNS - 1) * th.cardGap) / CAST_COLUMNS
    val pad = rimPad(th)
    val row = RecyclingRow(page.context, w, th.px(PersonCell.HEIGHT), th.cardGap, {
        PersonCell(page.context, th).also { c ->
            c.onClick = { (c.payload as? Person)?.let(open) ?: run { if (c.more > 0) all() } }
            setup(c)
        }
    }) { c, i -> bindPerson(c, people(), i, th.px(PersonCell.RADIUS * 2).toInt(), cut = true) }
    layer.put(row, th.margin - pad, th.px(y) - pad, contentW + 2 * pad, th.px(PersonCell.HEIGHT) + 2 * pad)
    return row
}

/** How many cells [people] take in a cast row: all up to seven, else six and „+n“. */
internal fun castCount(people: List<Person>): Int = if (people.size > CAST_COLUMNS) CAST_COLUMNS else people.size

/** Binds person [i] of [people] to [c], its portrait [d] px ([cut]: a row's seventh cell of a longer cast is „+n“). */
internal fun bindPerson(c: PersonCell, people: List<Person>, i: Int, d: Int, cut: Boolean) {
    val more = if (cut && people.size > CAST_COLUMNS && i == CAST_COLUMNS - 1) people.size - (CAST_COLUMNS - 1) else 0
    val p = if (more > 0) null else people.getOrNull(i)
    c.payload = p
    c.more = more
    c.name = p?.name.orEmpty()
    c.role = p?.let { roleLine(it) }.orEmpty()
    c.loadPicture(p?.image, d, d) { c.image = it }
}

private const val CAST_COLUMNS = 7

/** A person's page (e2-person) or the whole cast; [from] the title's name for the subtitle („Aurora · Besetzung“). */
internal fun openPerson(host: StackHost, p: Person, from: String) =
    host.push(host.page(PersonPage::class.java) { PersonPage(host) }.also { it.bind(p, from) })

internal fun openCast(host: StackHost, people: List<Person>, from: String) =
    host.push(host.page(CastPage::class.java) { CastPage(host) }.also { it.bind(people, from) })

/**
 * A person (e2-person): „Besetzung“, „Aurora · Besetzung“, the round portrait (350 px), the name, „Schauspiel ·
 * geboren 1988 · Bern“, three lines of their biography with „Mehr lesen“ (the whole text in a sheet), then „Bekannt
 * aus · 4 Titel in deiner Bibliothek“: their movies and series, „Serie · als Mara Venn“, with progress and ✓.
 */
@SuppressLint("ViewConstructor")
class PersonPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("cast.title"), "", subBase = 215f)
    private val portrait = put(Portrait(context, th), m, px(270f), px(350f), px(350f))
    private val hx = m + px(400f)
    private val name = text(textPaint(th.title, th.ink, 700), hx, px(364f), right - hx)
    private val meta = text(textPaint(th.bodyLarge, th.muted), hx, px(410f), right - hx)
    private val bio = text(textPaint(th.body, th.ink), hx, px(458f), px(1120f), maxLines = 3)
    private val more = TextButton(context, th, t("cast.read_more"), primary = false)
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(707f), contentW)
    private val cards: RecyclingRow<MediaCard>
    private var details: PersonDetails? = null
    private var titles: List<MediaItem> = emptyList()
    private var person: Person? = null
    private var req = 0

    init {
        item(more, hx, px(556f), more.widthFor(), th.buttonHeight)
        more.onClick = { details?.let { d -> openSheet(TextSheet(this, more, d.person.name, d.overview.orEmpty())) } }
        cards = mediaRow(this, this, { titles }, barRoom = true, line = { titleLine(it) }, setup = { c ->
            c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { person?.let { p -> load(p) } } } }
            keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && more.visibility == VISIBLE && more.requestFocus() }
        }) { c -> (c.payload as? MediaItem)?.let { openItem(host, it) } }
        keys(more) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && cards.count > 0 && cards.focusCurrent() }
    }

    override val content: Recycling? get() = cards

    override fun defaultFocus(): View? = cards.cellFor(cards.focusIndex)?.takeIf { cards.count > 0 && cards.ready() }
        ?: more.takeIf { it.visibility == VISIBLE } ?: backItem

    fun bind(p: Person, from: String) {
        person = p
        details = null
        head.second.text = t("path", from, t("cast.title"))
        name.text = p.name
        meta.text = kindWord(p.kind)
        bio.text = ""
        more.visibility = INVISIBLE
        rowTitle.text = ""
        titles = emptyList()
        cards.setCount(0, keepFocus = false)
        portrait.load(p.image)
        load(p)
    }

    private fun load(p: Person) {
        req++
        val r = req
        MediaRepo.person(act, p.id) { d ->
            if (r != req || d == null) return@person
            details = d
            if (d.person.image != null && d.person.image != p.image) portrait.load(d.person.image)
            meta.text = MediaText.join(kindWord(p.kind), if (d.born > 0) t("cast.born", Calendar.getInstance().apply { timeInMillis = d.born }.get(Calendar.YEAR)) else "",
                d.birthPlace.orEmpty())
            bio.text = d.overview.orEmpty()
            // „Mehr lesen“ only when the biography is longer than its three lines.
            val long = d.overview.orEmpty().let { o -> o.isNotEmpty() && wrap(o, bio.paint, px(1120f), 4).size > 3 }
            more.visibility = if (long) VISIBLE else INVISIBLE
            val same = titles.map { it.id } == d.titles.map { it.id }
            titles = d.titles
            rowTitle.text = if (d.titles.isEmpty()) "" else MediaText.join(t("cast.known_from"),
                if (d.titles.size == 1) t("cast.titles_one") else t("cast.titles", d.titles.size))
            cards.setCount(titles.size, keepFocus = same)
            cards.rebind()
        }
    }

    /** „Serie · als Mara Venn“, „Film · als Lt. Sera Ivo“. */
    private fun titleLine(i: MediaItem): String = MediaText.join(if (i.kind == MediaKind.SERIES) t("media.kind_series") else t("media.kind_movie"),
        details?.roles?.get(i.id)?.let { t("cast.as", it) }.orEmpty())

    override fun reloadPictures() {
        super.reloadPictures()
        portrait.load(details?.person?.image ?: person?.image)
    }

    /** The round portrait (not focusable). */
    @SuppressLint("ViewConstructor")
    class Portrait(ctx: Context, private val th: Theme) : View(ctx) {
        private val round = RoundImage()
        private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private var image: Bitmap? = null
        private var request: ch.pburkhalter.navitv.data.Images.Request? = null

        init { isFocusable = false }

        fun load(url: String?) {
            request?.cancel()
            image = null
            invalidate()
            url ?: return
            val s = th.px(350f).toInt()
            request = ch.pburkhalter.navitv.data.Images.load(url, s, s) { b -> image = b; invalidate() }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            r.set(0f, 0f, w.toFloat(), h.toFloat())
            placeholder.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) = round.drawOr(canvas, image, r, r.width() / 2, placeholder)

        override fun hasOverlappingRendering() = false
    }
}

/** A title's whole cast (e2's „Alle ansehen“): the portraits seven a row, OK opens a person. */
@SuppressLint("ViewConstructor")
class CastPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("cast.title"), "", subBase = 215f)
    private val grid: RecyclingGrid<PersonCell>
    private var people: List<Person> = emptyList()
    private var from = ""

    init {
        val w = (contentW - 6 * th.cardGap) / 7
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 7, w, px(PersonCell.HEIGHT), th.cardGap, px(PersonCell.HEIGHT + 40f), {
            PersonCell(context, th).also { c -> c.onClick = { (c.payload as? Person)?.let { openPerson(host, it, from) } } }
        }) { c, i -> bindPerson(c, people, i, px(PersonCell.RADIUS * 2).toInt(), cut = false) }
        put(grid, m - pad, px(270f) - pad, contentW + 2 * pad, rowsHeight(th, px(270f), px(PersonCell.HEIGHT), px(PersonCell.HEIGHT + 40f)))
    }

    override val content: Recycling? get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.count > 0 && grid.ready() } ?: backItem

    fun bind(list: List<Person>, title: String) {
        people = list
        from = title
        head.second.text = t("path", title, t("cast.title"))
        grid.setCount(list.size, keepFocus = false)
        grid.rebind()
    }
}

/** A long text in a sheet („Mehr lesen“): its title, the text in up to fourteen lines; Back closes it. */
@SuppressLint("ViewConstructor")
class TextSheet(page: StackPage, from: View?, title: String, text: String) : Sheet(page, from) {
    private val close = TextButton(context, th, t("common.back"), primary = true)

    init {
        val pad = px(36f)
        val w = px(1040f)
        val body = textPaint(th.body, th.ink)
        val lines = wrap(text, body, w - 2 * pad, 14).size
        val h = pad + px(40f) + px(24f) + lines * body.textSize * 1.35f + px(24f) + th.buttonHeight + pad
        val x = (th.canvasW * th.scale - w) / 2
        val y = ((th.px(1080f) - h) / 2).coerceAtLeast(px(120f))
        place(w, h)
        box.set(x, y, x + w, y + h)
        text(textPaint(px(30f), th.ink, 700), x + pad, y + pad + px(30f), w - 2 * pad, text = title)
        text(body, x + pad, y + pad + px(40f) + px(24f) + body.textSize, w - 2 * pad, maxLines = 14, text = text)
        val bw = close.widthFor()
        item(close, x + w - pad - bw, y + h - pad - th.buttonHeight, bw, th.buttonHeight)
        close.onClick = { page.closeSheet() }
    }

    override fun first(): View = close
}
