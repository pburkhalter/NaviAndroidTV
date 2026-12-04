package ch.pburkhalter.navitv.ui.subpages.wizard

import android.view.View
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/** Whether the media library's server answers at home: found by discovery, or a configured address that takes a connection. */
private fun answersAtHome(h: WizardHost, lib: MediaLibrary?): Boolean {
    val found = (lib as? Discoverable)?.let { try { it.discover(3000) } catch (e: Exception) { emptyList() } }.orEmpty()
    Bg.main.post { h.foundLibraries = found }
    if (found.isNotEmpty()) return true
    return PluginRegistry.libraryAddresses().any { a ->
        try {
            val u = URI(if ("://" in a) a else "http://$a")
            val port = if (u.port > 0) u.port else if (u.scheme == "https") 443 else 80
            Socket().use { it.connect(InetSocketAddress(u.host ?: return@any false, port), 1500) }
            true
        } catch (e: Exception) { false }
    }
}

/**
 * Fernzugang (drafts e9, e10): only when needed — passed over („nicht nötig“) while the media library is set up or its
 * server answers at home; otherwise Tailscale's own setup (the login as a QR code, or a key on the phone page) before
 * the library, so the library step can use the tunnel at once.
 */
class TunnelStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.TUNNEL
    override val name get() = t("wizard.tunnel.name")
    override val hint get() = t("wizard.badge.if_needed")
    override val badge get() = t("wizard.badge.if_needed")
    override val icon get() = R.drawable.ic_link
    override val phoneAnchor get() = PluginRegistry.tunnel()?.id.orEmpty()
    override val phoneDriven get() = true

    override fun title() = t("wizard.tunnel.title")
    override fun text() = t("wizard.tunnel.text")
    override fun done() = PluginRegistry.tunnel()?.status()?.ready == true
    override fun summary() = t("wizard.tunnel.summary")

    override fun build() { body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2)) }

    override fun enter(forward: Boolean) {
        val tun = PluginRegistry.tunnel() ?: return h.notNeeded(this)
        val lib = PluginRegistry.realMedia()
        if (!done() && lib?.status()?.ready == true) { h.notNeeded(this); return }
        runFlow(SetupFlow { ui ->
            if (!done()) {
                ui.show(t("wizard.tunnel.checking"))
                if (answersAtHome(h, lib)) { Bg.main.post { h.notNeeded(this) }; return@SetupFlow }
            }
            tun.setup()?.run(ui)
        })
    }
}

/**
 * Mediathek (drafts e11–e13, required): the server — found at home ([Discoverable]), through the remote access, or typed
 * on the phone — then Quick Connect on the TV (the plugin's flow) or the login on the phone page.
 */
class LibraryStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.LIBRARY
    override val name get() = t("wizard.library.name")
    override val icon get() = R.drawable.ic_video_library
    private val lib: MediaLibrary = PluginRegistry.realMedia()!!
    override val hint get() = lib.name
    override val phoneAnchor get() = lib.id

    private enum class Mode { CHOOSE, LOGIN, PHONE, TUNNEL, DONE }
    private var mode = Mode.CHOOSE
    private val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private val problem = para(act, "", 11f)
    private val password = WizButton(act, t("wizard.library.password"), R.drawable.ic_link)
    private val quick = WizButton(act, t("wizard.library.quick_connect"), R.drawable.ic_refresh)
    private var firstRow: View? = null
    private var who = ""

    override fun title() = when (mode) {
        Mode.LOGIN, Mode.PHONE -> t("wizard.library.login_title", lib.name)
        Mode.DONE -> t("wizard.library.done_title")
        else -> t("wizard.library.title")
    }

    override fun text() = when (mode) {
        Mode.LOGIN -> t("wizard.library.login_text")
        Mode.PHONE -> t("wizard.library.phone_text")
        Mode.DONE -> t("wizard.library.done_text")
        else -> t("wizard.library.text", lib.name)
    }

    override fun done() = lib.status().ready
    override fun summary() = if (who.isEmpty()) lib.name else t("wizard.library.summary", lib.name, who)

    override fun build() {
        body.addView(rows)
        body.addView(problem, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp })
        body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2))
        password.onClick = { phone() }
        quick.onClick = { login() }
    }

    override fun enter(forward: Boolean) { if (done()) showDone() else showChoose() }

    override fun focus(): View? = when (mode) {
        Mode.CHOOSE -> firstRow
        Mode.LOGIN -> password
        Mode.PHONE -> quick
        else -> null
    }

    override fun onBack(): Boolean {
        if (mode == Mode.CHOOSE || mode == Mode.DONE) return false
        cancelFlow()
        showChoose()
        firstRow?.requestFocus()
        return true
    }

    private fun setMode(m: Mode) {
        mode = m
        left.removeAllViews()
        val flow = m == Mode.LOGIN || m == Mode.PHONE || m == Mode.TUNNEL
        rows.visibility = if (flow) View.GONE else View.VISIBLE
        problem.visibility = if (flow) View.GONE else View.VISIBLE
        flowPanel().visibility = if (flow) View.VISIBLE else View.GONE
        if (m == Mode.LOGIN) {
            listOf(t("wizard.library.qc1"), t("wizard.library.qc2"), t("wizard.library.qc3")).forEachIndexed { i, s ->
                left.addView(MarkRow(act, h.accent, h.green).apply { mark = MarkRow.NUMBER; number = "${i + 1}"; text = s },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp })
            }
            left.addView(password, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 14.dp; leftMargin = -password.glowPad })
        }
        if (m == Mode.PHONE) left.addView(quick, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = -quick.glowPad })
        h.changed(this)
        if (flow) left.post { h.refocus() }
    }

    private fun showChoose() {
        setMode(Mode.CHOOSE)
        rows.removeAllViews()
        firstRow = null
        rows.addView(caption(act, t("wizard.library.which")))
        val found = h.foundLibraries
        if (found == null) {
            rows.addView(MarkRow(act, h.accent, h.green).apply { mark = MarkRow.WAIT; text = t("wizard.library.searching") },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp; bottomMargin = 8.dp })
            background({ (lib as? Discoverable)?.discover(3000).orEmpty() }) { f ->
                h.foundLibraries = f ?: emptyList()
                if (mode == Mode.CHOOSE) { showChoose(); firstRow?.requestFocus() }
            }
        }
        found?.forEach { f ->
            add(f.name, listOf(f.detail, f.address, t("wizard.found_home")).filter { it.isNotEmpty() }.joinToString(" · "),
                R.drawable.ic_video_library, t("wizard.library.connect")) { connect(f) }
        }
        PluginRegistry.libraryAddresses().firstOrNull()?.let { a ->
            if (found?.none { it.address.trimEnd('/') == a.trimEnd('/') } != false)
                add(t("wizard.library.saved"), a, R.drawable.ic_video_library, t("wizard.library.connect")) { login() }
        }
        PluginRegistry.tunnel()?.takeIf { !it.status().ready }?.let { tun ->
            add(t("wizard.library.via_tunnel"), t("wizard.library.via_tunnel_hint"), R.drawable.ic_link, "") {
                setMode(Mode.TUNNEL)
                tun.setup()?.let { runFlow(it) { _ -> if (mode == Mode.TUNNEL) showChoose() } }
            }
        }
        add(t("wizard.library.other"), if (found?.isEmpty() == true) t("wizard.library.none_found") else t("wizard.library.other_hint"),
            R.drawable.ic_link, "") { phone() }
    }

    private fun add(title: String, sub: String, icon: Int, trail: String, go: () -> Unit) {
        val r = RowCard(act, 40)
        r.icon = act.getDrawable(icon); r.title = title; r.subtitle = sub; r.trail = trail; r.chevron = true
        r.onClick = go
        rows.addRow(r, firstRow == null, r.glowPad)
        if (firstRow == null) firstRow = r
    }

    private fun connect(f: Found) {
        problem.text = t("wizard.library.connecting", f.name)
        background({ (lib as Discoverable).useFound(f) ?: "" }) { err ->
            when {
                err == null -> problem.text = error
                err.isNotEmpty() -> problem.text = err
                // The plugin stored the address; the pages hear of it like after the phone page's save.
                else -> { problem.text = ""; cfg.changed(); login() }
            }
        }
    }

    /** Quick Connect on the TV (the plugin's flow), with the remote access offered when the server does not answer. */
    private fun login() {
        setMode(Mode.LOGIN)
        val flow = lib.setup() ?: return
        runFlow(libraryFlow(flow)) { if (done()) showDone() }
    }

    /** The address and the login on the phone page: the TV follows until the library is connected. */
    private fun phone() {
        setMode(Mode.PHONE)
        runFlow(SetupFlow { ui ->
            val url = WebSetup.urlFor(act, lib.id)
            var seen = WebSetup.saves
            while (!ui.cancelled && !lib.status().ready) {
                ui.show(t("wizard.library.phone_title"), WebSetup.pin, t("wizard.library.phone_hint"))
                ui.link(url, t("wizard.phone.scan"))
                while (!ui.cancelled && WebSetup.saves == seen && !lib.status().ready) Thread.sleep(600)
                seen = WebSetup.saves
            }
        }) { if (done()) showDone() }
    }

    private fun showDone() {
        setMode(Mode.DONE)
        rows.removeAllViews()
        val head = label(act, "✓", 30f, Fonts.bold, h.green)
        rows.addView(head)
        val line = label(act, t("wizard.library.connected"), 17f, Fonts.semibold)
        rows.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 6.dp })
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
        rows.addView(para(act, t("wizard.library.profiles_note"), 11f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12.dp })
        background({ lib.accounts().map { it.id to ch.pburkhalter.navitv.content.Profiles.displayName(act, it) } }) { accounts ->
            val a = accounts.orEmpty()
            val active = a.firstOrNull { it.first == lib.account } ?: a.firstOrNull()
            who = active?.second.orEmpty()
            if (who.isNotEmpty()) line.text = t("wizard.library.connected_as", who)
            a.forEach { acc -> list.addView(MarkRow(act, h.accent, h.green).apply { mark = MarkRow.DONE; text = acc.second }) }
        }
    }

    /**
     * The library's own flow; its server not answering while the remote access could carry its address offers
     * „Nochmals versuchen“ and „Fernzugang einrichten“ (Tailscale's flow, then the library's again).
     */
    private fun libraryFlow(flow: SetupFlow) = SetupFlow { ui ->
        while (!ui.cancelled) {
            try {
                flow.run(ui)
                return@SetupFlow
            } catch (e: IOException) {
                val tunnel = PluginRegistry.tunnel()
                if (ui.cancelled || tunnel == null || tunnel.status().ready || !Errors.unreachable(e) ||
                    PluginRegistry.libraryAddresses().none(tunnel::mayCarry)) throw e
                when (ui.choose(Errors.text(e), listOf(t("wizard.tunnel.retry"), t("wizard.tunnel.set_up")))) {
                    0 -> {}
                    1 -> tunnel.setup()?.run(ui)
                    else -> return@SetupFlow
                }
            }
        }
    }
}
