package dev.tidebox.app.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.os.Build
import android.provider.Settings
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Whether Android lets Tidebox reach a server on the phone's own network.
 *
 * Android 17 blocks connections to the devices on the same Wi-Fi unless the
 * user grants ACCESS_LOCAL_NETWORK ("Nearby devices"). A blocked connection
 * is not refused, it times out, as if the server were off. The rest of the
 * internet is not affected, so the permission is asked only of people whose
 * server is on the network the phone is connected to.
 */
object LocalNetwork {
    @SuppressLint("InlinedApi") // Only a name: it is asked for from Android 17 on.
    const val PERMISSION = Manifest.permission.ACCESS_LOCAL_NETWORK
    private const val PREFS = "local_network"
    private const val KEY_DECLINED = "declined"
    private const val LOOKUP_MS = 3_000L

    /** Private addresses, the only IPv4 ones that Android calls local. */
    private val PRIVATE_IPV4 = listOf(
        "10.0.0.0" to 8, "172.16.0.0" to 12, "192.168.0.0" to 16, "169.254.0.0" to 16, "100.64.0.0" to 10,
    )

    /** A name lookup cannot be interrupted: here it ends by itself when nobody waits for it any more. */
    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.CINNAMON_BUN)
    private fun isMissing(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED

    /** True when the server at [url] is on the phone's network and Android keeps the app off it. */
    suspend fun isMissingFor(context: Context, url: String): Boolean {
        if (!isMissing(context)) return false
        val host = url.toUri().host ?: return false
        val answer = lookups.async { blocks(context, host) }
        return withTimeoutOrNull(LOOKUP_MS) { answer.await() } ?: false
    }

    /** As [isMissingFor], for a thread that may wait for the network. */
    @WorkerThread
    fun blocks(context: Context, host: String): Boolean =
        isMissing(context) && isOnThisNetwork(context, host.trim('[', ']'))

    /** The user said no: the app does not ask by itself again, the settings still offer it. */
    fun isDeclined(context: Context): Boolean = prefs(context).getBoolean(KEY_DECLINED, false)
    fun setDeclined(context: Context) = prefs(context).edit { putBoolean(KEY_DECLINED, true) }

    /** The app's page in the system settings, where a refused permission can still be allowed. */
    fun openAppSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /**
     * The rule of Android (ConnectivityService.getEffectiveLocalPrefixes): an
     * address is local when it is in the subnet of one of the phone's own
     * addresses on the network that carries it, which may also be a VPN.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun isOnThisNetwork(context: Context, host: String): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        // The VPN, when there is one and it applies to this app.
        val active = connectivity.activeNetwork ?: return false
        val activeLink = connectivity.getLinkProperties(active) ?: return false
        val throughVpn = connectivity.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        @Suppress("DEPRECATION") // The only list of the networks under a VPN.
        val lans = connectivity.allNetworks.filter { network ->
            val capabilities = connectivity.getNetworkCapabilities(network)
            capabilities != null && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }.mapNotNull { connectivity.getLinkProperties(it) }

        // Names of the local network, found by asking the devices on it.
        if (host.endsWith(".local", ignoreCase = true)) return lans.isNotEmpty()

        val addresses = try {
            InetAddress.getAllByName(host)
        } catch (_: IOException) {
            return false
        }
        return addresses.any { address ->
            when {
                !throughVpn -> activeLink.isLocal(address)
                activeLink.carries(address) -> activeLink.isLocal(address)
                else -> lans.any { it.isLocal(address) }
            }
        }
    }

    /** Whether a VPN takes [address], rather than leaving it to the network below. */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun LinkProperties.carries(address: InetAddress): Boolean {
        val route = routes.filter { it.matches(address) }.maxByOrNull { it.destination.prefixLength }
        return route != null && route.type != RouteInfo.RTN_THROW
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun LinkProperties.isLocal(address: InetAddress): Boolean =
        httpProxy == null &&
            (address is Inet6Address || PRIVATE_IPV4.any { (start, length) -> IpPrefix(InetAddress.getByName(start), length).contains(address) }) &&
            linkAddresses.any { own -> own.prefixLength > 0 && IpPrefix(own.address, own.prefixLength).contains(address) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** A connection that Android did not let out (see [LocalNetwork]), not a server that is off. */
class LocalNetworkException(cause: IOException) : IOException("Android blocks the local network for this app", cause)

/** Tells the connections that Android blocks from the ones that just fail, where they fail. */
class LocalNetworkGuard(private val context: Context) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        try {
            chain.proceed(chain.request())
        } catch (e: IOException) {
            val noAnswer = e is SocketTimeoutException || e is ConnectException || e is UnknownHostException
            throw if (noAnswer && LocalNetwork.blocks(context, chain.request().url.host)) LocalNetworkException(e) else e
        }
}
