package ca.thedavisons.screensaver

import android.content.Context
import android.net.ConnectivityManager
import android.net.InetAddresses
import android.net.Network
import android.net.LinkProperties
import android.net.RouteInfo
import android.net.NetworkCapabilities
import android.os.Build
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal const val WIREGUARD_PACKAGE = "com.wireguard.android"

/** Verify the selected network again after the socket connects and before sending headers. */
internal class VideoPrepTransport(private val context: Context) {
    companion object {
        private val base = OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(4, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(22, TimeUnit.SECONDS).build()
    }

    fun client(url: HttpUrl): OkHttpClient {
        if (url.isHttps) return base
        if (url.scheme != "http") throw VideoPrepException("transport_unverified")
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: throw VideoPrepException("vpn_unavailable")
        // Owner-approved trust model: trust the VPN configured for this app by Android.
        // Its provider identity is not independently attested. Do not use the underlying network.
        if (Build.VERSION.SDK_INT < 29) throw VideoPrepException("vpn_unverified")
        val network = manager.activeNetwork ?: throw VideoPrepException("vpn_unavailable")
        if (!isActiveVpn(manager, network)) throw VideoPrepException("vpn_unavailable")
        val link = manager.getLinkProperties(network) ?: throw VideoPrepException("vpn_route")
        val numeric = runCatching { InetAddresses.parseNumericAddress(url.host) }.getOrNull()
        if (numeric != null && !hasVpnRoute(link, numeric)) throw VideoPrepException("vpn_route")

        fun checked(addresses: List<InetAddress>): List<InetAddress> {
            if (!isActiveVpn(manager, network)) throw VideoPrepException("vpn_unavailable")
            val current = manager.getLinkProperties(network) ?: throw VideoPrepException("vpn_route")
            return addresses.filter { address -> hasVpnRoute(current, address) }
                .takeIf { it.isNotEmpty() } ?: throw VideoPrepException("vpn_route")
        }

        return base.newBuilder().proxy(Proxy.NO_PROXY).socketFactory(network.socketFactory)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname != url.host || !isActiveVpn(manager, network)) throw VideoPrepException("vpn_unavailable")
                    if (numeric != null) return checked(listOf(numeric))
                    val current = manager.getLinkProperties(network) ?: throw VideoPrepException("vpn_route")
                    if (current.dnsServers.isEmpty() || checked(current.dnsServers).size != current.dnsServers.size) {
                        throw VideoPrepException("vpn_dns")
                    }
                    return checked(network.getAllByName(hostname).toList())
                }
            })
            .addNetworkInterceptor { chain ->
                val requestUrl = chain.request().url
                if (requestUrl.host != url.host || requestUrl.port != url.port || requestUrl.scheme != url.scheme)
                    throw VideoPrepException("vpn_route")
                val socket = chain.connection()?.socket() ?: throw VideoPrepException("vpn_route")
                val address = socket.inetAddress ?: throw VideoPrepException("vpn_route")
                checked(listOf(address))
                val current = manager.getLinkProperties(network) ?: throw VideoPrepException("vpn_route")
                if (!current.linkAddresses.any { it.address == socket.localAddress } || !isActiveVpn(manager, network))
                    throw VideoPrepException("vpn_route")
                chain.proceed(chain.request())
            }.build()
    }

    private fun isActiveVpn(manager: ConnectivityManager, network: Network): Boolean =
        ownerTrustedVpn(manager.activeNetwork == network,
            manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)

    private fun hasVpnRoute(link: LinkProperties, address: InetAddress): Boolean {
        val iface = link.interfaceName ?: return false
        // A more-specific exclusion must not be hidden by a broad matching route.
        val candidates = link.routes.filter { it.matches(address) }.map { route ->
            VpnRouteMatch(route.destination.prefixLength, route.`interface` == iface,
                Build.VERSION.SDK_INT < 33 || route.type == RouteInfo.RTN_UNICAST)
        }
        return usableVpnRoute(candidates)
    }
}

internal fun ownerTrustedVpn(activeForApp: Boolean, vpnTransport: Boolean): Boolean =
    activeForApp && vpnTransport

internal data class VpnRouteMatch(val prefixLength: Int, val onVpnInterface: Boolean, val unicast: Boolean)

internal fun usableVpnRoute(matches: List<VpnRouteMatch>): Boolean {
    val longest = matches.maxOfOrNull { it.prefixLength } ?: return false
    return matches.filter { it.prefixLength == longest }.all { it.onVpnInterface && it.unicast }
}
