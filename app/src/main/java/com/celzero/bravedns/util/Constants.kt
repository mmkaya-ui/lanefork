// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2020 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.util

import com.celzero.bravedns.BuildConfig
import java.util.concurrent.TimeUnit

class Constants {

    companion object {
        const val RETHINK_PACKAGE = BuildConfig.APPLICATION_ID

        // app type unknown
        const val UNKNOWN_APP = "Unknown"

        // invalid application uid
        const val INVALID_UID = -1

        // android primary user
        const val PRIMARY_USER = 0

        // missing uid, used when the uid is undermined. see ConnectionTracer#getUidQ()
        const val MISSING_UID = -2000

        // constants used as part of intent to load the viewpager's screen
        const val VIEW_PAGER_SCREEN_TO_LOAD = "view_pager_screen"

        // constants used as part of intent to load the search query
        const val SEARCH_QUERY = "search_query"

        // default custom http proxy port number
        const val HTTP_PROXY_PORT = 8118

        // default custom socks5 ip
        const val SOCKS_DEFAULT_IP = "127.0.0.1"

        // default custom socks5 port
        const val SOCKS_DEFAULT_PORT = 9050

        // constants to send type of proxy: for socks5
        const val SOCKS = "Socks5"

        // constants to send type of proxy: for http
        const val HTTP = "HTTP"

        // data-time format used as part of network log adapter
        const val DATE_FORMAT_PATTERN = "HH:mm:ss"

        // values of BuildConfig.FLAVOR_* (releaseChannel / releaseType)
        const val FLAVOR_PLAY = "play"
        const val FLAVOR_FDROID = "fdroid"
        const val FLAVOR_WEBSITE = "website"
        const val FLAVOR_TV = "tv"

        const val BUILD_TYPE_ALPHA = "alpha"

        // Various notification action constants used part of NotificationCompat.Action
        const val NOTIFICATION_ACTION = "NOTIFICATION_VALUE"
        const val NOTIF_ACTION_STOP_VPN = "RETHINK_STOP" // stop vpn service
        const val NOTIF_ACTION_PAUSE_VPN = "RETHINK_PAUSE" // pause vpn
        const val NOTIF_ACTION_RESUME_VPN = "RETHINK_RESUME" // resume vpn
        const val NOTIF_ACTION_DNS_VPN = "RETHINK_DNSONLY" // battery-saver dns-only
        const val NOTIF_ACTION_DNS_FIREWALL_VPN = "RETHINK_FULLMODE" // default dns+firewall
        const val NOTIF_ACTION_RULES_FAILURE = "RETHINK_RULES_RELOAD" // load rules failure
        const val NOTIF_ACTION_NEW_APP_ALLOW = "NEW_APP_ALLOW" // allow network access for new apps
        const val NOTIF_ACTION_NEW_APP_DENY = "NEW_APP_DENY" // deny network access for new apps
        const val NOTIF_ACTION_DB_CORRUPTED_CLEAR = "DB_CORRUPTED_CLEAR" // clear core tables and rebuild
        const val NOTIF_ACTION_DB_CORRUPTED_DISMISS = "DB_CORRUPTED_DISMISS" // dismiss db corruption notification
        const val NOTIF_ACTION_RETHINK_BLOCK_DISMISS = "RETHINK_BLOCK_DISMISS" // dismiss rethink block notification

        // various notification intent extra name/values used part of notification's pending-intent
        const val NOTIF_INTENT_EXTRA_USAGE_ACCESS_NAME =
            "USAGE_ACCESS" // the app may no longer see which app is in use
        const val NOTIF_INTENT_EXTRA_USAGE_ACCESS_VALUE =
            "USAGE_ACCESS_LOST"
        const val NOTIF_INTENT_EXTRA_NEW_APP_NAME = "NEW_APP" // new app install name
        const val NOTIF_INTENT_EXTRA_NEW_APP_VALUE =
            "NEW_APP_INSTALL_NOTIFY" // new app install value
        const val NOTIF_WG_PERMISSION_NAME = "WG_PERMISSION" // wireguard permission name
        const val NOTIF_WG_PERMISSION_VALUE = "WG_PERMISSION_NOTIFY" // wireguard permission
        const val NOTIF_INTENT_EXTRA_BOOTSTRAP_DNS_NAME = "BOOTSTRAP_DNS_UNREACHABLE"
        const val NOTIF_INTENT_EXTRA_BOOTSTRAP_DNS_VALUE = "BOOTSTRAP_DNS_UNREACHABLE_NOTIFY"

        const val NOTIF_ID_RETHINK_BLOCK = 0x411

        // new app install intent extra name for uid. see RefreshDatabase#makeNewAppVpnIntent()
        const val NOTIF_INTENT_EXTRA_APP_UID = "NEW_APP_UID"

        // DNS message type received by the DNS resolver
        const val NXDOMAIN = "NXDOMAIN"

        // minimum interval before checking if there is a change in active network
        // (metered/unmetered)
        val ACTIVE_NETWORK_CHECK_THRESHOLD_MS = TimeUnit.SECONDS.toMillis(60)

        // IPv4 uses 0.0.0.0 as an unspecified address
        const val UNSPECIFIED_IP_IPV4 = "0.0.0.0"

        // IPv6 uses :: as an unspecified address
        const val UNSPECIFIED_IP_IPV6 = "::"

        // special port number not assigned to any app
        const val UNSPECIFIED_PORT = 0

        // IPv6 loopback address
        const val LOOPBACK_IPV6 = "::1"

        // Invalid port number
        const val INVALID_PORT = -1

        // intent for settings->vpn screen
        const val ACTION_VPN_SETTINGS_INTENT = "android.net.vpn.SETTINGS"

        // default live data page size used by recycler views
        const val LIVEDATA_PAGE_SIZE = 30

        // To initiate / reset the timestamp in milliseconds
        const val INIT_TIME_MS = 0L

        // various time formats used in app
        const val TIME_FORMAT_1 = "HH:mm:ss"
        const val TIME_FORMAT_2 = "yy.MM (dd)"
        const val TIME_FORMAT_3 = "dd MMMM yyyy, HH:mm:ss"
        const val TIME_FORMAT_4 = "dd/MM/yy, HH:mm:ss"
        const val TIME_FORMAT_5 = "HH:mm:ss.SSS"

        // The UID used to be generic uid used to block IP addresses which are intended to
        // block for all the applications.
        const val UID_EVERYBODY = -1000

        // intent extra name for uid
        const val INTENT_UID = "UID"

        data class DefaultDnsServer(
            val id: Int,
            val name: String,
            val url: String,
            val type: String
        )

        const val QUAD9_NAME = "Quad9"
        const val QUAD9_DOH = "https://dns.quad9.net/dns-query"

        // all fallback dns servers should have the corresponding ip address in servers.xml
        // the index is stored nowhere; the url is, see PersistentState#defaultDnsUrl
        val DEFAULT_DNS_LIST =
            listOf(
                DefaultDnsServer(0, "System", "", "None"),
                DefaultDnsServer(1, QUAD9_NAME, QUAD9_DOH, "DoH"),
                DefaultDnsServer(2, "Google", "https://dns.google/dns-query", "DoH"),
                DefaultDnsServer(3, "Cloudflare", "https://cloudflare-dns.com/dns-query", "DoH")
            )

        // pcap folder name
        const val PCAP_FOLDER_NAME = "Rethink"

        // pcap file name
        const val PCAP_FILE_NAME_PART = "rethink_pcap_"

        // pcap file extension
        const val PCAP_FILE_EXTENSION = ".pcap"

        // max logs to retrieve from the database, used in the log fragment
        const val MAX_LOGS = 35000

        // wireguard folder name
        const val WIREGUARD_FOLDER_NAME = "wireguard"

        // constant used to identify empty package names in dns log and connection tracker
        const val EMPTY_PACKAGE_NAME = "empty_package_name"

        val ip4probes =
            listOf(
                "216.239.32.27", // google org
                "104.16.132.229", // cloudflare
            )


        val ip6probes =
            listOf(
                "2001:4860:4802:32::1b", // google org
                "2606:4700::6810:84e5", // cloudflare
            )

        // URLs to check IPv4 and IPv6 connectivity
        // a service to check IPv4 connectivity
        val urlV4probes = listOf("https://www.ietf.org#ipv4",
            "https://letsencrypt.org#ipv4")

        // a service to check IPv6 connectivity
        val urlV6probes = listOf("https://www.gnu.org#ipv6",
            " https://www.mozilla.org#ipv6")
    }
}
