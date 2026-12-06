package ch.pburkhalter.navitv

import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import ch.pburkhalter.navitv.api.ApiService
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.content.ProfilePreferences
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.debug.DevTools
import ch.pburkhalter.navitv.debug.DirtyRegions
import ch.pburkhalter.navitv.debug.StrictChecks
import ch.pburkhalter.navitv.fairy.FairyLayer
import ch.pburkhalter.navitv.fairy.OverlayFairy
import ch.pburkhalter.navitv.host.BackgroundController
import ch.pburkhalter.navitv.host.Navigator
import ch.pburkhalter.navitv.host.Navigator.Focus
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Pointer
import ch.pburkhalter.navitv.host.Prebuilder
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.StartWarmup
import ch.pburkhalter.navitv.host.Subpages
import ch.pburkhalter.navitv.host.Ticker
import ch.pburkhalter.navitv.host.UserActions
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.host.OmniContent
import ch.pburkhalter.navitv.ui.pages.OmniScreen
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.BackgroundView
import ch.pburkhalter.navitv.ui.FairyAnchored
import ch.pburkhalter.navitv.ui.GlassCard
import ch.pburkhalter.navitv.ui.Glow
import ch.pburkhalter.navitv.ui.Music
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.theme.DesignKit
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.update.Updated
import ch.pburkhalter.navitv.update.Updater
import ch.pburkhalter.navitv.util.Idle

/**
 * The launcher's one activity: the window's views (background, pages, the header, the fairy), keys and the Menu key,
 * the lifecycle and what the pages ask of it ([ch.pburkhalter.navitv.host.PageHost]). The page stack is the
 * [Navigator]'s, the picture behind it the [BackgroundController]'s, building ahead the [Prebuilder]'s, the pages and
 * the header the kit's ([DesignKit]).
 */
class MainActivity : PageActivity() {
    override lateinit var root: FrameLayout
        private set
    private lateinit var bg: BackgroundView
    /** The pages' container. */
    private lateinit var pagesView: FrameLayout
    override lateinit var fairy: FairyLayer
        private set
    /** Which page a key is, the backgrounds and the header (docs/design.md → Pages). */
    override lateinit var kit: DesignKit
        private set
    private lateinit var nav: Navigator<Screen>
    private lateinit var background: BackgroundController
    private lateinit var ticker: Ticker
    override val current: Screen? get() = if (::nav.isInitialized) nav.current else null
    private val start: Screen get() = nav.start
    /** Holds the focus while nothing is selected yet (Start right after opening); 1 px, draws nothing. */
    private lateinit var parking: View
    private var swallowUp = 0
    private val pos = IntArray(2)
    override var isVisible = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        // Texts, metrics, images and plugins are the process's ([NaviApp]); here only what belongs to this activity.
        kit = Theme.get(this).let { Designs.byId(it.id).kit(it) }
        // The focus glows the pages used last time, baked on a worker before the pages are built (Glow).
        Glow.warm(this)
        bg = BackgroundView(this)
        fairy = FairyLayer(this)
        background = BackgroundController(this, bg, kit, fairy) { current }
        // Kick off the background decode first; it runs in parallel with building the views.
        background.load(fade = true)

        root = object : FrameLayout(this) {
            // The 1 px parking view is never a D-pad target (it sits at 0,0: Left from the leftmost item found it and
            // the focus vanished).
            override fun focusSearch(focused: View?, direction: Int): View? =
                super.focusSearch(focused, direction)?.takeIf { it !== parking }

            // Debug "Neu gezeichnete Bereiche": what each frame damages (one null check while off).
            override fun onDescendantInvalidated(child: View, target: View) {
                super.onDescendantInvalidated(child, target)
                DirtyRegions.damaged(this, target)
            }
        }
        pagesView = FrameLayout(this)
        root.addView(bg, -1, -1)
        // Negative z: drawn first, so the fairy can fly between background and UI (FairyLayer.behind, z -1).
        bg.translationZ = -2f
        root.addView(pagesView, -1, -1)
        root.addView(fairy, -1, -1)
        parking = View(this).apply {
            isFocusable = true
            defaultFocusHighlightEnabled = false
            contentDescription = "Navi"
        }
        root.addView(parking, FrameLayout.LayoutParams(1, 1))
        setContentView(root)

        ticker = Ticker(root)
        ticker.onHour = { hour -> start.onHour(hour) }

        fairy.anchorResolver = { v, out -> resolveAnchor(v, out) }
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, newFocus ->
            fairy.follow(newFocus)
            if (old != null && newFocus != null && newFocus !== parking) Sounds.play("tick")
        }
        fairy.onEvent = { e -> if (isVisible) Sounds.play(e) } // "fairy_out" (gone), "fairy_in" (back)

        kit.decorate(this, root, ticker)
        val cfg = Config.get(this)
        nav = Navigator(PageDisplay(), ::createScreen) { Nav.available(it, Config.get(this)) }
        nav.begin(kit.start(this))
        if (!start.startFocused) parkFocus()

        applyFairyConfig(cfg)
        registerReceiver(packages, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        background.attach()
        cfg.onChange(this) {
            applyFairyConfig(cfg)
            leaveHidden()
        }
        live = this
        handleIntent(intent)
        // First start: the setup wizard.
        if (!cfg.setupDone && current === start) root.post { open("wizard") }
        // After the first frame: CEC (spawns a shell command on the box) and the API service (its onCreate runs on
        // the main thread) must not compete with the cold start. The service also keeps the launcher resident.
        root.postDelayed({ showBoxOnTv() }, 150)
        root.postDelayed({ ApiService.start(applicationContext) }, 1200)
        // Start's cards first, then the pages built ahead; until then the fairy waits, and her call (at a real start, not a
        // re-creation) comes with her.
        warmUpStart()
        if (savedInstanceState == null) { if (fairy.held) greetOnArrival = true else Sounds.greet() }
        // „Aktualisiert auf Navi 1.53“ once after an update: with the fairy's arrival, or soon when she does not wait.
        updatedNote = Updated.note(this)
        if (updatedNote != null) sayUpdatedSoon()
        root.postDelayed({ Sounds.init(this) }, 900)
        // Build the subpages in idle time, so their first opening does not stall (views, data, images).
        // Watch first (most used, heaviest): right after the first frames; the rest later. While Start loads they wait for
        // it, then come all at once ([StartWarmup]).
        root.postDelayed({ prebuilder.add(PREBUILT.take(1)) }, 700)
        // Einstellungen (the header's gear) and Suche too: on the Q60R Einstellungen' first opening was the slowest key.
        root.postDelayed({ prebuilder.add(PREBUILT.drop(1)) }, 3000)
        root.postDelayed({ Player.warm(this) }, 5000)
        // The languages' own names (Einstellungen → Allgemein; a whole bundle each), once the start's work is done.
        root.postDelayed({ I18n.warmNames() }, 5000)
    }

    /** The page for [key], else a subpage (wizard, phone page, setup, pairing). */
    private fun createScreen(key: String): Screen = kit.screen(this, key) ?: Subpages.create(this, key)

    private fun applyFairyConfig(cfg: Config) {
        fairy.fairyOn = cfg.fairyEnabled
        fairy.liveliness = if (cfg.fairyLively) 1f else 0.45f
        fairy.boredMs = cfg.fairyBoredMs
        fairy.awayMs = cfg.fairyAwayMs
    }

    /**
     * API / deep entry: open a given page; the control API's navigate may add a view of it ([EXTRA_VIEW]), a settings
     * category ([EXTRA_CATEGORY]) or a library item's details ([EXTRA_ITEM]; a page without details opens the library's
     * own app there).
     */
    private fun handleIntent(i: Intent?) {
        i ?: return
        // Another app may start Navi with extras too (the activity is exported, it is the launcher): it opens pages only.
        // A subpage (the phone page's PIN, the share code, pairing, a setup) and playback come only from Navi itself,
        // through the alias no other app can start (internal).
        val own = i.component?.className == INTERNAL
        if (i.hasExtra(EXTRA_OMNI)) {
            val id = i.getLongExtra(EXTRA_OMNI, 0)
            i.removeExtra(EXTRA_OMNI)
            if (own) {
                val pending = pendingOmni.get()
                if (pending?.id == id && pendingOmni.compareAndSet(pending, null)) {
                    nav.open(Routes.OMNI, Focus.DEFAULT)
                    (current as OmniScreen).present(pending.content)
                }
            }
            return
        }
        i.getStringExtra(EXTRA_PLAY)?.let { id ->
            val start = i.getLongExtra(EXTRA_START, Player.RESUME)
            val audio = i.getStringExtra(EXTRA_AUDIO)
            val subtitle = i.getStringExtra(EXTRA_SUBTITLE)
            for (k in listOf(EXTRA_PLAY, EXTRA_START, EXTRA_AUDIO, EXTRA_SUBTITLE)) i.removeExtra(k)
            if (own) playMedia(id, null, start, audio, subtitle)
            return
        }
        val s = i.getStringExtra(EXTRA_SCREEN) ?: return
        val view = i.getStringExtra(EXTRA_VIEW)
        val category = i.getStringExtra(EXTRA_CATEGORY)
        val item = i.getStringExtra(EXTRA_ITEM)
        for (k in listOf(EXTRA_SCREEN, EXTRA_VIEW, EXTRA_CATEGORY, EXTRA_ITEM)) i.removeExtra(k)
        if (!own && Nav.get(s) == null) { Log.w(TAG, "page '$s' asked by another app: not opened"); return }
        nav.enter(s)
        val page = current ?: return
        view?.let { page.showView(it) }
        category?.let { page.showSection(it) }
        if (item != null && !page.showItem(item)) MediaRepo.detailsIntent(this, item)?.let { startIntent(it, null) }
    }

    /** Navi was opened (Menu key, API): make sure the TV actually shows the box (TV input API, else HDMI-CEC). */
    private fun showBoxOnTv() {
        if (!Config.get(this).showBoxOnOpen) return
        UserActions.showBox(this)
    }

    /**
     * A short message from the fairy: a bubble next to her when Navi is visible, else the overlay over other apps.
     * With the fairy switched off: a toast in Navi, the overlay without her.
     */
    override fun say(text: String, seconds: Int) {
        Sounds.play("message")
        if (!isVisible) OverlayFairy.show(this, text, seconds)
        else if (fairy.fairyOn) fairy.say(text, seconds * 1000L)
        else Toast.makeText(this, text, if (seconds > 3) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        if (live === this) live = null
        try { unregisterReceiver(packages) } catch (_: Exception) {}
        Config.get(this).clearListeners(this)
        background.detach()
        super.onDestroy()
    }

    /** Apps installed, removed or updated while Navi lives for weeks: refresh the app lists. */
    private val packages = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { Apps.changed(i.data?.schemeSpecificPart) }
    }

    private fun resolveAnchor(v: View, out: FloatArray): Boolean {
        if (v === parking) return false // nothing selected: the fairy hovers at her home point
        if (v is FairyAnchored) {
            v.fairyAnchor(pos, out)
            return true
        }
        Ui.layoutPos(v, pos)
        out[0] = pos[0] + v.width.toFloat()
        out[1] = pos[1].toFloat()
        out[2] = 0.5f
        return true
    }

    // ---- navigation (the page stack is the Navigator's) ----------------------------------------------------

    override fun open(key: String) = nav.open(key)

    override fun back() = nav.back()

    override fun navigate(key: String, focus: Focus): Boolean = nav.navigate(key, focus)

    override fun goHome() = nav.goHome()

    /** What the remote's Back does ("‹ Zurück" and a page's own Back buttons call this, never [onBackPressed]). */
    override fun goBack() = nav.goBack()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    /** The page's default focus. */
    private fun focusIn(s: Screen) {
        val f = s.defaultFocus()
        if (f != null && Ui.visibleChain(f)) f.requestFocus()
    }

    /** What a page switch looks like: the pages fade, the background follows, the focus goes in. */
    private inner class PageDisplay : Navigator.Display<Screen> {
        override fun focusIn(p: Screen) = this@MainActivity.focusIn(p)

        override fun leaving(old: Screen) {
            // The header's tools (search, settings, profile) are not the page's focus: a page left from one shows its
            // default focus again, not the tool (the search opened from its tool kept the focus there).
            val f = root.findFocus()
            old.lastFocus = f?.takeIf { it === parking || Ui.contains(old.root, it) }
        }

        override fun hide(old: Screen, animate: Boolean, remove: Boolean) {
            val v = old.root
            (v as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            if (animate) {
                v.animate().alpha(0f).translationY((-10).dp.toFloat()).setDuration(140).setStartDelay(0)
                    .withEndAction { if (current !== old) { v.visibility = View.GONE; if (remove) pagesView.removeView(v) } }.start()
            } else {
                v.visibility = View.GONE
                if (remove) pagesView.removeView(v)
            }
        }

        override fun reveal(p: Screen, animate: Boolean) {
            val v = p.root
            if (v.parent == null) pagesView.addView(v, -1, -1)
            placePage(p)
            (v as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            v.visibility = View.VISIBLE
            v.animate().cancel()
            if (animate) {
                v.alpha = 0f
                v.translationY = 14.dp.toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(70).setDuration(220).setInterpolator(GlassCard.DECEL).start()
            } else {
                v.alpha = 1f
                v.translationY = 0f
            }
        }

        override fun shown(p: Screen, first: Boolean, animate: Boolean, back: Boolean) {
            kit.onShow(p)
            // She waits for Start only: another page (the wizard, a deep link) does not keep her away.
            if (p !== start) warmup.left()
            if (!first && animate) Sounds.play(if (back) "back" else "page")
            if (p === start && isVisible) Music.onStart(this@MainActivity) else Music.stop()
            // Glass of the new page: right away when its background is decoded already (no re-record mid-transition).
            background.glassNow(p)
            if (!first) background.load(fade = animate)
        }

        override fun focus(p: Screen, focus: Focus) {
            when (focus) {
                Focus.NONE -> {}
                Focus.DEFAULT -> focusIn(p)
                Focus.LAST -> {
                    // The "nothing selected" parking spot belongs to Start only.
                    val f = p.lastFocus?.takeIf { it.isAttachedToWindow && it.isShown && (it !== parking || p === start) }
                    if (f == null || !f.requestFocus()) focusIn(p)
                }
            }
            if (p !== start && parking.isFocused) focusIn(p)
        }

        override fun park() = parkFocus()
    }

    /** Where a page sits: the kit may widen a page on both sides ([DesignKit.pageInset]: the subpages' margin). */
    private fun placePage(s: Screen) {
        val lp = s.root.layoutParams as? FrameLayout.LayoutParams ?: return
        val inset = kit.pageInset(s)
        if (lp.leftMargin != inset || lp.rightMargin != inset) { lp.leftMargin = inset; lp.rightMargin = inset; s.root.layoutParams = lp }
    }

    /**
     * A destination switched off while it shows (settings, API: `ui.navHide`): its page gives way to what is left (its
     * page, else Start). Only what `ui.navHide` takes away, not a plugin that is missing.
     */
    private fun leaveHidden() {
        val cfg = Config.get(this)
        current?.let { c -> Nav.get(c.key)?.takeIf { !Nav.available(it, cfg) && Nav.available(it, emptyList()) }?.let { nav.navigate(it.key) } }
    }

    // ---- lifecycle -----------------------------------------------------------------------------------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Idle.touch()
        if (intent.hasExtra(EXTRA_SCREEN) || intent.hasExtra(EXTRA_PLAY) || intent.hasExtra(EXTRA_OMNI)) {
            handleIntent(intent)
        } else if (current?.key != Routes.WIZARD || intent.getBooleanExtra(EXTRA_HOME, false)) {
            // Menu key: back to Start with nothing selected, like the mockup (not during setup, its key test uses it;
            // the API's Start leaves the wizard like navigate to start does).
            if (current !== start) goHome()
            if (start.startFocused) focusIn(start) else parkFocus()
            // The fairy greets (at most every 10 minutes), with her arrival while Start still loads.
            if (fairy.held) callOnArrival = true else Sounds.call()
        }
        showBoxOnTv()
        fairy.wake()
    }

    override fun onStart() {
        super.onStart()
        isVisible = true
        Idle.touch()
        ticker.start()
        // Focus set before the window was attached does not reach the focus listener; hand it over once laid out.
        root.post { fairy.follow(root.findFocus()) }
        if (current === start) Music.onStart(this)
        // Back from the player: progress, "Weiterschauen" and the next episode are asked again (the pages see it).
        MediaRepo.afterPlayback()
        prebuilder.resume()
        DevTools.attach(this, { current?.key }) { current?.root }
    }

    /**
     * After onNewIntent: the Menu key from another app has switched to Start already, so only the page that really shows
     * runs onShow (the page Navi was left on reloaded its pictures, data and polls for nothing). Its background comes
     * without a fade (the start landscape of now, not a 3 s crossfade from the one left behind).
     */
    override fun onResume() {
        super.onResume()
        // Back from Android's „Unbekannte Apps installieren“ (a panel over Navi on Android TV): a waiting update goes on.
        Updater.onFront(this)
        if (nav.visible) return // back from a dialog over Navi: nothing was hidden
        warmUpStart()
        // Behind another app a calm moment says nothing: measured again now.
        warmup.resumed()
        background.load(fade = false)
        // The page hidden in onStop (or one switched to while Navi was stopped) shows again: it polls again.
        nav.started()
        ProfilePreferences.sync(this)
        askProfile()
    }

    /**
     * „Wer sieht gerade fern?“ (I1) at a cold start and after standby ([Profiles.askDue]), when asking is on and there
     * are several profiles; never on the Menu key. The header's initial follows the profiles read here.
     */
    private fun askProfile() {
        val cfg = Config.get(this)
        if (!Profiles.askDue || !cfg.setupDone || !cfg.profilesAsk) {
            if (Profiles.askDue && (!cfg.profilesAsk)) Profiles.askDue = false
            if (Profiles.known.isEmpty()) Profiles.list(this) { kit.profileInitial() }
            return
        }
        Profiles.list(this) { list ->
            kit.profileInitial()
            if (!Profiles.askDue || list == null) return@list
            Profiles.askDue = false
            if (list.size >= 2 && isVisible && current?.key != "profile") open("profile")
        }
    }

    override fun onStop() {
        isVisible = false
        Music.stop()
        fairy.stop()
        warmup.stopped()
        ticker.stop()
        prebuilder.pause()
        // The foreground service keeps the process alive for hours: stop the page's polling (Spotify, Home Assistant).
        nav.stopped()
        // It also keeps Android from sending UI_HIDDEN or BACKGROUND (process state "foreground service"): the pictures
        // go now, while another app or Navi's player has the screen.
        trimPictures(hiddenOnly = false)
        Glow.remember(this)
        DevTools.detach(this)
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        layoutPending()
        if (StrictChecks.slowMs == 0L || event.action != KeyEvent.ACTION_DOWN) return dispatchKey(event)
        // `debug.strictMode`: every press with the focus it found and how long it took (tag NaviKeys).
        val before = window.decorView.findFocus()
        val t0 = SystemClock.uptimeMillis()
        val handled = dispatchKey(event)
        StrictChecks.key(event, handled, before, SystemClock.uptimeMillis() - t0) { window.decorView.findFocus() }
        return handled
    }

    /**
     * A key that comes while a layout is pending meets the views as they were before it: Android's view groups do not
     * hand a key to a focused view that was never laid out (a page just opened: no bounds yet), and the focus search
     * takes the old places (a tab shown just now still at 0 × 0). On the box several presses queue up behind a long frame
     * (a page opening, data arriving) and are delivered before its layout, one after the other: they were lost (owner
     * 2026-12-06: „manchmal reagiert es nicht auf Tastendrücke, weil im Hintergrund noch etwas lädt?“). The pending
     * layout runs first — the work the next frame would do anyway, only earlier — so every press acts on what the screen
     * is about to show.
     */
    private fun layoutPending() {
        val d = window.decorView
        if (d.width == 0 || d.height == 0) return
        if (!d.isLayoutRequested) {
            // A request that stopped below the root (one made while a layout ran: the window lays it out in a second
            // pass of its own) leaves the focused view's branch marked and the root not: it goes up again from the
            // highest view still marked.
            var marked: View? = null
            var v: View? = d.findFocus()
            while (v != null && v !== d) {
                if (v.isLayoutRequested || !v.isLaidOut) marked = v
                v = v.parent as? View
            }
            (marked ?: return).requestLayout()
        }
        d.measure(View.MeasureSpec.makeMeasureSpec(d.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(d.height, View.MeasureSpec.EXACTLY))
        d.layout(d.left, d.top, d.right, d.bottom)
    }

    private fun dispatchKey(event: KeyEvent): Boolean {
        fairy.wake()
        if (event.action == KeyEvent.ACTION_DOWN) Idle.touch()
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && code == swallowUp) { swallowUp = 0; return true }
        // A keyboard's Escape is Back (Android 12's key maps give it no fallback): on its release, like the remote's.
        if (code == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) goBack()
            return true
        }
        // Nothing selected yet: the first D-pad/OK press only selects the default item (the fairy flies there).
        if (event.action == KeyEvent.ACTION_DOWN && parking.isFocused && code in SELECT_KEYS) {
            swallowUp = code
            focusIn(current ?: start)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** A mouse or touch screen drives the D-pad's focus ([Pointer]): point = focus, click = OK, right button = Back. */
    private val pointer by lazy { Pointer({ window.decorView }, { dispatchKeyEvent(it) }, { goBack() }, { parking }) }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        fairy.wake()
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) Idle.touch()
        return pointer.touch(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> { fairy.wake(); Idle.touch(); pointer.hover(ev) }
            MotionEvent.ACTION_SCROLL -> if (pointer.scroll(ev)) return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    /** Builds the pages ahead in idle time, one small step at a time ([Prebuilder]). */
    private val prebuilder: Prebuilder by lazy {
        Prebuilder(pagesView, object : Prebuilder.Host {
            override val destroyed: Boolean get() = isDestroyed
            // Also while Start loads (its cards come first: on the box a page's build competed with them) or calm is
            // measured (nothing new starts then); while the fairy waits for the pages they come in a hurry.
            override val busy: Boolean
                get() = SystemClock.uptimeMillis() - Idle.lastKeyAt < BUSY_AFTER_KEY_MS || fairy.inMotion || warmup.busy
            override val hurry: Boolean get() = warmup.hurry
            override fun isBuilt(key: String) = nav.isBuilt(key)
            override fun buildHidden(key: String): Screen {
                val s = nav.make(key)
                nav.add(key, s)
                s.root.visibility = View.GONE
                (s.root as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                pagesView.addView(s.root, -1, -1)
                placePage(s)
                return s
            }
            override fun isCurrent(s: Screen) = current === s
            override fun loadBackground(s: Screen, cb: (Backgrounds.Loaded) -> Unit) = background.decode(s, cb)
        }).apply { onIdle = { warmup.pagesBuilt() } }
    }

    /** Start with nothing selected: the fairy hovers at her home point until the first key. */
    private fun parkFocus() {
        if (current === start) parking.requestFocus()
    }

    // ---- the start's warm-up; the fairy waits for it -------------------------------------------------------

    /** Start loaded → the pages built ahead → (the fairy waiting) calm; with the fairy off too ([StartWarmup]). */
    private val warmup: StartWarmup by lazy { StartWarmup(root, { prebuilder }, PREBUILT) { warmedUp() } }
    /** What the fairy's arrival brings: the start's call ([Sounds.greet]) or the Menu key's ([Sounds.call]). */
    private var greetOnArrival = false
    private var callOnArrival = false

    /**
     * Start shows but still loads its cards (a cold start, or a return while they reload): the warm-up runs, and the
     * fairy (when on) waits outside the picture until it is calm. Keys work meanwhile but do not bring her; another page
     * releases her.
     */
    private fun warmUpStart() {
        if (current !== start) return
        if (warmup.begin(start, fairyWaits = fairy.fairyOn)) fairy.held = fairy.fairyOn
    }

    /** The warm-up ended: she flies in from the side, her call with her (only while Navi is in front). */
    private fun warmedUp() {
        if (!fairy.held) return
        fairy.held = false
        if (!isVisible) { fairy.stop(); greetOnArrival = false; callOnArrival = false; return }
        if (greetOnArrival) Sounds.greet() else if (callOnArrival) Sounds.call()
        greetOnArrival = false
        callOnArrival = false
        sayUpdated()
    }

    /** What a new version says once ([Updated]), null when said or nothing to say. */
    private var updatedNote: String? = null

    /**
     * Every 2 s while the fairy still waits for the start (another page may release her without her arrival) or Navi is
     * not in front yet, at most 30 s.
     */
    private fun sayUpdatedSoon(tries: Int = 15) {
        root.postDelayed({ if ((fairy.held || !isVisible) && tries > 0) sayUpdatedSoon(tries - 1) else sayUpdated() }, 2000)
    }

    private fun sayUpdated() {
        val note = updatedNote ?: return
        if (!isVisible) return
        updatedNote = null
        Log.i(TAG, "updated: $note")
        say(note, 6)
    }

    // ---- background ----------------------------------------------------------------------------------------

    /** The shown page wants another background (it follows its selected item): crossfade to it. */
    override fun refreshBackground() = background.load(fade = true)

    override fun warmBackground(art: String) = background.warm(art)

    // ---- actions -------------------------------------------------------------------------------------------

    /**
     * Starts an app; the fairy dashes into the tile while the app comes up. The operator's TV app (live TV plugin)
     * resumes live TV on the last channel instead of opening on whatever page it was left.
     */
    override fun launch(ref: AppRef, from: View?) {
        AppsRepo.launched(this, ref.pkg)
        if (LiveTvRepo.forApp(ref.pkg) != null && liveTv(from) { it.resumeLive() }) return
        Music.stop()
        dashTo(from)
        if (!Apps.launch(this, ref)) toast(t("error.app_not_found", ref.label ?: ref.pkg))
    }

    /** A channel of Ansehen's live TV (guide, cards, list): in the operator's app, TV on the box first. */
    override fun playChannel(c: TvChannel, from: View?) {
        LiveTvRepo.plugin()?.appPackage?.let { AppsRepo.launched(this, it) }
        liveTv(from) { it.play(c) }
    }

    /**
     * Runs [action] on the live TV plugin ([UserActions.liveTv]: it switches the TV to the box and starts the
     * operator's app); the fairy dashes into [from]. False when there is no usable live TV plugin.
     */
    private fun liveTv(from: View?, action: (LiveTv) -> Unit): Boolean {
        if (LiveTvRepo.plugin() == null) return false
        Music.stop()
        dashTo(from)
        return UserActions.liveTv(action) { toast(it) }
    }

    /** Plays a library item in Navi's player (or in the library's own app, see [Player.play]). */
    override fun playMedia(itemId: String, from: View?, startMs: Long, audio: String?, subtitle: String?) {
        Music.stop()
        dashTo(from)
        MediaRepo.playing(itemId)
        Player.play(this, itemId, startMs, audio, subtitle)
    }

    private var permissionAnswer: ((Boolean) -> Unit)? = null

    override fun askPermission(permission: String, cb: (Boolean) -> Unit) {
        permissionAnswer = cb
        requestPermissions(arrayOf(permission), REQUEST_PERMISSION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSION) return
        val cb = permissionAnswer ?: return
        permissionAnswer = null
        cb(grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    override fun startIntent(intent: Intent, from: View?) {
        Music.stop()
        dashTo(from)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(t("error.no_app"))
        }
    }

    private fun dashTo(v: View?) {
        if (v == null) return
        Ui.layoutPos(v, pos)
        fairy.dash(pos[0] + v.width / 2f, pos[1] + v.height / 2f)
    }

    override fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---- memory --------------------------------------------------------------------------------------------

    /**
     * Lets decoded pictures go (L1): every page's but Start's ([Screen.dropPictures]; [hiddenOnly]: also not the shown
     * page's), the image cache, app art and every background except the shown one and Start's (its blurred copy too),
     * so the Menu key stays instant. Pages load theirs again when they show.
     */
    private fun trimPictures(hiddenOnly: Boolean) {
        val before = "images ${Images.cachedBytes / 1024} KB, app art ${Apps.artBytes / 1024} KB, backgrounds ${Backgrounds.cachedCount}"
        for (s in nav.pages) if (s !== start && !(hiddenOnly && s === current)) s.dropPictures()
        if (hiddenOnly) Images.trim() else Images.clear()
        Apps.trimArt()
        background.trim(start)
        Log.i(TAG, "trim${if (hiddenOnly) " hidden" else ""}: $before → images ${Images.cachedBytes / 1024} KB, backgrounds ${Backgrounds.cachedCount}")
    }

    /** The RUNNING_* levels are deprecated from API 34 on (not sent there); the box (Android 12) sends them. */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Navi behind other apps keeps a foreground service, so the levels that arrive then are RUNNING_* (never
        // UI_HIDDEN or BACKGROUND, see onStop): short of memory, the data caches go too (asked again on the next visit).
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || !isVisible && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            trimPictures(hiddenOnly = false)
            MediaRepo.trim()
            ch.pburkhalter.navitv.content.RequestsRepo.trim()
            MusicRepo.trim()
            LiveTvRepo.trim()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) Images.trim()
        // In front while the box runs low: the hidden pages' pictures go.
        else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trimPictures(hiddenOnly = true)
    }

    companion object {
        private const val REQUEST_PERMISSION = 41
        private val SELECT_KEYS = intArrayOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
        )
        const val TAG = "Navi"
        /** Prebuilding waits this long after a key (and while the fairy flies, Start loads or calm is measured). */
        private const val BUSY_AFTER_KEY_MS = 1000L
        /** The pages built ahead, in this order: Ansehen first (most used, heaviest). */
        private val PREBUILT = listOf("watch", "home", "play", "music", "apps", "settings", "search")
        const val EXTRA_SCREEN = "screen"
        /** With [EXTRA_SCREEN], from the control API's navigate: a view, a settings category, an item's details. */
        const val EXTRA_VIEW = "view"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_ITEM = "item"
        /** Without [EXTRA_SCREEN], from the control API (navigate home, the key `menu`): Start, also from the wizard. */
        const val EXTRA_HOME = "home"
        /** From the control API's play while no page runs ([playIntent]): an item to play, its start and track wishes. */
        const val EXTRA_PLAY = "play"
        const val EXTRA_START = "start"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_SUBTITLE = "subtitle"
        /** The manifest's non-exported alias of this activity: only Navi itself starts it ([handleIntent] trusts it). */
        private const val INTERNAL = "ch.pburkhalter.navitv.Internal"
        private const val EXTRA_OMNI = "omni"
        private class OmniLaunch(val id: Long, val content: OmniContent)
        private var omniId = 0L
        // One pending foreground request. A newer request supersedes any older intent still in transit.
        private val pendingOmni = java.util.concurrent.atomic.AtomicReference<OmniLaunch>()

        @Synchronized
        internal fun showOmni(ctx: Context, content: OmniContent) {
            val launch = OmniLaunch(++omniId, content)
            pendingOmni.set(launch)
            try {
                ctx.startActivity(internal(ctx).putExtra(EXTRA_OMNI, launch.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } catch (e: RuntimeException) {
                pendingOmni.compareAndSet(launch, null)
                throw e
            }
        }

        /** Navi's own way to this activity (with a subpage, playback, a page of the API or the Menu key's `navi:<key>`). */
        fun internal(ctx: Context): Intent = Intent().setClassName(ctx.packageName, INTERNAL)

        /** Navi in front, playing [itemId] in its player as [playMedia] does. */
        fun playIntent(ctx: Context, itemId: String, startMs: Long, audio: String?, subtitle: String?): Intent = internal(ctx)
            .putExtra(EXTRA_PLAY, itemId).putExtra(EXTRA_START, startMs).putExtra(EXTRA_AUDIO, audio).putExtra(EXTRA_SUBTITLE, subtitle)
        /** The running activity (main thread only), for the API. */
        var live: MainActivity? = null
    }
}
