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
 * library keeps one login per account: [ch.pburkhalter.navitv.core.MediaLibrary.accounts]). Navi adds a local PIN per
 * profile (set on the phone page; secret `profiles.pins`: {account: SHA-256 of "<account>:<pin>"}), the guest
 * (`profiles.guest`, shown as „Gast“) and whether to ask at a cold start and after standby (`profiles.ask`).
 * Switching drops every cached answer of the library ([MediaRepo.accountChanged]); Spotify, Zuhause and the consoles
 * stay shared. The library's calls run on [Bg.io]; callbacks on the main thread.
 */
object Profiles {
    /** A profile: its account, whether it has a PIN, whether it is the guest. */
    class Profile(val account: LibraryAccount, val pin: Boolean, val guest: Boolean) {
        val id: String get() = account.id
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
        val all = lib.accounts().map { Profile(it, pins.has(it.id), it.id == guest) }
        return (all.filter { !it.guest } + all.filter { it.guest }).also { known = it }
    }

    /** The account playing now (the library's active one), or null. Cheap. */
    fun active(ctx: Context): String? = MediaRepo.library(ctx)?.account

    /** The profiles to ask for: two or more. */
    fun several(): Boolean = known.size >= 2

    /** Makes [id] the active profile; [cb] true when it is (every page then asks anew). */
    fun use(ctx: Context, id: String, cb: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        val lib = MediaRepo.library(app) ?: return cb(false)
        if (lib.account == id) return cb(true)
        Bg.io.execute {
            val ok = try { lib.switchAccount(id) } catch (e: Exception) { Log.w(TAG, "switch: ${e.message}"); false }
            main.post {
                if (ok) MediaRepo.accountChanged()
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
}
