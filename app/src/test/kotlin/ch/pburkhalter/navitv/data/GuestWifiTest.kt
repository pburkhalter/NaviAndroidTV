package ch.pburkhalter.navitv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestWifiTest {
    @Test fun theFormatPhonesJoinFrom() {
        assertEquals("WIFI:T:WPA;S:Zuhause-Gäste;P:sonnenschein;;", GuestWifi.qrText("Zuhause-Gäste", "sonnenschein"))
        assertEquals("WIFI:T:nopass;S:Cafe;;", GuestWifi.qrText("Cafe", ""))
        assertNull(GuestWifi.qrText("", "whatever1"))
    }

    @Test fun specialCharactersAreEscaped() {
        // Each of ; , : \ " behind a backslash.
        assertEquals("WIFI:T:WPA;S:a\\;b\\,c;P:p\\:w\\\\d\\\"x1;;", GuestWifi.qrText("a;b,c", "p:w\\d\"x1"))
    }

    @Test fun whatMayBeStored() {
        assertNull(GuestWifi.problem("Netz", "12345678"))
        assertNull(GuestWifi.problem("Netz", ""))
        assertEquals("ssid", GuestWifi.problem("", "12345678"))
        assertEquals("ssid", GuestWifi.problem("x".repeat(33), "12345678"))
        assertEquals("password", GuestWifi.problem("Netz", "kurz"))
        assertEquals("password", GuestWifi.problem("Netz", "x".repeat(64)))
    }
    @Test fun passwordSaveCanSwitchAnOpenNetworkToProtected() {
        assertEquals("new-password", GuestWifi.passwordForSave("new-password", open = true) { error("unused") })
        assertEquals("new-password", GuestWifi.passwordForSave("new-password", open = false) { error("unused") })
        assertEquals("", GuestWifi.passwordForSave("", open = true) { error("unused") })
        assertEquals("old-password", GuestWifi.passwordForSave("", open = false) { "old-password" })
    }
}
