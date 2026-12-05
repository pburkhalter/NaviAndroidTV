package ch.pburkhalter.navitv

import android.app.Application
import android.content.Intent
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.debug.StrictChecks
import ch.pburkhalter.navitv.plugins.AppPluginHost
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.BoxShell
import ch.pburkhalter.navitv.system.HomeApp
import ch.pburkhalter.navitv.system.SystemInfo
import ch.pburkhalter.navitv.system.TvRouting
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.update.Updater

/**
 * The process's own start, whatever starts it (the launcher, the API service after boot, the Menu-key service, the
 * player, the admin receiver): texts, screen metrics, the image loader, the box shell and the plugins, once. The order
 * matters: texts first, then the config's localized defaults and the plugins' names.
 */
class NaviApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // A plugin's own process (Tailscale's `:tailnet`, Spotify's player `:spotify`) runs only its service: none of this
        // start, and never a second writer of the config.
        if (Application.getProcessName() != packageName) return
        // Config.get loads the texts too (before its defaults); this documents the order and is free then.
        val cfg = Config.get(this)
        StrictChecks.init(cfg)
        // The config is the one file read here on the main thread (everything below needs it); the rest on workers.
        Secrets.warm(this)
        I18n.init(this, cfg.language)
        Ui.init(this)
        // What the activity's first frame needs from the assets, read ahead on a worker (cold start); and what the
        // settings and the wizard ask of the system, so their pages never wait for a binder call.
        Theme.warm(this)
        WeatherArt.warm(this)
        GamesRepo.warm(this)
        HomeApp.warm(this)
        SystemInfo.warm()
        WebSetup.warm()
        Images.init(this)
        BoxShell.init(this)
        PluginRegistry.init(this, AppPluginHost(
            this, cfg,
            baseUrlOf = { WebSetup.baseUrl(this) },
            phoneUrlOf = { id -> WebSetup.urlFor(this, id) },
            navi = { Intent(this, MainActivity::class.java) },
            tvToBox = { TvRouting.showBox(this) },
            shellReadyOf = { BoxShell.ready },
            runShell = { command, wait -> BoxShell.run(command, wait) },
        ))
        // The sideload build's self-update: a daily look at the GitHub releases, the first a minute after the start.
        Updater.init(this)
    }
}
