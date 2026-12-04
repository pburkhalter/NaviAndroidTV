package ch.pburkhalter.navitv.core

import android.content.Context
import org.json.JSONObject

/**
 * What a plugin gets from the launcher ([Plugin.init]): the union of the narrow parts below. A plugin keeps the whole
 * host; a helper class of it takes only the part it uses (its settings, its secrets), so a JVM test fakes that part
 * alone.
 */
interface PluginHost : PluginSettings, SecretStore, DeviceAccess, PhoneLink, LibraryBroker

/** The plugin's config section `plugins.<id>`. */
interface PluginSettings {
    /**
     * The plugin's own config section (`plugins.<id>`), mutable from any thread (each single read or write is safe:
     * the launcher guards the whole config with one lock); call [save] after changes. Several changes that belong
     * together, or a check followed by a write, go through [editSettings].
     */
    fun settings(pluginId: String): JSONObject

    /** Saves the config (any thread, returns at once: the launcher writes it shortly after, changes coalesced). */
    fun save()

    /**
     * Changes the plugin's settings in one step, then saves: no other access to the config (the main thread's reads,
     * a save) runs in between. [block] must be quick (no I/O, no waiting).
     */
    fun editSettings(pluginId: String, block: (JSONObject) -> Unit) { block(settings(pluginId)); save() }
}

/** The plugin's secrets, named `<id>.<name>` ([Plugin.secretNames]); "" when not set; null (or "") removes one. */
interface SecretStore {
    fun secret(name: String): String

    fun setSecret(name: String, value: String?)
}

/** The box itself: Android, the box shell, apps in front, the TV's input. */
interface DeviceAccess {
    val context: Context

    /** The box's own shell (via local adb) has been allowed once by the user. */
    val shellReady: Boolean

    /**
     * Blocking. Runs a shell command on the box with shell rights (e.g. `cmd hdmi_control onetouchplay`).
     * The first call asks the user on the TV ("Allow debugging?"), waiting up to [authWaitMs].
     */
    fun shell(command: String, authWaitMs: Int = 4000): String

    /**
     * Starts the app [pkg] (e.g. a music player that must run to be reachable) and brings Navi back to the front
     * after [returnAfterMs] (0: stay in the app); the app keeps running in the background.
     */
    fun launchInBackground(pkg: String, returnAfterMs: Long)

    /** Brings Navi back to the front now (and cancels the pending return of [launchInBackground]). */
    fun returnToNavi()

    /**
     * Blocking. Makes the TV show the box (TV input API, else HDMI-CEC; nothing is sent when it already does).
     * False when no plugin could do it.
     */
    fun showBox(): Boolean = false
}

/** Navi's server as the phone and the browser reach it. */
interface PhoneLink {
    /** Public base URL of Navi's server (e.g. https://navi.example.com), for OAuth redirects. */
    val baseUrl: String

    /** Opens the phone setup page (fresh PIN if needed) and returns its URL with the PIN, scrolled to [pluginId]. */
    fun phoneSetupUrl(pluginId: String): String
}

/** The media library's active account, lent to another plugin (Seerr's login, H2). */
interface LibraryBroker {
    /** The media library's active account (profiles, I1), "" when none: a plugin keeps a login per account (H2). */
    val libraryAccount: String get() = ""

    /** Blocking. Approves another app's login [code] with the media library's active account ([MediaLibrary.approveLogin]). */
    fun approveLibraryLogin(code: String): Boolean = false
}
