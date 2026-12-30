// Changed for Lanefork in 2026, see NOTICE.
package com.celzero.bravedns.net.manager

import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_VPN
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Protocol
import com.celzero.bravedns.util.Utilities.isUnspecifiedIp
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import inet.ipaddr.IPAddressString
import java.net.InetSocketAddress
import java.time.Duration

class ConnectionTracer(ctx: Context) {

    companion object {
        private const val REMEMBER_SEC: Long = 300
        private const val REMEMBER_MAX: Long = 1000
        private const val DNS_PORT = 53
        // several apps talk to the same address: then it says nothing about whose connection it is
        private const val SEVERAL = Constants.INVALID_UID
    }

    private val cm: ConnectivityManager = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    // protocol, address and port of the other side, and the app that talks to it
    private val owners: Cache<String, Int> = CacheBuilder.newBuilder()
        .maximumSize(REMEMBER_MAX)
        .expireAfterWrite(Duration.ofSeconds(REMEMBER_SEC))
        .build()

    /**
     * The app a connection belongs to. When android does not know, as for one that was closed at
     * once, it is the app that was seen with the same address, but only if there was no other: the
     * rules of the wrong app are worse than those for an unknown one.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun getUidQ(protocol: Int, srcIp: String, srcPort: Int, dstIp: String, dstPort: Int): Int {
        // android does not tell for the others, pings included
        if (protocol != Protocol.TCP.protocolType && protocol != Protocol.UDP.protocolType) return Constants.INVALID_UID

        val key = "$protocol|$dstIp|$dstPort"
        val uid = ask(protocol, srcIp, srcPort, dstIp, dstPort)
        if (uid != Constants.INVALID_UID) {
            // every app asks the name server
            if (dstPort != DNS_PORT) owners.asMap().merge(key, uid) { old, new -> if (old == new) old else SEVERAL }
            return uid
        }
        if (protocol == Protocol.UDP.protocolType && !isUnspecifiedIp(dstIp)) {
            // a socket that sends without having connected is only known by its own side
            val any = if (IPAddressString(dstIp).isIPv6) Constants.UNSPECIFIED_IP_IPV6 else Constants.UNSPECIFIED_IP_IPV4
            for (ip in listOf(dstIp, any)) {
                val owner = ask(protocol, srcIp, srcPort, ip, 0)
                if (owner != Constants.INVALID_UID) return owner
            }
        }
        return owners.getIfPresent(key) ?: Constants.INVALID_UID
    }

    // must be called from an io thread, see issue#853
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun ask(protocol: Int, srcIp: String, srcPort: Int, dstIp: String, dstPort: Int): Int =
        try {
            cm.getConnectionOwnerUid(protocol, address(srcIp, srcPort), address(dstIp, dstPort))
        } catch (e: Exception) {
            Logger.w(LOG_TAG_VPN, "cannot tell whose connection it is: ${e.message}")
            Constants.INVALID_UID
        }

    private fun address(ip: String, port: Int) = if (ip.isEmpty()) InetSocketAddress(port) else InetSocketAddress(ip, port)
}
