package ch.pburkhalter.navitv.player

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.Fonts

/**
 * Every view of the player, built once per activity (template "video" of the design repo). Hidden parts are GONE, so
 * nothing is drawn over the video while the overlay is away; showing them changes only RenderNode properties and the
 * texts of this item.
 *
 * Z order: video (SurfaceView, the box's video plane) → shutter (black over a frame that is not this stream's) →
 * poster (backdrop until the first frame) → subtitles → chrome (shade, pause veil and badge, breadcrumb, title,
 * progress, the menu's control bar) → spinner and its note → floaters (skip intro, next episode) → the menu's panels
 * ([PlayerMenu.attach]) → dialog (resume, error).
 *
 * Title and progress sit [ControlBar.LIFT] above the design's place (06, 36, 37): the control bar takes the room under
 * them whenever they show.
 */
internal class PlayerOverlay(private val ctx: Context, val st: Style) {
    /**
     * Black only where the video's surface does not reach (the bars beside a picture of another aspect): under the
     * SurfaceView the window is punched through anyway, so a fill there would be wasted work on every full repaint.
     * It draws itself (not a background), so the bars stay out of the window's transparent region.
     */
    val root = object : FrameLayout(ctx) {
        private val black = Paint().apply { color = Color.BLACK }
        private val drawn = Rect()

        override fun hasOverlappingRendering() = false

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            // Only a new surface size changes the bars (other layouts, e.g. a child going GONE, do not).
            if (drawn.left != surface.left || drawn.top != surface.top || drawn.right != surface.right || drawn.bottom != surface.bottom) {
                drawn.set(surface.left, surface.top, surface.right, surface.bottom)
                invalidate()
            }
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (drawn.isEmpty) { c.drawRect(0f, 0f, w, h, black); return }
            val l = drawn.left.toFloat()
            val t = drawn.top.toFloat()
            val r = drawn.right.toFloat()
            val b = drawn.bottom.toFloat()
            if (t > 0f) c.drawRect(0f, 0f, w, t, black)
            if (b < h) c.drawRect(0f, b, w, h, black)
            if (l > 0f) c.drawRect(0f, t, l, b, black)
            if (r < w) c.drawRect(r, t, w, b, black)
        }
    }.apply {
        setWillNotDraw(false)
        clipChildren = true
    }
    val surface = SurfaceView(ctx)
    /**
     * The surface keeps the last frame a released player drew: black over it from the end of a stream whose picture
     * should not stay (another item, an error) until the next stream's first frame. GONE while a stream plays.
     */
    val shutter = View(ctx).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE }
    val poster = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
    val subtitles = SubtitleView(ctx, st)

    /** Shade, breadcrumb, title and progress: shown on a key, while paused or seeking; GONE otherwise. */
    val chrome = object : FrameLayout(ctx) { override fun hasOverlappingRendering() = false }.apply { visibility = View.GONE }
    /** Klar: „‹ Serie · Staffel 2, Folge 4“ at the top; Fokus: the title itself, large, at the top left. */
    val breadcrumb = if (st.minimal) st.text(ctx, st.displaySmall, Fonts.semibold) else st.text(ctx, st.body, Fonts.regular)
    /** Klar: the episode's or film's title above the progress; Fokus: its second line under the top title. */
    val title = if (st.minimal) st.text(ctx, st.body, Fonts.regular, Style.DIM) else st.text(ctx, st.displaySmall, Fonts.semibold)
    /** Fokus: the time and „endet um 21:02“ at the top right ([ends]). */
    private val clock = st.text(ctx, st.body, Fonts.regular)
    private val endsAt = st.text(ctx, st.caption, Fonts.regular, Style.DIM)
    private var clockKey = -1L
    val progress = ProgressRow(ctx, st)
    /** The picture above the knob while scrubbing (G3; [TrickplayPreview] places and sizes it). */
    val preview = PreviewView(ctx, st).apply { visibility = View.GONE }
    val pause = PauseBadge(ctx, st).apply { visibility = View.GONE }
    val spinner = Spinner(ctx, st).apply { visibility = View.GONE }
    /** Under the spinner while the server is asked for a stream that keeps less of the file (a fallback). */
    val note = st.text(ctx, st.body, Fonts.regular, Style.DIM).apply { text = t("player.converting"); visibility = View.GONE }

    /** „⏭ Intro überspringen“ (G1): the action OK takes while it shows (ring without real focus). */
    val skip = SkipPill(ctx, st).apply { ring = true; isFocusable = false; visibility = View.GONE }
    val next = NextCard(ctx, st).apply { visibility = View.GONE }
    /** „Schaust du noch?“ (G2): centred, with real focus on its pills. */
    val still = StillCard(ctx, st).apply { visibility = View.GONE }
    val dialog = DialogBlock(ctx, st).apply { visibility = View.GONE }
    /** How far the subtitle line sits above its place while the chrome is away (px; [SubtitleStyle.raise]). */
    var subtitleRaise = 0f
    private var lifted = false

    init {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(surface, FrameLayout.LayoutParams(match, match, Gravity.CENTER))
        root.addView(shutter, FrameLayout.LayoutParams(match, match))
        root.addView(poster, FrameLayout.LayoutParams(match, match))
        root.addView(subtitles, FrameLayout.LayoutParams(st.ipx(1600f), subtitles.lineHeight * 3 + st.ipx(12f),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = st.ipx(72f) })

        chrome.addView(ShadeView(ctx, st.shadeRgb), FrameLayout.LayoutParams(match, match))
        // The veil and badge lie under the texts (36-film-pausiert); paused means the chrome shows.
        chrome.addView(pause, FrameLayout.LayoutParams(match, match))
        if (st.minimal) {
            st.place(breadcrumb, st.margin, 92f, 1200f)
            st.place(title, st.margin, 134f, 1200f)
            st.place(clock, st.right, 84f, 400f, Gravity.END)
            st.place(endsAt, st.right, 114f, 400f, Gravity.END)
            chrome.addView(clock)
            chrome.addView(endsAt)
        } else {
            st.place(breadcrumb, st.margin, 80f)
            st.place(title, st.margin, 865f - ControlBar.LIFT)
        }
        chrome.addView(breadcrumb)
        chrome.addView(title)
        chrome.addView(progress, FrameLayout.LayoutParams(match, st.ipx(ProgressRow.HEIGHT)).apply {
            topMargin = st.ipx(ProgressRow.TOP - ControlBar.LIFT)
        })
        chrome.addView(preview, FrameLayout.LayoutParams(st.ipx(TrickplayPreview.WIDTH), st.ipx(TrickplayPreview.WIDTH * 9 / 16)))
        root.addView(chrome, FrameLayout.LayoutParams(match, match))
        root.addView(spinner, FrameLayout.LayoutParams(st.ipx(64f), st.ipx(64f), Gravity.CENTER))
        root.addView(note, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER).apply { topMargin = st.ipx(NOTE_BELOW) })
        root.addView(skip, floater())
        root.addView(next, floater())
        root.addView(still, FrameLayout.LayoutParams(st.ipx(StillCard.W), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply {
            topMargin = st.ipx(StillCard.TOP)
        })
        root.addView(dialog, FrameLayout.LayoutParams(match, match))
    }

    /** Bottom right, its lower edge on the bottom margin (lifted above the progress row while the chrome shows). */
    private fun floater() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.END).apply {
        rightMargin = st.ipx(st.margin - st.focusWidth)
        bottomMargin = st.ipx(st.margin - st.focusWidth)
    }

    /**
     * Floaters and subtitles move above the title, progress and bar while the chrome shows (RenderNode translation);
     * away, the subtitles keep the person's [subtitleRaise].
     */
    fun lift(up: Boolean) {
        lifted = up
        val dy = if (up) -st.px(Style.CANVAS_H - st.margin - LIFTED_BOTTOM) else 0f
        skip.translationY = dy
        next.translationY = dy
        subtitles.translationY = if (up) -st.px(1008f - LIFTED_BOTTOM) else -subtitleRaise
    }

    /** The subtitles' look changed (size, background, position): applied at once, wherever the chrome is. */
    fun subtitleStyle(s: SubtitleStyle) {
        subtitles.style(s)
        subtitleRaise = st.px(s.raise)
        lift(lifted)
    }

    fun bind(crumb: String, name: String) {
        if (st.minimal) {
            breadcrumb.text = crumb
            title.text = if (name == crumb) "" else name
        } else {
            breadcrumb.text = "‹   $crumb"
            title.text = name
        }
    }

    /**
     * Fokus: the time now and when the item ends at [posMs] of [durMs] (texts change once a minute: the tick that
     * calls it allocates nothing else).
     */
    fun ends(posMs: Long, durMs: Long) {
        if (!st.minimal) return
        val now = System.currentTimeMillis()
        val end = if (durMs > 0) now + (durMs - posMs).coerceAtLeast(0L) else 0L
        val key = now / 60_000 * 100_000 + end / 60_000 % 100_000
        if (key == clockKey) return
        clockKey = key
        clock.text = hm(now)
        endsAt.text = if (end > 0) t("player.ends_at", hm(end)) else ""
    }

    private fun hm(ms: Long): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

    /** Fokus: under the resume question the picture behind is soft (the item's colour field), else sharp. */
    fun soften(on: Boolean) {
        if (!st.minimal) return
        // The blur is Android 12's; before it the picture only steps back further.
        val blur = android.os.Build.VERSION.SDK_INT >= 31
        if (blur) poster.setRenderEffect(if (on) android.graphics.RenderEffect.createBlurEffect(st.px(60f), st.px(60f),
            android.graphics.Shader.TileMode.CLAMP) else null)
        poster.alpha = if (!on) 1f else if (blur) 0.7f else 0.35f
        // The question names the title itself: the top line steps aside meanwhile.
        breadcrumb.visibility = if (on) View.INVISIBLE else View.VISIBLE
    }

    companion object {
        /** Canvas y of the lower edge of floaters and subtitles while the chrome shows (above the lifted title, ≈ 755). */
        const val LIFTED_BOTTOM = 730f
        /** The note's centre below the spinner's (canvas px; the spinner is 64 high). */
        const val NOTE_BELOW = 80f
    }
}

/** The breadcrumb: "Serie · Staffel 2, Folge 4" for an episode, the title of a movie. */
internal object Crumb {
    fun of(s: PlaybackSource): String = when {
        s.kind == MediaKind.EPISODE && !s.seriesName.isNullOrEmpty() -> episode(s.seriesName!!, s.seasonNumber, s.episodeNumber)
        s.kind == MediaKind.MOVIE -> s.title
        else -> s.subtitle.ifEmpty { s.title }
    }

    fun of(n: MediaItem): String = when {
        n.kind == MediaKind.EPISODE && !n.seriesName.isNullOrEmpty() -> episode(n.seriesName!!, n.seasonNumber, n.episodeNumber)
        else -> n.subtitle.ifEmpty { n.title }
    }

    private fun episode(series: String, season: Int, episode: Int) =
        if (season > 0 && episode > 0) t("player.crumb.episode", series, season, episode) else series
}

/** The watched part of an item over its still: a light track and the white part (Fokus's resume question). */
internal class WatchedBar(ctx: Context, st: Style) : View(ctx) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.light }
    var fraction = 0f
        set(v) { if (v != field) { field = v; invalidate() } }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        c.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, track)
        c.drawRoundRect(0f, 0f, width * fraction.coerceIn(0f, 1f), h, h / 2, h / 2, fill)
    }

    override fun hasOverlappingRendering() = false
}

/** A dark, translucent panel of the design (music queue surface "#101d39cc", radius 22). */
internal fun panelBackground(st: Style) = GradientDrawable().apply {
    setColor(st.panel)
    cornerRadius = st.px(st.radius)
}

/** At the end of an episode: the next one with a countdown and "Jetzt ansehen" (OK). */
internal class NextCard(ctx: Context, private val st: Style) : LinearLayout(ctx) {
    val image = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, st.px(16f))
        }
        clipToOutline = true
        setBackgroundColor(0x33FFFFFF)
    }
    val heading = st.text(ctx, st.caption, Fonts.semibold, Style.DIM)
    val title = st.text(ctx, 28f, Fonts.semibold)
    val subtitle = st.text(ctx, st.caption, Fonts.regular, Style.DIM)
    val play = Pill(ctx, st, t("player.next.play"), primary = true).apply { ring = true; isFocusable = false }

    init {
        orientation = HORIZONTAL
        background = panelBackground(st)
        val p = st.ipx(24f)
        setPadding(p, p, p, p)
        gravity = Gravity.CENTER_VERTICAL
        addView(image, LayoutParams(st.ipx(256f), st.ipx(160f)))
        val col = LinearLayout(ctx).apply { orientation = VERTICAL }
        val w = st.ipx(400f)
        for (v in listOf(heading, title, subtitle)) v.maxWidth = w
        col.addView(heading)
        col.addView(title, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = st.ipx(8f) })
        col.addView(subtitle, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = st.ipx(6f) })
        col.addView(play, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = st.ipx(14f); leftMargin = -st.ipx(st.focusWidth)
        })
        addView(col, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = st.ipx(24f) })
    }
}

/**
 * „Schaust du noch?“ (owner 2026-11-29, G2, draft g2-schaust-du-noch): a dark panel in the middle of the picture
 * (760 wide from y 300), the question, two lines why, „▷ Weiter“ (focused) and „Stopp“, and „Hält in 0:45 an“ at the
 * right while it counts down.
 */
internal class StillCard(ctx: Context, private val st: Style) : FrameLayout(ctx) {
    val heading = st.text(ctx, st.displaySmall, Fonts.semibold).apply { text = t("player.still.title") }
    val message = st.text(ctx, st.body, Fonts.regular)
    val left = st.text(ctx, st.caption, Fonts.semibold)
    val go = Pill(ctx, st, "▷  " + t("player.still.continue"), primary = true)
    val stop = Pill(ctx, st, t("player.still.stop"), primary = false)

    init {
        // The design's panel, nearly opaque: the picture behind does not show through the pills.
        background = panelBackground(st).apply { setColor((st.panel and 0x00FFFFFF) or 0xF2000000.toInt()) }
        val p = st.ipx(48f)
        setPadding(p, p - st.ipx(8f), p, p)
        message.maxWidth = st.ipx(W - 96f)
        message.setSingleLine(false)
        message.maxLines = 3
        message.setLineSpacing(st.px(6f), 1f)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(heading)
        col.addView(message, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = st.ipx(20f) })
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(go)
        row.addView(stop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = st.ipx(18f - 2 * st.focusWidth)
        })
        row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(left)
        col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = st.ipx(40f); leftMargin = -st.ipx(st.focusWidth)
        })
        addView(col)
    }

    override fun hasOverlappingRendering() = false

    companion object {
        const val W = 760f
        const val TOP = 300f
    }
}

/**
 * Resume question and errors at the bottom left: a heading (canvas baseline 785), one line (835) and pills (from
 * 897, the progress row's place). The chrome stays behind it with the breadcrumb; title and progress are hidden.
 */
internal class DialogBlock(ctx: Context, private val st: Style) : FrameLayout(ctx) {
    val heading = st.text(ctx, st.displaySmall, Fonts.semibold)
    val message = st.text(ctx, st.body, Fonts.regular, Style.DIM)
    private val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    /** Fokus: the item's still with how far it was watched, above the question ([picture]). */
    private val still = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, st.px(12f))
        }
        clipToOutline = true
        visibility = GONE
    }
    private val watched = WatchedBar(ctx, st).apply { visibility = GONE }

    init {
        if (st.minimal) {
            // Fokus (weiter_frage): the still, the title, its line and the choices, centred over the item's soft picture.
            addView(still, LayoutParams(st.ipx(STILL_W), st.ipx(STILL_W * 9 / 16), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = st.ipx(STILL_TOP)
            })
            addView(watched, LayoutParams(st.ipx(STILL_W - 32f), st.ipx(4f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = st.ipx(STILL_TOP + STILL_W * 9 / 16 - 18f)
            })
            for ((v, base) in listOf(heading to 640f, message to 686f)) {
                v.maxWidth = st.ipx(1400f)
                v.layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = st.ipx(base) + v.paint.fontMetricsInt.ascent }
                addView(v)
            }
            addView(actions, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = st.ipx(730f - st.focusWidth) })
        } else {
            st.place(heading, st.margin, 785f)
            st.place(message, st.margin, 835f)
            addView(heading)
            addView(message)
            addView(actions, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = st.ipx(st.margin - st.focusWidth)
                topMargin = st.ipx(897f - st.focusWidth)
            })
        }
    }

    override fun hasOverlappingRendering() = false

    /** Shows [head], [line] and one pill per action (the first primary and focused). */
    fun show(head: String, line: String, vararg buttons: Pair<String, () -> Unit>) {
        heading.text = head
        message.text = line
        message.visibility = if (line.isEmpty()) GONE else VISIBLE
        actions.removeAllViews()
        buttons.forEachIndexed { i, (label, action) ->
            actions.addView(Pill(context, st, label, primary = i == 0).apply { onClick = action },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) leftMargin = st.ipx(24f - 2 * st.focusWidth)
                })
        }
        visibility = VISIBLE
        actions.getChildAt(0)?.requestFocus()
    }

    /** Fokus: the still ([d], the item's picture; null = none) and how much was watched ([fraction] 0..1). */
    fun picture(d: android.graphics.drawable.Drawable?, fraction: Float) {
        if (!st.minimal) return
        still.setImageDrawable(d)
        val v = if (d != null) VISIBLE else GONE
        still.visibility = v
        watched.fraction = fraction
        watched.visibility = if (d != null && fraction > 0f) VISIBLE else GONE
    }

    fun hide() {
        if (visibility == GONE) return
        visibility = GONE
        actions.removeAllViews()
    }

    companion object {
        /** Fokus: the still's width and top (canvas px). */
        const val STILL_W = 560f
        const val STILL_TOP = 250f
    }
}
