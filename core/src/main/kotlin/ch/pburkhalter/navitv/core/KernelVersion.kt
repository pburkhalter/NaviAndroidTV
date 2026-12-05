package ch.pburkhalter.navitv.core

import java.time.LocalDate

/**
 * The kernel's release and build date (Einstellungen → System, owner 2026-12-05), read from Linux's `/proc/version`:
 * `Linux version 5.10.66-android12-9 (build-user@build-host) (clang …) #1 SMP PREEMPT Fri Nov 12 11:36:25 UTC 2021`.
 * The release is the word after „Linux version“; the date is the build stamp after `#<n>` and its flags (SMP, PREEMPT,
 * PREEMPT_DYNAMIC …), taken as written (its own time zone, no conversion). [built] null: no stamp that reads as a date.
 * Pure text, no I/O: the caller reads the file on a worker, or builds the line from uname(2)'s release and version where
 * the file is closed to apps (Android's SELinux).
 */
class KernelVersion(val release: String, val built: LocalDate?) {
    /** The release's version numbers alone („5.10.136“ of `5.10.136-android12-9-…`): what a settings row has room for. */
    val version: String get() = NUMBERS.find(release)?.value ?: release

    companion object {
        private val NUMBERS = Regex("""^\d+(?:\.\d+)+""")
        private val RELEASE = Regex("""Linux version (\S+)""")
        private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        /** `Fri Nov 12 11:36:25 UTC 2021`, `Wed Jan 16 21:18:26 KST 2019`, `Mon Oct 9 10:00:00 +0200 2023` (zone optional). */
        private val STAMP = Regex(
            """\b(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\s+(\d{1,2})\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s+[A-Za-z][A-Za-z0-9+-]{0,7}|\s+[+-]\d{4})?\s+(\d{4})\b""",
            RegexOption.IGNORE_CASE,
        )
        /** Debian's kind: `#1 SMP PREEMPT_DYNAMIC Debian 6.1.55-1 (2023-09-29)`. */
        private val ISO = Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")
        private val BUILD_NUMBER = Regex("""#\d+""")

        /** [text] from `/proc/version`; null when it names no release. */
        fun parse(text: String): KernelVersion? {
            val release = RELEASE.find(text)?.groupValues?.get(1) ?: return null
            // The stamp follows the build number: search from the last "#<n>" on (a compiler's own date stays out).
            val from = BUILD_NUMBER.findAll(text).lastOrNull()?.range?.first ?: return KernelVersion(release, null)
            val built = STAMP.findAll(text, from).lastOrNull()?.let { m ->
                date(m.groupValues[3], MONTHS.indexOf(m.groupValues[1].lowercase()) + 1, m.groupValues[2])
            } ?: ISO.findAll(text, from).lastOrNull()?.let { m ->
                date(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3])
            }
            return KernelVersion(release, built)
        }

        private fun date(year: String, month: Int, day: String): LocalDate? =
            try { LocalDate.of(year.toInt(), month, day.toInt()) } catch (e: java.time.DateTimeException) { null }
    }
}
