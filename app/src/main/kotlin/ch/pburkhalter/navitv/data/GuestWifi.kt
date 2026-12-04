package ch.pburkhalter.navitv.data

/**
 * The guests' Wi-Fi as a QR code (owner 2026-11-29, Musik's „Gäste“, draft D): the network's name in the config
 * (`guests.ssid`), its password a secret ([SECRET]) that the TV shows only inside the code and as dots. The text is
 * the format phone cameras join from (`WIFI:T:WPA;S:<name>;P:<password>;;`, without a password `T:nopass`). No Android
 * classes (JVM-tested).
 */
object GuestWifi {
    const val SECRET = "guests.wifi"
    /** What a Wi-Fi name and a WPA password may be (IEEE 802.11: 32 bytes; WPA: 8–63 characters). */
    const val SSID_MAX = 32
    const val PASSWORD_MIN = 8
    const val PASSWORD_MAX = 63

    /** A newly entered password takes precedence over the form's open-network checkbox. */
    fun passwordForSave(entered: String, open: Boolean, stored: () -> String): String =
        when {
            entered.isNotEmpty() -> entered
            open -> ""
            else -> stored()
        }

    /** The QR code's text for [ssid] and [password] ("" = an open network); null without a name. */
    fun qrText(ssid: String, password: String): String? {
        if (ssid.isEmpty()) return null
        val sec = if (password.isEmpty()) "T:nopass;" else "T:WPA;"
        return "WIFI:" + sec + "S:" + escape(ssid) + ";" + (if (password.isEmpty()) "" else "P:" + escape(password) + ";") + ";"
    }

    /** Why [ssid] / [password] cannot be stored, or null (the phone page's form). */
    fun problem(ssid: String, password: String): String? = when {
        ssid.isEmpty() -> "ssid"
        ssid.toByteArray(Charsets.UTF_8).size > SSID_MAX || ssid.any { it.isISOControl() } -> "ssid"
        password.isNotEmpty() && (password.length < PASSWORD_MIN || password.length > PASSWORD_MAX || password.any { it.isISOControl() }) -> "password"
        else -> null
    }

    /** The format's special characters behind a backslash: \ ; , : " */
    private fun escape(s: String): String {
        val b = StringBuilder(s.length + 4)
        for (c in s) { if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') b.append('\\'); b.append(c) }
        return b.toString()
    }
}
