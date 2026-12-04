package ch.pburkhalter.navitv.api.setup

import android.content.Context
import ch.pburkhalter.navitv.api.MusicFile
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.api.setup.SetupHtml.Section
import ch.pburkhalter.navitv.api.setup.SetupHtml.esc
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.ProfilePreferences
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.GuestWifi
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.ui.pages.PhoneDictation

/**
 * The page's sections besides the services: „Anpassen“ (Zuhause, Quellen aufwecken, Profile, Wetterbilder,
 * Hintergrundmusik, Gäste-WLAN) and „Werkzeuge“ (Suche, a problem's Notiz). Blocking: Zuhause asks the home for its
 * devices (the HTTP server's worker).
 */
internal object SetupExtras {
    const val SEARCH_MAX = 100
    const val NOTE_MAX = 2000

    fun customize(app: Context, guestToken: String): List<Section> {
        val out = ArrayList<Section>()
        home(app, out)
        profiles(app)?.let { out += it }
        out += weather()
        out += music(app)
        out += guests(app, guestToken)
        return out
    }

    fun tools(): List<Section> {
        val out = ArrayList<Section>()
        // Suche's field (H1): the phone's keyboard types or dictates, the TV searches.
        out += Section(WebSetup.ANCHOR_SEARCH, t("web.search.title"), "", "", t("web.search.sub"), null) { sb ->
            sb.append("<p>").append(esc(t("web.search.intro"))).append("</p>")
            SetupHtml.form(sb, "/setup/search", WebSetup.ANCHOR_SEARCH)
            sb.append("<label class=\"lab\" for=\"q\">").append(esc(t("web.search.title"))).append("</label><input id=\"q\" name=\"q\" type=\"search\" enterkeyhint=\"search\" autocomplete=\"off\" maxlength=\"")
                .append(SEARCH_MAX).append("\" required>")
            SetupHtml.button(sb, t("web.search.send"), "pri")
            sb.append("</form>")
        }
        // A reported problem's note (H2, s4): only while the TV's sheet waits for it.
        if (PhoneDictation.waiting) out += Section(WebSetup.ANCHOR_NOTE, t("web.note.title"), "", "", t("web.note.sub"), null) { sb ->
            sb.append("<p>").append(esc(t("web.note.intro"))).append("</p>")
            SetupHtml.form(sb, "/setup/note", WebSetup.ANCHOR_NOTE)
            sb.append("<label class=\"lab\" for=\"note-t\">").append(esc(t("web.note.title"))).append("</label><textarea id=\"note-t\" name=\"note\" rows=\"4\" maxlength=\"")
                .append(NOTE_MAX).append("\" required></textarea>")
            SetupHtml.button(sb, t("web.note.send"), "pri")
            sb.append("</form>")
        }
        return out
    }

    // ---- Zuhause and the sources' wake devices ---------------------------------------------------------------------

    /** Zuhause (and, with enabled sources, Quellen aufwecken: it needs the home's devices). */
    private fun home(app: Context, out: MutableList<Section>) {
        val h = HomeRepo.status(app) ?: return
        if (!h.ready) {
            out += Section(WebSetup.ANCHOR_HOME, t("home.title"), t("web.status.open"), "warn", t("web.home.setup_first", h.name), null) { sb ->
                sb.append("<p>").append(esc(t("web.home.setup_first", h.name))).append("</p>")
            }
            return
        }
        val data = try { HomeRepo.entitiesBlocking().orEmpty() to HomeRepo.offeredScenesBlocking().orEmpty() } catch (e: Exception) { null }
        if (data == null) {
            out += Section(WebSetup.ANCHOR_HOME, t("home.title"), t("web.status.no_answer"), "warn", t("web.home.no_answer", h.name), null) { sb ->
                sb.append("<p>").append(esc(t("web.home.no_answer", h.name))).append("</p>")
            }
            return
        }
        val (all, offered) = data
        val cfg = Config.get(app)
        val favCount = HomeFavorites.normalize(cfg.homeFavorites).size
        out += Section(WebSetup.ANCHOR_HOME, t("home.title"), t("web.home.badge"), "", t("web.home.sub", favCount, cfg.homeScenes.size), null) { sb ->
            homeBody(app, sb, all, offered)
        }
        val sources = cfg.sources.filter { it.enabled }
        if (sources.isNotEmpty()) {
            val waking = sources.count { it.wake.isNotEmpty() }
            out += Section(WebSetup.ANCHOR_WAKE, t("web.wake.title"), t("web.wake.count", waking, sources.size), "", t("web.wake.sub"), null) { sb ->
                wakeBody(app, sb, all, offered)
            }
        }
    }

    private fun homeBody(app: Context, sb: StringBuilder, all: List<EntityInfo>, offered: List<EntityInfo>) {
        val cfg = Config.get(app)
        val scenes = cfg.homeScenes.map { it.entity }.toSet()
        // What the home offers as scenes, plus the scenes already chosen (e.g. a switch used as one), so saving keeps them.
        val sceneIds = offered.mapTo(LinkedHashSet()) { it.id } + scenes.filter { id -> all.any { it.id == id } }
        sb.append("<p>").append(esc(t("web.home.intro"))).append("</p>")
        SetupHtml.form(sb, "/setup/home", WebSetup.ANCHOR_HOME)
        // Start's weather: one of the home's weather entities, or the first one ("" = automatic).
        val weathers = all.filter { it.kind == DeviceKind.WEATHER }
        val weather = cfg.homeWeather
        sb.append("<label class=\"lab\" for=\"home-wx\">").append(esc(t("web.home.weather"))).append("</label><select id=\"home-wx\" name=\"weather\">")
        SetupHtml.option(sb, "", t("settings.home.weather_auto"), weather.isEmpty())
        if (weather.isNotEmpty() && weathers.none { it.id == weather }) SetupHtml.option(sb, weather, weather, true)
        for (e in weathers) SetupHtml.option(sb, e.id, "${e.name} · ${e.id}", e.id == weather)
        sb.append("</select><fieldset><legend class=\"lab\">").append(esc(t("home.scenes"))).append("</legend>")
        val names = offered.associate { it.id to it.name } + all.associate { it.id to it.name }
        for (id in sceneIds) SetupHtml.check(sb, "scene", id, names[id] ?: id, id in scenes)
        // Zuhause's favourites (config `home.favorites`): the chosen ones first in their order, then every device and scene;
        // ↑ ↓ move a row, and the boxes are sent in the page's order, which is the order stored.
        val favs = HomeFavorites.normalize(cfg.homeFavorites)
        sb.append("</fieldset><fieldset><legend class=\"lab\">").append(esc(t("web.home.favorites"))).append("</legend>")
            .append(SetupHtml.hidden("favs", "1")).append("<div class=\"rows\">")
        for (id in (favs + all.map { it.id } + sceneIds).distinct()) {
            sb.append("<div class=\"row\">")
            SetupHtml.check(sb, "fav", id, names[id] ?: id, id in favs)
            sb.append("<button type=\"button\" class=\"mini\" aria-label=\"").append(esc(t("web.home.up"))).append("\" data-move=\"-1\">↑</button>")
                .append("<button type=\"button\" class=\"mini\" aria-label=\"").append(esc(t("web.home.down"))).append("\" data-move=\"1\">↓</button></div>")
        }
        sb.append("</div></fieldset>")
        SetupHtml.button(sb, t("web.save"), "pri")
        sb.append("</form>")
    }

    /**
     * Which Home device wakes a source before Navi puts it on the TV (config `sources[].wake`, e.g. the Switch 2's
     * ESP32 waker): one choice per enabled source among the home's buttons and scenes.
     */
    private fun wakeBody(app: Context, sb: StringBuilder, all: List<EntityInfo>, offered: List<EntityInfo>) {
        val sources = Config.get(app).sources.filter { it.enabled }
        val options = (all.filter { it.kind == DeviceKind.BUTTON } + offered).distinctBy { it.id }
        sb.append("<p>").append(esc(t("web.wake.intro"))).append("</p>")
        SetupHtml.form(sb, "/setup/wake", WebSetup.ANCHOR_WAKE)
        for (s in sources) {
            val id = "wake-" + s.id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
            sb.append("<label class=\"lab\" for=\"").append(esc(id)).append("\">").append(esc(s.name)).append("</label><select id=\"")
                .append(esc(id)).append("\" name=\"wake.").append(esc(s.id)).append("\">")
            SetupHtml.option(sb, "", t("web.wake.none"), s.wake.isEmpty())
            // A chosen device the home no longer lists stays selected, so saving keeps it.
            if (s.wake.isNotEmpty() && options.none { it.id == s.wake }) SetupHtml.option(sb, s.wake, s.wake, true)
            for (e in options) SetupHtml.option(sb, e.id, "${e.name} · ${e.id}", e.id == s.wake)
            sb.append("</select>")
        }
        SetupHtml.button(sb, t("web.save"), "pri")
        sb.append("</form>")
    }

    // ---- Profiles (I1) --------------------------------------------------------------------------------------------

    /**
     * The profiles: each account signed in on the box with its name, PIN (four digits, empty removes it) and „Abmelden“;
     * then „Profil hinzufügen“ (one of the server's accounts or a typed name, and its password).
     */
    private fun profiles(app: Context): Section? {
        val lib = MediaRepo.library(app) ?: return null
        if (!lib.status().ready) return null
        val accounts = try { lib.accounts() } catch (e: Exception) { emptyList() }
        val public = try { lib.publicAccounts() } catch (e: Exception) { emptyList() }
        if (accounts.isEmpty() && public.isEmpty()) return null
        val chip = if (accounts.size == 1) t("web.profiles.one") else t("web.profiles.count", accounts.size)
        return Section(WebSetup.ANCHOR_PROFILES, t("web.profiles.title"), chip, "", t("web.profiles.sub"), null) { sb ->
            val active = lib.account
            sb.append("<p>").append(esc(t("web.profiles.intro"))).append("</p>")
            for ((i, a) in accounts.withIndex()) {
                ProfilePreferences.sync(app, a.id)
                val pin = Profiles.hasPin(app, a.id)
                val shown = Profiles.displayName(app, a)
                sb.append("<div class=\"sub\"><h3>").append(esc(shown))
                if (a.id == active) sb.append(" <span class=\"chip ok\">").append(esc(t("web.profiles.active"))).append("</span>")
                if (pin) sb.append(" <span class=\"chip\">").append(esc(t("web.profiles.has_pin"))).append("</span>")
                sb.append("</h3>")
                SetupHtml.form(sb, "/setup/profiles/name", WebSetup.ANCHOR_PROFILES)
                sb.append(SetupHtml.hidden("account", a.id)).append("<label class=\"lab\" for=\"pn-$i\">").append(esc(t("web.profiles.name_label")))
                    .append("</label><input id=\"pn-$i\" name=\"name\" maxlength=\"").append(Profiles.NAME_MAX)
                    .append("\" autocomplete=\"off\" value=\"").append(esc(shown)).append("\"><small class=\"hint\">").append(esc(t("web.profiles.name_hint", a.name)))
                    .append("</small>")
                SetupHtml.button(sb, t("web.profiles.name_save"), "")
                sb.append("</form>")
                SetupHtml.form(sb, "/setup/profiles/pin", WebSetup.ANCHOR_PROFILES)
                sb.append(SetupHtml.hidden("account", a.id)).append("<label class=\"lab\" for=\"pp-$i\">").append(esc(t("web.profiles.pin_label")))
                    .append("</label><input id=\"pp-$i\" name=\"pin\" type=\"password\" inputmode=\"numeric\" pattern=\"[0-9]{4}\" maxlength=\"4\" autocomplete=\"off\">")
                SetupHtml.button(sb, t(if (pin) "web.profiles.pin_change" else "web.profiles.pin_save"), "")
                sb.append("</form>")
                SetupHtml.form(sb, "/setup/profiles/remove", WebSetup.ANCHOR_PROFILES)
                sb.append(SetupHtml.hidden("account", a.id))
                SetupHtml.button(sb, t("web.profiles.remove"), "bad")
                sb.append("</form></div>")
            }
            val addable = public.filter { p -> accounts.none { it.id == p.id } }
            sb.append("<div class=\"sub\"><h3>").append(esc(t("web.profiles.add"))).append("</h3>")
            SetupHtml.form(sb, "/setup/profiles/add", WebSetup.ANCHOR_PROFILES)
            sb.append("<label class=\"lab\" for=\"pname\">").append(esc(t("web.profiles.user"))).append("</label>")
            if (addable.isNotEmpty()) {
                sb.append("<select id=\"pname\" name=\"name\">")
                for (p in addable) SetupHtml.option(sb, p.name, p.name, false)
                sb.append("</select>")
            } else sb.append("<input id=\"pname\" name=\"name\" autocomplete=\"off\" autocapitalize=\"none\" required>")
            sb.append("<label class=\"lab\" for=\"ppw\">").append(esc(t("web.profiles.password"))).append("</label>")
                .append("<input id=\"ppw\" name=\"password\" type=\"password\" autocomplete=\"off\">")
                .append("<small class=\"hint\">").append(esc(t("web.profiles.password_hint"))).append("</small>")
            SetupHtml.button(sb, t("web.profiles.sign_in"), "pri")
            sb.append("</form></div>")
        }
    }

    // ---- weather pictures, music, guests ----------------------------------------------------------------------------

    /**
     * Start's weather pictures: a picker for up to 16 files, each named for its weather (`tag-sonnig.jpg`, `day-clear.png`:
     * [WeatherArt.ALIASES]); the script scales each to 960 × 540 (cover) and sends it as a JPEG (`PUT /setup/weather/<id>`),
     * then says how many it saved and which names it did not know. „Standardbilder verwenden“ removes the own ones.
     */
    private fun weather(): Section {
        val own = WeatherArt.ownIds().size
        return Section(WebSetup.ANCHOR_WEATHER, t("web.weather.title"), if (own > 0) t("weather.art.own", own) else t("weather.art.default"),
            "", t("web.weather.sub"), null) { sb ->
            sb.append("<p>").append(esc(t("web.weather.text"))).append("</p>")
            sb.append("<label class=\"btn pri file\">").append(esc(t("web.weather.pick")))
                .append("<input type=\"file\" accept=\"image/*\" multiple data-upload=\"weather\"></label><small class=\"hint\" data-status></small>")
                .append("<noscript><p class=\"hint\">").append(esc(t("web.needs_script"))).append("</p></noscript>")
            if (own > 0) {
                SetupHtml.form(sb, "/setup/weather/remove", WebSetup.ANCHOR_WEATHER)
                SetupHtml.button(sb, t("web.weather.reset"), "bad")
                sb.append("</form>")
            }
        }
    }

    private fun music(app: Context): Section {
        val f = MusicFile.file(app)
        return Section(WebSetup.ANCHOR_MUSIC, t("settings.sounds.music"), if (f != null) t("web.music.own") else "Waldlicht", "", t("web.music.sub"), null) { sb ->
            sb.append("<p>").append(esc(t("web.music.intro"))).append("</p>")
            if (f != null) sb.append("<p class=\"done\">").append(esc(Config.get(app).musicName ?: t("music.title")))
                .append(" (").append(f.length() / 1024).append(" KB)</p>")
            sb.append("<label class=\"btn pri file\">").append(esc(t("web.music.choose")))
                .append("<input type=\"file\" accept=\"audio/*\" data-upload=\"music\"></label><small class=\"hint\" data-status></small>")
                .append("<noscript><p class=\"hint\">").append(esc(t("web.needs_script"))).append("</p></noscript>")
            if (f != null) {
                SetupHtml.form(sb, "/setup/music/remove", WebSetup.ANCHOR_MUSIC)
                SetupHtml.button(sb, t("web.music.remove"), "bad")
                sb.append("</form>")
            }
        }
    }

    /** The Wi-Fi's name (shown) and password (never shown: the field stays empty, empty keeps the stored one). */
    private fun guests(app: Context, token: String): Section {
        val ssid = Config.get(app).guestSsid
        val hasPw = Secrets.has(app, GuestWifi.SECRET)
        val chip = ssid.ifEmpty { t("plugin.short.not_set_up") }
        return Section(WebSetup.ANCHOR_GUESTS, t("web.guests.title"), chip, if (ssid.isNotEmpty()) "ok" else "", t("web.guests.sub"), null) { sb ->
            val tokenField = SetupHtml.hidden(SetupPage.GUEST_FORM_TOKEN, token)
            sb.append("<p>").append(esc(t("web.guests.intro"))).append("</p>")
            SetupHtml.form(sb, SetupPage.GUEST_SAVE, WebSetup.ANCHOR_GUESTS)
            sb.append(tokenField)
                .append("<label class=\"lab\" for=\"gs\">").append(esc(t("web.guests.ssid"))).append("</label>")
                .append("<input id=\"gs\" name=\"ssid\" type=\"text\" autocomplete=\"off\" autocapitalize=\"none\" spellcheck=\"false\" maxlength=\"")
                .append(GuestWifi.SSID_MAX).append("\" value=\"").append(esc(ssid)).append("\" required>")
                .append("<label class=\"lab\" for=\"gp\">").append(esc(t("web.guests.password"))).append("</label>")
                .append("<input id=\"gp\" name=\"password\" type=\"password\" autocomplete=\"new-password\" maxlength=\"").append(GuestWifi.PASSWORD_MAX)
                .append("\" placeholder=\"").append(esc(if (hasPw) t("web.saved_secret") else "")).append("\">")
            if (hasPw) sb.append("<small class=\"hint ok\">✓ ").append(esc(t("web.secret_saved"))).append("</small>")
            sb.append("<label class=\"check\"><input type=\"checkbox\" name=\"open\" value=\"1\"").append(if (ssid.isNotEmpty() && !hasPw) " checked" else "")
                .append("><span>").append(esc(t("web.guests.open"))).append("</span></label>")
            SetupHtml.button(sb, t("web.save"), "pri")
            sb.append("</form>")
            if (ssid.isNotEmpty()) {
                SetupHtml.form(sb, SetupPage.GUEST_REMOVE, WebSetup.ANCHOR_GUESTS)
                sb.append(tokenField)
                SetupHtml.button(sb, t("web.guests.remove"), "bad")
                sb.append("</form>")
            }
        }
    }
}
