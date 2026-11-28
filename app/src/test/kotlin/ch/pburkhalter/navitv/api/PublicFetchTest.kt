package ch.pburkhalter.navitv.api

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress

class PublicFetchTest {
    private fun public(ip: String) = PublicFetch.isPublic(InetAddress.getByName(ip))

    /** C16: no address of the home network, the box or a carrier NAT, in IPv4 and IPv6. */
    @Test fun privateAddressesAreRefused() {
        for (ip in listOf("127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.50", "169.254.1.1", "0.0.0.0",
            "0.1.2.3", "100.64.0.1", "100.127.255.255", "255.255.255.255", "224.0.0.1",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "fec0::1", "ff02::1", "::ffff:192.168.1.50", "::ffff:127.0.0.1",
            // An IPv4 address of the home network inside IPv6 (NAT64, 6to4).
            "64:ff9b::c0a8:000a", "64:ff9b::7f00:1", "2002:c0a8:000a::1", "2002:0a00:0001::")) {
            assertFalse(ip, public(ip))
        }
    }

    @Test fun publicAddressesPass() {
        for (ip in listOf("1.1.1.1", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.32.0.1", "193.5.0.1", "2001:4860:4860::8888", "2a00:1450::1",
            "64:ff9b::808:808", "2002:0808:0808::1")) {
            assertTrue(ip, public(ip))
        }
    }

    @Test fun chunkedBodies() {
        val body = "4\r\nWiki\r\n6;ext=1\r\npedia \r\nE\r\nin \r\n\r\nchunks.\r\n0\r\nTrailer: x\r\n\r\n"
        assertArrayEquals("Wikipedia in \r\n\r\nchunks.".toByteArray(), PublicFetch.chunked(ByteArrayInputStream(body.toByteArray()), 1000))
        try { PublicFetch.chunked(ByteArrayInputStream(body.toByteArray()), 10); fail() } catch (e: PublicFetch.TooLarge) {}
        try { PublicFetch.chunked(ByteArrayInputStream("zz\r\n".toByteArray()), 10); fail() } catch (e: java.io.IOException) {}
    }

    /** R2C-2: a chunk size near Int.MAX_VALUE after a first chunk must not overflow past the cap (and allocate 2 GB). */
    @Test fun hugeChunkSizesAreTooLarge() {
        for (body in listOf("1\r\nx\r\n7fffffff\r\n", "7fffffff\r\n", "1\r\nx\r\nffffffffffff\r\n")) {
            try { PublicFetch.chunked(ByteArrayInputStream(body.toByteArray()), 1000); fail(body) } catch (e: PublicFetch.TooLarge) {}
        }
        // Beyond Long: a malformed size, not a crash.
        try { PublicFetch.chunked(ByteArrayInputStream("1ffffffffffffffff\r\n".toByteArray()), 1000); fail() } catch (e: java.io.IOException) {}
    }
}
