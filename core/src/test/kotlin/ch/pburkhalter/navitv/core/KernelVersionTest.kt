package ch.pburkhalter.navitv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** `/proc/version` as kernels write it: the release and the build date for Einstellungen → System. */
class KernelVersionTest {
    @Test fun aospEmulator() {
        val k = KernelVersion.parse(
            "Linux version 5.10.136-android12-9-00005-gf9a66cbe7091-ab9177899 (build-user@build-host) (Android (7284624, " +
                "based on r416183b) clang version 12.0.5 (https://android.googlesource.com/toolchain/llvm-project " +
                "c935d99d7cf2016289302412d708641d52d2f7ee), LLD 12.0.5 (/buildbot/src/android/llvm-toolchain/out/llvm-project/lld " +
                "c935d99d7cf2016289302412d708641d52d2f7ee)) #1 SMP PREEMPT Fri Oct 14 05:14:18 UTC 2022\n"
        )!!
        assertEquals("5.10.136-android12-9-00005-gf9a66cbe7091-ab9177899", k.release)
        assertEquals("5.10.136", k.version)
        assertEquals(LocalDate.of(2022, 10, 14), k.built)
    }

    /** Android's apps may not read the file: the line from uname(2)'s release and version. */
    @Test fun fromUname() {
        val k = KernelVersion.parse("Linux version 5.10.136-android12-9-00005-gf9a66cbe7091-ab9177899 #1 SMP PREEMPT Fri Oct 14 05:14:18 UTC 2022")!!
        assertEquals("5.10.136", k.version)
        assertEquals(LocalDate.of(2022, 10, 14), k.built)
    }

    @Test fun googleTvStyle() {
        val k = KernelVersion.parse(
            "Linux version 4.9.269-g1e6b4e1c (android-build@abfarm-release-2004-0031) (Android (6443078 based on r383902) " +
                "clang version 11.0.1 (https://android.googlesource.com/toolchain/llvm-project b397f81060ce), LLD 11.0.1) " +
                "#1 SMP PREEMPT Tue Jun 6 03:01:50 UTC 2023"
        )!!
        assertEquals("4.9.269", k.version)
        assertEquals(LocalDate.of(2023, 6, 6), k.built)
    }

    /** A vendor's own time zone, and a compiler with a date of its own (20161124) before the stamp. */
    @Test fun samsungLike() {
        val k = KernelVersion.parse(
            "Linux version 4.1.10 (abuild@builder) (gcc version 6.2.1 20161124 (Tizen/Linaro GCC 6.2-2018.08) ) " +
                "#1 SMP PREEMPT Wed Jan 16 21:18:26 KST 2019"
        )!!
        assertEquals("4.1.10", k.release)
        assertEquals("4.1.10", k.version)
        assertEquals(LocalDate.of(2019, 1, 16), k.built)
    }

    @Test fun numericZoneAndDynamicPreempt() {
        val k = KernelVersion.parse("Linux version 6.6.30+ (builder@host) (gcc 13.2.0) #2 SMP PREEMPT_DYNAMIC Mon Sep 9 10:00:00 +0200 2024")!!
        assertEquals("6.6.30", k.version)
        assertEquals(LocalDate.of(2024, 9, 9), k.built)
    }

    @Test fun debianDate() {
        val k = KernelVersion.parse(
            "Linux version 6.1.0-13-amd64 (debian-kernel@lists.debian.org) (gcc-12 (Debian 12.2.0-14) 12.2.0, GNU ld " +
                "(GNU Binutils for Debian) 2.40) #1 SMP PREEMPT_DYNAMIC Debian 6.1.55-1 (2023-09-29)"
        )!!
        assertEquals("6.1.0", k.version)
        assertEquals(LocalDate.of(2023, 9, 29), k.built)
    }

    @Test fun noDate() {
        val k = KernelVersion.parse("Linux version 4.4.0 (user@host) (gcc version 4.9) #3 SMP PREEMPT")!!
        assertEquals("4.4.0", k.release)
        assertNull(k.built)
        assertNull(KernelVersion.parse("Linux version 4.4.0 (user@host) (gcc version 4.9 Fri Oct 14 05:14:18 UTC 2022)")!!.built)
    }

    @Test fun notAKernelLine() {
        assertNull(KernelVersion.parse(""))
        assertNull(KernelVersion.parse("Darwin Kernel Version 23.0.0"))
    }
}
