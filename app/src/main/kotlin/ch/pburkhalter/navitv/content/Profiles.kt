package ch.pburkhalter.navitv.content

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.LibraryAccount
import ch.pburkhalter.navitv.core.net.Tls
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Secrets
import org.json.JSONObject

/**
 * Profiles (owner 2026-11-29, I1): each person their own account on the media library, signed in on this box (the
 * library keeps one login per account: [ch.pburkhalter.navitv.core.MediaLibrary.accounts]). Navi adds a name per
 * profile ([displayName]: Jellyfin users have only a user name), a local PIN per
 * profile (set on the phone page; secret `profiles.pins`: {account: SHA-256 of "<account>:<pin>"}), the guest
 * (`profiles.guest`, shown as „Gast“) and whether to ask at a cold start and after standby (`profiles.ask`).
 * Switching drops every cached answer of the library ([MediaRepo.accountChanged]); Spotify, Zuhause and the consoles
 * stay shared. The library's calls run on [Bg.io]; callbacks on the main thread.
 */
object Profiles {
    /** A profile: its account, whether it has a PIN, whether it is the guest, and its [name] in Navi. */
    class Profile(val account: LibraryAccount, val pin: Boolean, val guest: Boolean, val name: String = derive(account.name)) {
        val id: String get() = account.id
        /** The first word of [name] (Start's greeting). */
        val firstName: String get() = name.trim().split(SPACES).first()
    }

    private const val TAG = "NaviProfiles"
    private const val PINS = "profiles.pins"
    private val main = Handler(Looper.getMainLooper())

    /** The profiles last read (the header's initial; the cold start's question); empty until asked once. */
    @Volatile var known: List<Profile> = emptyList()
        private set

    /** „Wer sieht gerade fern?“ is due (a cold start, the screen on after standby); the activity asks when in front. */
    @Volatile var askDue = true

    /** The profiles, the guest last (null: the library did not answer). */
    fun list(ctx: Context, cb: (List<Profile>?) -> Unit) {
        val app = ctx.applicationContext
        Bg.io.execute {
            val r = try { read(app) } catch (e: Exception) { Log.w(TAG, "profiles: ${e.message}"); null }
            main.post { cb(r) }
        }
    }

    /** [list], waited for (a worker: the API). */
    fun read(ctx: Context): List<Profile> {
        val lib = MediaRepo.library(ctx) ?: return emptyList<Profile>().also { known = it }
        val cfg = Config.get(ctx)
        val pins = pins(ctx)
        val guest = cfg.profilesGuest
        val all = lib.accounts().map {
            ProfilePreferences.sync(ctx, it.id)
            Profile(it, pins.has(it.id), it.id == guest, displayName(ctx, it))
        }
        return (all.filter { !it.guest } + all.filter { it.guest }).also { known = it }
    }

    /** The synced name, the legacy local name, or a name derived from the login. */
    fun displayName(ctx: Context, a: LibraryAccount): String {
        val cfg = Config.get(ctx)
        val given = ProfilePreferences.name(cfg, ProfilePreferences.account(ctx, a.id)) ?: cfg.profileName(a.id)
        return given?.trim()?.take(NAME_MAX)?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) } ?: derive(a.name)
    }

    /**
     * A user name as a person's name: „patrik.burkhalter“ → „Patrik Burkhalter“ (split at . _ - and spaces, each part
     * capitalised); a name without them stays as it is („Anna“, „anna“).
     */
    fun derive(user: String): String {
        val u = user.trim()
        val parts = u.split(SEPARATORS).filter { it.isNotEmpty() }
        if (parts.isEmpty() || !SEPARATORS.containsMatchIn(u)) return u
        return parts.joinToString(" ") { p -> p.replaceFirstChar { it.titlecase(java.util.Locale.ROOT) } }
    }

    /**
     * Sets [id]'s name (blank: the derived one again). The pages that show it follow the config's change (Start's
     * greeting, the header's initial). Any thread.
     */
    fun rename(ctx: Context, id: String, name: String?) {
        val given = name?.trim()?.takeIf { it.isNotEmpty() }
        known = known.map { p -> if (p.id == id) Profile(p.account, p.pin, p.guest, given ?: derive(p.account.name)) else p }
        ProfilePreferences.rename(ctx, id, given)
    }

    /** The active profile (its name for the greeting), when the profiles were read; null without one. Cheap. */
    fun activeProfile(ctx: Context): Profile? = active(ctx)?.let { a -> refreshNames(ctx).firstOrNull { it.id == a } }

    /**
     * [known] with the names the config has now (`profiles.names` also changes over the API's config patch); the list
     * itself is kept when nothing changed. Cheap (a few profiles), any thread.
     */
    fun refreshNames(ctx: Context): List<Profile> {
        val now = known
        if (now.all { it.name == displayName(ctx, it.account) }) return now
        return now.map { p -> Profile(p.account, p.pin, p.guest, displayName(ctx, p.account)) }.also { known = it }
    }


    /** The account playing now (the library's active one), or null. Cheap. */
    fun active(ctx: Context): String? = MediaRepo.library(ctx)?.account

    /** Makes [id] the active profile; [cb] true when it is (every page then asks anew). */
    fun use(ctx: Context, id: String, cb: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val lib = MediaRepo.library(app) ?: return cb(false)
        if (lib.account == id) { ProfilePreferences.sync(app); return cb(true) }
        Bg.io.execute {
            val ok = try { lib.switchAccount(id) } catch (e: Exception) { Log.w(TAG, "switch: ${e.message}"); false }
            main.post {
                if (ok) { MediaRepo.accountChanged(); ProfilePreferences.sync(app) }
                cb(ok)
            }
        }
    }

    /** [pin] opens [id]'s profile (a profile without a PIN: any). */
    fun pinOk(ctx: Context, id: String, pin: String): Boolean {
        val want = pins(ctx).optString(id)
        return want.isEmpty() || want == hash(id, pin)
    }

    fun hasPin(ctx: Context, id: String): Boolean = pins(ctx).has(id)

    /** Sets [id]'s PIN (four digits) or removes it (null or empty). False for anything but four digits. */
    fun setPin(ctx: Context, id: String, pin: String?): Boolean {
        val p = pins(ctx)
        if (pin.isNullOrEmpty()) p.remove(id)
        else if (!PIN.matches(pin)) return false
        else p.put(id, hash(id, pin))
        Secrets.set(ctx, PINS, if (p.length() == 0) null else p.toString())
        return true
    }

    private fun pins(ctx: Context): JSONObject = try { JSONObject(Secrets.get(ctx, PINS).ifEmpty { "{}" }) } catch (e: Exception) { JSONObject() }

    private fun hash(id: String, pin: String) = Tls.sha256Hex("$id:$pin".toByteArray())

    val PIN = Regex("^[0-9]{4}$")
    private val SEPARATORS = Regex("[._\\-\\s]+")
    private val SPACES = Regex("\\s+")
    /** A name's longest length (the phone page's field). */
    const val NAME_MAX = 40
}
