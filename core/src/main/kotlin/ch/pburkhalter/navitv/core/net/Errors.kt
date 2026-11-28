package ch.pburkhalter.navitv.core.net

import ch.pburkhalter.navitv.core.t
import org.json.JSONException
import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * What went wrong, worded for the person in front of the TV (UI language): a network failure in plain words instead
 * of the platform's English ("failed to connect to /10.0.0.5 (port 8096) … ECONNREFUSED"), a service's error status by
 * its meaning. Navi's own errors already carry a UI text (`IOException(t(…))`, a plugin's [AuthExpired]) and keep it.
 * The exception itself is unchanged: logs and the API keep its technical message.
 */
object Errors {
    fun text(e: Throwable): String = when (e) {
        is Http.Unauthorized -> t("net.login_refused")
        is Http.StatusError -> if (e.code >= 500) t("net.server_error", e.code) else t("net.refused", e.code)
        is UnknownHostException -> t("net.unknown_host")
        is SocketTimeoutException -> t("net.timeout")
        is ConnectException, is NoRouteToHostException, is PortUnreachableException -> t("net.unreachable")
        is SSLException -> t("net.secure")
        is SocketException, is EOFException -> t("net.dropped")
        is JSONException -> t("net.bad_answer")
        else -> e.message?.takeIf { it.isNotBlank() } ?: t("common.error")
    }

    /**
     * The server gave no answer at all (an unknown name, a timeout, refused, no route), as when it is in another
     * network; an answer it gave (a status, a TLS or protocol failure) is not this.
     */
    fun unreachable(e: Throwable): Boolean =
        e is UnknownHostException || e is SocketTimeoutException || e is ConnectException || e is NoRouteToHostException ||
            e is PortUnreachableException
}
