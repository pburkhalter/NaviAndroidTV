package ch.pburkhalter.navitv.core

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * UI texts in several languages, the same format as the Tizen app (NaviTizenTV): one flat JSON object per
 * language (key → text). Keys are lowercase and dot-separated by area (`watch.title`, `wizard.menu_key.title`),
 * placeholders are positional (`{0}`, `{1}`), plural-ish cases get their own keys.
 *
 * Bundles live in assets: the app's `i18n/<lang>.json` and one folder per module, `i18n/<module>/<lang>.json`
 * (`core`, and each plugin under its id; library assets are merged into the APK). Adding a language is adding files.
 *
 * [init] loads the language once: the override (config `ui.language`, "" = automatic), else the system language if a
 * bundle exists, else English. A missing key falls back to English (read only when first needed), then to the key.
 */
object I18n {
    const val FALLBACK = "en"
    private const val TAG = "NaviI18n"
    private const val DIR = "i18n"

    @Volatile private var texts: Map<String, String> = emptyMap()
    @Volatile private var fallback: Map<String, String>? = null
    private val missing = HashSet<String>()
    private val names = HashMap<String, String>()
    private var assets: AssetManager? = null
    private var modules: List<String> = emptyList()
    @Volatile private var loaded = false

    /** The language the texts were loaded in ("en", "de" …). */
    @Volatile var language: String = FALLBACK
        private set

    /** Available languages (the `i18n/<lang>.json` files of the app), sorted. */
    @Volatile var languages: List<String> = listOf(FALLBACK)
        private set

    /** Locale of [language], for number and date formatting. */
    val locale: Locale get() = Locale.forLanguageTag(language)

    /**
     * Loads the texts for [override] ("" = the system language), once per process: every entry point (activity,
     * service) may call it, later calls are free. A changed override applies at the next start, so all texts on
     * screen stay in one language (Settings → Language restarts Navi).
     */
    @Synchronized
    fun init(context: Context, override: String = "") {
        if (loaded) return
        val t0 = SystemClock.elapsedRealtimeNanos()
        val am = context.applicationContext?.assets ?: context.assets
        assets = am
        val entries = try { am.list(DIR).orEmpty().toList() } catch (e: Exception) { Log.w(TAG, "no bundles: ${e.message}"); emptyList() }
        languages = entries.filter { it.endsWith(".json") }.map { it.removeSuffix(".json") }.sorted().ifEmpty { listOf(FALLBACK) }
        modules = entries.filter { !it.endsWith(".json") }.sorted()
        val system = systemLanguage()
        val lang = resolve(override)
        texts = read(am, lang)
        fallback = if (lang == FALLBACK) texts else null
        language = lang
        loaded = true
        synchronized(missing) { missing.clear() }
        Log.i(TAG, "$lang (setting '$override', system '$system', available ${languages.joinToString(",")}): " +
            "${texts.size} texts in ${(SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000} ms")
    }

    /** The text for [key]: current language, English, or the key itself (logged once). */
    fun get(key: String): String {
        texts[key]?.let { return it }
        english()[key]?.let { return it }
        synchronized(missing) { if (missing.add(key)) Log.w(TAG, "missing text '$key' ($language)") }
        return key
    }

    /**
     * Reads the other bundles' own names ([nameOf]: a whole bundle is parsed for one text) on a worker, so the language
     * choice in the settings never reads a bundle on the main thread.
     */
    fun warmNames() { Bg.cpu.execute { languages.forEach { nameOf(it) } } }

    /** A language's own name ("English", "Deutsch") from its bundle's `language.name`; the code if it has none. */
    fun nameOf(lang: String): String {
        if (lang == language) texts["language.name"]?.let { return it }
        synchronized(names) {
            names[lang]?.let { return it }
            val am = assets
            val n = (if (am == null) null else readFile(am, "$DIR/$lang.json")?.optString("language.name")?.ifEmpty { null }) ?: lang
            names[lang] = n
            return n
        }
    }

    /** [ms] as a date in the current language (pattern `format.date` of the core bundle). */
    fun date(ms: Long): String = try {
        SimpleDateFormat(get("format.date"), locale).format(Date(ms))
    } catch (e: IllegalArgumentException) {
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(ms))
    }

    /** The language a setting ("" = automatic) stands for: an available bundle, else English. */
    fun resolve(setting: String): String = match(setting) ?: match(systemLanguage()) ?: FALLBACK

    /** "de_DE", "de-CH", "DE" → "de" if `i18n/de.json` exists (a regional file such as "pt-br" first). */
    private fun match(code: String?): String? {
        if (code.isNullOrEmpty()) return null
        val c = code.substringBefore('.').substringBefore('@').replace('_', '-').lowercase(Locale.ROOT)
        if (c in languages) return c
        return c.substringBefore('-').takeIf { it in languages }
    }

    /** The system's language (not an app override), e.g. "de-CH". */
    private fun systemLanguage(): String = try {
        Resources.getSystem().configuration.locales[0].toLanguageTag()
    } catch (e: Exception) { Locale.getDefault().toLanguageTag() }

    @Synchronized
    private fun english(): Map<String, String> {
        fallback?.let { return it }
        val am = assets ?: return emptyMap()
        return read(am, FALLBACK).also { fallback = it }
    }

    /** The app bundle of [lang] merged with every module bundle of that language. */
    private fun read(am: AssetManager, lang: String): Map<String, String> {
        val out = HashMap<String, String>(512)
        for (path in listOf("$DIR/$lang.json") + modules.map { "$DIR/$it/$lang.json" }) {
            val o = readFile(am, path) ?: continue
            for (k in o.keys()) o.opt(k)?.let { v -> if (v is String) out[k] = v }
        }
        return out
    }

    private fun readFile(am: AssetManager, path: String): JSONObject? = try {
        am.open(path).use { JSONObject(it.bufferedReader().readText()) }
    } catch (e: java.io.FileNotFoundException) {
        null
    } catch (e: Exception) {
        Log.w(TAG, "$path: ${e.message}")
        null
    }
}

/**
 * The localized text for [key] with `{0}`, `{1}` … replaced by [args]. Plain replacement, no String.format: a brace
 * that is not a valid placeholder stays as it is and never throws.
 */
fun t(key: String, vararg args: Any?): String {
    val s = I18n.get(key)
    if (args.isEmpty() || s.indexOf('{') < 0) return s
    val sb = StringBuilder(s.length + 16)
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        if (ch == '{') {
            var j = i + 1
            var n = 0
            while (j < s.length && j - i < 4 && s[j] in '0'..'9') n = n * 10 + (s[j++] - '0')
            if (j > i + 1 && j < s.length && s[j] == '}' && n < args.size) {
                sb.append(args[n]?.toString() ?: "")
                i = j + 1
                continue
            }
        }
        sb.append(ch)
        i++
    }
    return sb.toString()
}
