package ch.pburkhalter.navitv.system

import android.os.Build
import android.system.Os
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.KernelVersion
import ch.pburkhalter.navitv.settings.Platform
import java.time.LocalDate
import java.time.ZoneId

/**
 * The system under Navi for Einstellungen → System (owner 2026-12-05: Android's version, the kernel's with its build
 * date): Android's from [Build] (memory), the kernel's from uname(2) (its release and version — `#1 SMP PREEMPT Fri Oct
 * 14 05:14:18 UTC 2022`, what `/proc/version` ends with; SELinux keeps that file from apps), asked once on [Bg.cpu] at
 * the start ([warm]); until then the kernel is `os.version` without a date.
 */
object SystemInfo {
    @Volatile private var kernel: KernelVersion? = null
    @Volatile private var read = false

    fun warm() {
        if (read) return
        read = true
        Bg.cpu.execute {
            kernel = try { Os.uname().let { KernelVersion.parse("Linux version ${it.release} ${it.version}") } } catch (e: Exception) { null }
        }
    }

    fun platform(): Platform {
        val k = kernel
        val release = k?.version ?: System.getProperty("os.version")?.takeIf { it.isNotBlank() }?.let { KernelVersion(it, null).version }
        return Platform(
            os = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            osBuilt = Build.TIME.takeIf { it > 0 },
            patch = try { Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotEmpty() }?.let { ms(LocalDate.parse(it)) } } catch (e: Exception) { null },
            kernel = release?.let { "Linux $it" },
            kernelBuilt = k?.built?.let(::ms),
        )
    }

    /** A date as written, at noon here (no time zone moves it to another day). */
    private fun ms(d: LocalDate): Long = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
