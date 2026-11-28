package ch.pburkhalter.navitv.data

import android.content.ContextWrapper
import ch.pburkhalter.navitv.core.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class WeatherArtTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun sixteenIdsByDayAndNight() {
        assertEquals(16, WeatherArt.IDS.size)
        assertEquals("day-clear", WeatherArt.IDS.first())
        assertEquals("night-thunder", WeatherArt.IDS.last())
        assertEquals("night-partly-cloudy", WeatherArt.id(WeatherCondition.PARTLY_CLOUDY, night = true))
    }

    /**
     * The phone page matches file names through [WeatherArt.ALIASES] (its script: the name without extension, trimmed,
     * lower case): the ids themselves and the design packages' German names.
     */
    @Test fun fileNames() {
        val a = WeatherArt.ALIASES
        assertEquals("day-clear", a["tag-sonnig"])
        assertEquals("day-clear", a["tag-klar"])
        assertEquals("night-clear", a["nacht-klar"])
        assertEquals("night-clear", a["nacht-sonnig"])
        assertEquals("day-partly-cloudy", a["tag-teilbewoelkt"])
        assertEquals("night-sleet", a["nacht-schneeregen"])
        assertEquals("day-thunder", a["day-thunder"])
        assertNull(a["bern"])
        assertNull(a["tag-bewoelkt"])
        // Every alias names one of the 16 ids, and every id is reachable.
        assertTrue(a.values.all { it in WeatherArt.IDS })
        assertEquals(WeatherArt.IDS.toSet(), a.values.toSet())
    }

    /** Review 2026-11-28 (perf 9): the header says how large a picture is, without decoding it. */
    @Test fun sizeFromTheHeader() {
        fun bytes(vararg b: Int) = java.io.ByteArrayInputStream(ByteArray(b.size) { b[it].toByte() })
        // PNG: signature, IHDR length and type, width 4000, height 3000.
        assertEquals(4000 to 3000, WeatherArt.size(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13,
            0x49, 0x48, 0x44, 0x52, 0, 0, 0x0F, 0xA0, 0, 0, 0x0B, 0xB8)))
        // JPEG: SOI, an APP0 of 4 bytes, SOF0 with height 540 and width 960.
        assertEquals(960 to 540, WeatherArt.size(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 4, 1, 2, 0xFF, 0xC0, 0, 17, 8, 0x02, 0x1C, 0x03, 0xC0)))
        // A DHT (C4) is no frame header; the SOF2 after it is.
        assertEquals(1920 to 1080, WeatherArt.size(bytes(0xFF, 0xD8, 0xFF, 0xC4, 0, 3, 0, 0xFF, 0xC2, 0, 17, 8, 0x04, 0x38, 0x07, 0x80)))
        assertNull(WeatherArt.size(bytes(0xFF, 0xD8, 0xFF, 0xD9)))
        assertNull(WeatherArt.size(bytes(0x47, 0x49, 0x46, 0x38)))
    }

    /** A picture larger than 8000 px on a side is refused before anything is decoded. */
    @Test fun hugePicturesAreRefused() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52,
            0, 0, 0x4E, 0x21, 0, 0, 0x03, 0xE8.toByte())
        assertFalse(WeatherArt.save(ContextWrapper(null), "day-fog", upload(png)))
    }

    @Test fun picturesByTheirFirstBytes() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue(WeatherArt.isImage(jpeg, jpeg.size))
        assertTrue(WeatherArt.isImage(png, png.size))
        assertFalse(WeatherArt.isImage("<html>".toByteArray(), 6))
        assertFalse(WeatherArt.isImage(png, 4))
    }

    @Test fun ownPicturesReplaceTheirIdOnly() {
        val dir = tmp.newFolder("files")
        val ctx = object : ContextWrapper(null) {
            override fun getFilesDir() = dir
            override fun getApplicationContext() = this
        }
        assertEquals("asset:weather/day-rain.jpg", WeatherArt.url("day-rain"))
        assertFalse(WeatherArt.save(ctx, "day-rain", upload("not a picture".toByteArray())))
        assertTrue(WeatherArt.save(ctx, "day-rain", upload(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1))))
        val first = WeatherArt.url("day-rain")
        assertTrue(first, first.startsWith("file:" + File(dir, "weather/day-rain.jpg").path + "#"))
        assertTrue(File(dir, "weather/day-rain.jpg").isFile)
        assertEquals(setOf("day-rain"), WeatherArt.ownIds())
        assertEquals("asset:weather/night-rain.jpg", WeatherArt.url("night-rain"))
        // Replaced within the same second: another address (the cache must not keep the old picture).
        assertTrue(WeatherArt.save(ctx, "day-rain", upload(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 2))))
        assertNotEquals(first, WeatherArt.url("day-rain"))
        WeatherArt.remove(ctx)
        assertEquals("asset:weather/day-rain.jpg", WeatherArt.url("day-rain"))
        assertTrue(WeatherArt.ownIds().isEmpty())
    }

    @Test fun nightFromTheSun() {
        val zurich = TimeZone.getTimeZone("Europe/Zurich")
        fun at(month: Int, day: Int, h: Int) = Calendar.getInstance(zurich).apply { clear(); set(2026, month, day, h, 0) }
        assertFalse(Sun.isNight(at(Calendar.JUNE, 21, 12), 47.37, 8.54))
        assertTrue(Sun.isNight(at(Calendar.JUNE, 21, 23), 47.37, 8.54))
        // 17:00 in December is after sunset in Zurich, not in June.
        assertTrue(Sun.isNight(at(Calendar.DECEMBER, 21, 17), 47.37, 8.54))
        assertFalse(Sun.isNight(at(Calendar.JUNE, 21, 17), 47.37, 8.54))
        // Polar night and midnight sun (Tromsø).
        assertTrue(Sun.isNight(at(Calendar.DECEMBER, 21, 12), 69.65, 18.96))
        assertFalse(Sun.isNight(at(Calendar.JUNE, 21, 0), 69.65, 18.96))
        // Svalbard (the Tizen app's check): never night in June, also before the "rise" at noon − 12 h.
        val oslo = TimeZone.getTimeZone("Europe/Oslo")
        fun svalbard(month: Int, day: Int, h: Int, m: Int) = Calendar.getInstance(oslo).apply { clear(); set(2026, month, day, h, m) }
        assertFalse(Sun.isNight(svalbard(Calendar.JUNE, 21, 0, 30), 78.2, 15.6))
        assertTrue(Sun.isNight(svalbard(Calendar.DECEMBER, 21, 12, 0), 78.2, 15.6))
        // Solar noon before 12:00: the rise lies before midnight and is cut towards zero (a day of 1439 minutes).
        assertFalse(Sun.isNight(svalbard(Calendar.JUNE, 21, 23, 50), 78.2, 40.0))
        // A sunset after midnight (review 2026-11-28, structure 41): Reykjavik on 21 June sets at ≈ 00:03.
        val reykjavik = TimeZone.getTimeZone("Atlantic/Reykjavik")
        fun rvk(h: Int, m: Int) = Calendar.getInstance(reykjavik).apply { clear(); set(2026, Calendar.JUNE, 21, h, m) }
        assertFalse(Sun.isNight(rvk(0, 1), 64.15, -21.94))
        assertTrue(Sun.isNight(rvk(1, 30), 64.15, -21.94))
        assertFalse(Sun.isNight(rvk(12, 0), 64.15, -21.94))
    }

    private fun upload(bytes: ByteArray): File = tmp.newFile().apply { writeBytes(bytes) }
}
