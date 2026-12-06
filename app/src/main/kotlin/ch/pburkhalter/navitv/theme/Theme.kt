package ch.pburkhalter.navitv.theme

import android.content.Context
import android.graphics.Color
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.ui.Ui
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The current design's tokens (docs/design.md → Tokens, docs/designs.md): `assets/designs/<id>/design.json` of design
 * [id] ([Designs]), its `modes.<mode>` laid over `tokens` (a design with dark and light), parsed once into plain fields,
 * so nothing is looked up or parsed while drawing. Lengths are px of the design's canvas (1920 × 1080), scaled once by
 * `screenWidth / canvas_width` (exactly 1 on the box); colours `#rrggbb` or `#rrggbbaa` (alpha last, the design's
 * order) become ARGB ints. Missing tokens take the design's values. `tokens.colors` and `tokens.radii` are Navi's own
 * fills and corner radii (render.py writes them as literals; the design's tokens.json has none yet).
 */
class Theme(json: JSONObject, screenW: Int, val id: String = Designs.CLEAR, val mode: String = "") {
    private val tokens: JSONObject = overlay(json.optJSONObject("tokens") ?: JSONObject(), json.optJSONObject("modes")?.optJSONObject(mode))
    private val types: JSONObject = tokens.optJSONObject("type_scale") ?: JSONObject()
    private val fills: JSONObject = tokens.optJSONObject("colors") ?: JSONObject()
    private val radii: JSONObject = tokens.optJSONObject("radii") ?: JSONObject()
    private val look: JSONObject = tokens.optJSONObject("look") ?: JSONObject()

    val canvasW: Float = tokens.optDouble("canvas_width", 1920.0).toFloat()
    /** Design px → screen px. */
    val scale: Float = screenW / canvasW

    val margin = px("margin", 112f)
    val cardGap = px("card_gap", 24f)
    val cardRadius = px("card_radius", 22f)
    val buttonHeight = px("button_height", 64f)
    val focusWidth = px("focus_width", 4f)

    val ink = color("ink", 0xFF1B2848.toInt())
    /**
     * Secondary text on the page's ground (captions' second lines, meta lines, section labels, inactive path parts and
     * tabs, the clock's date). Fokus's light mode (owner 2026-12-06: „mach das“): the ink at 85 % — its ground is the
     * item's colour field, a mid tone on which a grey all but vanished; translucent, so the field's hue shows through.
     */
    val muted = color("muted", 0xFF263653.toInt())
    /** [muted] dimmed once more (a console not chosen): `muted_soft`, else [muted] at 75 %. */
    val mutedSoft = color("muted_soft", withAlphaOf(muted, 0.75f))
    /**
     * Secondary text on a solid surface of the design (sheets, panels, the toast, the notification list, dialogs): the
     * surface is the same everywhere, so the design's grey stays readable there (`muted_surface`, else [muted]).
     */
    val mutedSurface = color("muted_surface", muted)
    val light = color("light", Color.WHITE)
    val primary = color("primary", 0xFFF8F9FF.toInt())
    val surface = color("surface", 0x66FFFFFF)
    val top = color("top", 0xFFD6D9EC.toInt())
    val bottom = color("bottom", 0xFFA8B2CE.toInt())
    val darkTop = color("dark_top", 0xFF101D39.toInt())
    val darkBottom = color("dark_bottom", 0xFF344764.toInt())
    val focusColor = color("focus_color", Color.WHITE)
    val focusOuter = color("focus_outer", 0xFF1B2848.toInt())

    // Type scale (px): the design's nine roles.
    val caption = type("caption", 20f)
    val body = type("body", 24f)
    val bodyLarge = type("body_large", 26f)
    val section = type("section", 30f)
    val symbol = type("symbol", 32f)
    val displaySmall = type("display_small", 42f)
    val title = type("title", 56f)
    val hero = type("hero", 64f)
    val metric = type("metric", 80f)

    // Fills (`tokens.colors`).
    /** Calm fill: list and choice rows, keys, seasons, guide cells, loading cards, a track on dark views. */
    val calm = fill("calm", 0x55FFFFFF)
    /** A focused row's or key's fill (under the rim), the search field, a running broadcast. */
    val focusFill = fill("focus_fill", 0x99FFFFFF.toInt())
    /** The chosen segment of a switch, the chosen tab or season, a device card. */
    val chosen = fill("chosen", 0x88FFFFFF.toInt())
    /**
     * The focus look of controls, „Lichtsaum“ (owner 2026-11-25, variant B of the renderings): the fill under a focused
     * control's label, the soft light around it and the faint shadow below it ([ch.pburkhalter.navitv.ui.kit.FocusItem]).
     */
    val focusLift = fill("focus_lift", 0xC4FFFFFF.toInt())
    /**
     * A design whose focused controls fill solid (Fokus: white with dark text, docs/designs.md → Focus): the fill and
     * the text on it; null = Klar's light seam with the text in ink.
     */
    val focusSolid: Int? = if (fills.has("focus_solid")) fill("focus_solid", 0) else null
    val focusInk = fill("focus_ink", ink)
    val focusGlow = fill("focus_glow", Color.WHITE)
    val focusShadow = fill("focus_shadow", 0xFF1B2848.toInt())
    /** A split view's info panel. */
    val panel = fill("panel", 0x44FFFFFF)
    /** A glass panel's hairline edge (Fokus's cards); transparent where the design has none. */
    val glassLine = fill("glass_line", 0)
    /** A split list's row (calmer than [calm]). */
    val rowFill = fill("row", 0x3DFFFFFF)
    /** A secondary pill on a dark picture, a past broadcast. */
    val inverse = fill("inverse", 0x33FFFFFF)
    /** The focus veil on dark views and over texts (the player's buttons, the guide's focused block). */
    val veil = fill("veil", 0x26FFFFFF)
    /** A track on the light pages (sliders, volumes): ink at 40 %, following `ink` unless set itself. */
    val track = fill("track", (ink and 0xFFFFFF) or 0x66000000)
    /** The dark panel over the music player (the queue). */
    val panelDark = fill("panel_dark", 0xCC101D39.toInt())
    /** The media cards' darkening gradient (render.py `tileShade`), top and bottom. */
    val shadeTop = fill("shade_top", 0x0D0A1427)
    val shadeBottom = fill("shade_bottom", 0xD10A1427.toInt())
    /** A picture not there (yet): the design's card gradient, top left and bottom right. */
    val placeholderTop = fill("placeholder_top", 0xFF7899BD.toInt())
    val placeholderBottom = fill("placeholder_bottom", 0xFF202D4C.toInt())
    /** A list row's thumbnail without its picture. */
    val thumb = fill("thumb", 0x33202D4C)
    /** Start's veil over its cards' art. */
    val startVeil = fill("start_veil", 0x5517213B)
    /** The console hero's colour and a console card's without one of its own. */
    val console = fill("console", 0xFF172849.toInt())
    val consoleCard = fill("console_card", 0xFF152C56.toInt())
    /** A panel lifted over a page (an overview's „Darstellung“): its gradient, top left and bottom right. */
    val sheetTop = fill("sheet_top", 0xFFE1E4F1.toInt())
    val sheetBottom = fill("sheet_bottom", 0xFFC6CDE1.toInt())
    /** The veil over the page under such a panel. */
    val scrim = fill("scrim", 0x2E1B2848)
    /** Ansehen's options and confirmations (owner 2026-11-29, draft d1): the light sheet, the page dimmed under it, its hairlines. */
    val sheet = fill("sheet", 0xFFE3E6F2.toInt())
    /**
     * A panel of settings over a page (Fokus's „Darstellung“, owner 2026-12-06): solid, so its rows' white focus fill
     * stands out in the light mode too (the light [sheet] is white); the [sheet] where a design has none.
     */
    val panelSolid = fill("panel_solid", sheet)
    val dim = fill("dim", 0x80101D39.toInt())
    val divider = fill("divider", 0x331B2848)
    /** A chip on the page („Fortlaufend“, c1): a light veil with ink text. */
    val chipLight = fill("chip_light", 0xAAFFFFFF.toInt())
    /** A numbered step's disc and its number (Gäste's three steps): ink with light text unless the design says otherwise. */
    val stepDisc = fill("step_disc", ink)
    val stepNumber = fill("step_number", light)
    /** Zuhause: the icon disc of a device that is on (the owner's warm yellow), a heating that heats, the card of either. */
    val on = fill("on", 0xFFF6C56B.toInt())
    /** Spielen: a console's state dot, ready or online (green), else off or unknown (grey). */
    val ready = fill("ready", 0xFF2FAE66.toInt())
    val inactive = fill("inactive", 0xFF8A93AD.toInt())
    val heat = fill("heat", 0xFFF3A56B.toInt())
    val lit = fill("lit", 0xD0FFFFFF.toInt())

    // The look (`tokens.look`, docs/designs.md → Tokens): where shared code draws differently per design. Words, not
    // lengths or colours; a missing one is Klar's, an unknown word too.
    /**
     * `background`: `art` (Klar: the design's gradient with the page's art at 24 %, an item's picture as a photo) or
     * `field` (Fokus: every background is a colour field of the page's or item's picture, [ThemeArt]'s `field`).
     */
    val fieldBackground: Boolean = look.optString("background") == "field"
    /**
     * `player`: `glass` (Klar: night-blue panels, the rim on focused controls, the title above the progress) or
     * `minimal` (Fokus: neutral black panels, focused controls fill white with dark text, the title at the top, the
     * transport centred, the resume question with the item's still).
     */
    val minimalPlayer: Boolean = look.optString("player") == "minimal"
    /**
     * `hdmi`: `margin` (Klar: the HDMI view's lines and button on the left margin under „‹ Quelle“) or `centre` (Fokus:
     * centred on the page; the path leads back).
     */
    val centredHdmi: Boolean = look.optString("hdmi") == "centre"
    /**
     * `play`: `scene` (Klar: the consoles in their scene) or `free` (Fokus, owner 2026-12-06: the consoles stand free on
     * the colour field, as a carousel or a list — config `play.look`, offered in Einstellungen → Quellen only then).
     */
    val freeConsoles: Boolean = look.optString("play") == "free"

    // Corner radii (`tokens.radii`, px).
    /** List, choice and search rows. */
    val rowRadius = radius("row", 16f)
    /** The status view's cards, the queue panel. */
    val statusRadius = radius("status", 20f)
    /** Device cards, covers, the episode picture. */
    val coverRadius = radius("cover", 24f)
    /** Start's cards, room cards. */
    val startRadius = radius("start", 26f)
    /** Split panels, the album and player covers, the console hero. */
    val panelRadius = radius("panel", 28f)
    /** The artist's round picture (half its 350 px). */
    val artistRadius = radius("artist", 175f)
    /** The search keyboard's keys, the search field, a row's thumbnail. */
    val keyRadius = radius("key", 14f)
    val fieldRadius = radius("field", 18f)
    val thumbRadius = radius("thumb", 12f)

    /** Art name → asset path (`design/lake.jpg`). */
    val art: Map<String, String> = strings(json.optJSONObject("art"))
    /** Art cycled for cards without their own picture (genres). */
    val tileArt: List<String> = json.optJSONArray("tile_art")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    /** Page key (or `page.section`) → art name of its background. */
    val pages: Map<String, String> = strings(json.optJSONObject("pages"))
    /** Start entry (destination key) → its card image, cropped like render.py crops it (asset path). */
    val startCards: Map<String, String> = strings(json.optJSONObject("start_cards"))
    /** Start entry → the art of its card whole (an art name of [art]): a live card's picture without live data. */
    val startArt: Map<String, String> = strings(json.optJSONObject("start_art"))

    /**
     * A Start entry's art name whole ([startArt]); Filme and Serien (owner 2026-11-29: the design has no cards of their
     * own) take their page's background art when the design has one (Serien: `watch.series`), else Ansehen's.
     */
    fun startArtOf(key: String): String? = startArt[key] ?: if (key == "movies" || key == "series") pages["watch.$key"] ?: startArt["watch"] else null

    /**
     * A Start entry's card picture (asset path, [startCards]); Filme and Serien: their page's art whole when the design
     * has one (Serien), else Ansehen's card.
     */
    fun startCardOf(key: String): String? = startCards[key]
        ?: if (key == "movies" || key == "series") pages["watch.$key"]?.let { art[it] } ?: startCards["watch"] else null

    /** The [tileArt] picture for the [i]-th card without its own (an [Images] url), or null without tile art. */
    fun tileArtUrl(i: Int): String? = tileArt.takeIf { it.isNotEmpty() }?.let { art[it[i % it.size]] }?.let { Images.ASSET + it }

    /**
     * The art name an [Images.ART] reference stands for: a name of [art] itself, or `tile/<i>` the i-th of [tileArt];
     * null when the design has no such art.
     */
    fun artName(ref: String): String? =
        if (ref.startsWith(Images.ART_TILE)) ref.removePrefix(Images.ART_TILE).toIntOrNull()?.let { i -> tileArt.takeIf { it.isNotEmpty() }?.let { it[i % it.size] } }
        else ref.takeIf { it in art }

    /** The asset path of an [Images.ART] reference ([artName]), or null. */
    fun artPath(ref: String): String? = artName(ref)?.let { art[it] }

    /** A design length in screen px. */
    fun px(v: Float): Float = v * scale

    fun px(v: Int): Float = v * scale

    private fun px(key: String, def: Float): Float = tokens.optDouble(key, def.toDouble()).toFloat() * scale

    private fun type(key: String, def: Float): Float = types.optDouble(key, def.toDouble()).toFloat() * scale

    private fun color(key: String, def: Int): Int = parseColor(tokens.optString(key), def)

    private fun fill(key: String, def: Int): Int = parseColor(fills.optString(key), def)

    private fun radius(key: String, def: Float): Float = radii.optDouble(key, def.toDouble()).toFloat() * scale

    companion object {
        /** [c] with its alpha times [f] (rounded down: 255 × .75 = 191). */
        fun withAlphaOf(c: Int, f: Float): Int = (c and 0xFFFFFF) or ((((c ushr 24) * f).toInt()) shl 24)

        /** `#rrggbb` or `#rrggbbaa` (alpha last) → ARGB; anything else → [def]. */
        fun parseColor(s: String?, def: Int): Int {
            if (s == null || !s.startsWith("#")) return def
            return try {
                when (s.length) {
                    7 -> 0xFF000000.toInt() or s.substring(1).toLong(16).toInt()
                    9 -> {
                        val rgb = s.substring(1, 7).toLong(16).toInt()
                        val a = s.substring(7, 9).toInt(16)
                        (a shl 24) or rgb
                    }
                    else -> def
                }
            } catch (e: NumberFormatException) { def }
        }

        private fun strings(o: JSONObject?): Map<String, String> {
            o ?: return emptyMap()
            val m = LinkedHashMap<String, String>()
            for (k in o.keys()) o.optString(k).takeIf { it.isNotEmpty() }?.let { m[k] = it }
            return m
        }

        /** Where the designs' files are: `<id>/design.json` (tokens, art, which page shows which art; Klar's is written by tools/design_sync.py). */
        const val DIR = "designs"
        private const val TAG = "NaviTheme"
        private var current: Theme? = null

        /**
         * Parses the design on a worker at process start, so the activity's onCreate (cold start) finds it ready; the
         * full-screen Start's tokens too when it is Start's layout.
         */
        fun warm(ctx: Context) {
            val app = ctx.applicationContext
            Bg.cpu.execute {
                val t = get(app)
                if (Config.get(app).startStyle == Config.START_FULLSCREEN) spotlight(app, (t.canvasW * t.scale).roundToInt())
            }
        }

        /**
         * The design, parsed once (main thread, or the worker of [warm]). Pictures named by it ([Images.ART]: the demo
         * data names its pictures so, content/ knows no design) resolve through its art from then on.
         */
        @Synchronized
        fun get(ctx: Context): Theme = current ?: run {
            val cfg = Config.get(ctx)
            val d = Designs.byId(cfg.design)
            Theme(read(ctx, d.id), Ui.screenW, d.id, Designs.mode(d, cfg.designMode))
        }.also {
            current = it
            Images.art = it::artPath
        }

        /**
         * Full-bleed artwork always uses the dark, high-contrast header and action colours (Fokus's dark tokens), parsed
         * once ([warm] reads them ahead when Start is full-screen).
         */
        @Synchronized
        internal fun spotlight(ctx: Context, screenWidth: Int): Theme =
            spotlightTheme?.takeIf { spotlightW == screenWidth }
                ?: Theme(read(ctx, Designs.FOCUS), screenWidth, Designs.FOCUS, Designs.DARK).also { spotlightTheme = it; spotlightW = screenWidth }
        private var spotlightTheme: Theme? = null
        private var spotlightW = 0

        /** The design and mode this process runs (Einstellungen offers a restart when the config wants another). */
        fun running(): Theme? = current

        private fun read(ctx: Context, id: String): JSONObject {
            val file = "$DIR/$id/design.json"
            return try {
                JSONObject(ctx.assets.open(file).bufferedReader().use { it.readText() })
            } catch (e: Exception) {
                Log.w(TAG, "$file unreadable: ${e.message}")
                JSONObject()
            }
        }

        /** [base] with [mode]'s tokens laid over it; a group (`colors`, `radii`, `type_scale`) is merged key by key. */
        internal fun overlay(base: JSONObject, mode: JSONObject?): JSONObject {
            mode ?: return base
            val out = JSONObject(base.toString())
            for (k in mode.keys()) {
                val v = mode.get(k)
                val b = out.optJSONObject(k)
                if (v is JSONObject && b != null) for (g in v.keys()) b.put(g, v.get(g)) else out.put(k, v)
            }
            return out
        }
    }
}
