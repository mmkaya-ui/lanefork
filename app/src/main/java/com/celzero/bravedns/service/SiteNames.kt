/*
 * Copyright 2026 mmkaya-ui
 * Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
 * see LICENSE-ADDITIONS.md.
 */
package com.celzero.bravedns.service

/** Who is behind a host name, for names that say little to most people. */
object SiteNames {
    // checked by hand: only names whose owner is well known
    private val OWNERS: Map<String, String> = buildMap {
        fun owner(name: String, vararg domains: String) = domains.forEach { put(it, name) }
        owner("Netflix", "netflix.com", "netflix.net", "nflxvideo.net", "nflximg.net", "nflximg.com", "nflxso.net", "nflxext.com", "nflxsearch.net")
        owner("YouTube", "youtube.com", "googlevideo.com", "ytimg.com", "youtu.be", "youtubei.googleapis.com", "youtube-nocookie.com", "ggpht.com")
        owner("Google Ads", "doubleclick.net", "googleadservices.com", "googlesyndication.com", "adservice.google.com", "admob.com", "googletagservices.com")
        owner("Google Analytics", "google-analytics.com", "googletagmanager.com", "app-measurement.com", "analytics.google.com")
        owner("Firebase (Google)", "firebaseio.com", "firebaselogging-pa.googleapis.com", "crashlytics.com", "crashlyticsreports-pa.googleapis.com", "firebase-settings.crashlytics.com", "firebaseinstallations.googleapis.com")
        owner("Google", "google.com", "googleapis.com", "gstatic.com", "googleusercontent.com", "gvt1.com", "gvt2.com", "1e100.net")
        owner("Facebook", "facebook.com", "facebook.net", "fbcdn.net", "fb.com", "fbsbx.com", "atdmt.com")
        owner("Instagram", "instagram.com", "cdninstagram.com")
        owner("WhatsApp", "whatsapp.com", "whatsapp.net", "wa.me")
        owner("Amazon", "amazon.com", "media-amazon.com", "ssl-images-amazon.com", "amazon.de", "amazon.com.tr", "amazon.co.uk")
        owner("Amazon Ads", "amazon-adsystem.com")
        owner("Amazon cloud", "amazonaws.com", "cloudfront.net")
        owner("Prime Video", "primevideo.com", "aiv-cdn.net", "aiv-delivery.net", "pv-cdn.net")
        owner("Microsoft", "microsoft.com", "live.com", "msn.com", "windows.net", "azureedge.net", "office.com", "office365.com", "outlook.com", "bing.com")
        owner("Microsoft Clarity", "clarity.ms")
        owner("Apple", "apple.com", "icloud.com", "mzstatic.com", "aaplimg.com")
        owner("Spotify", "spotify.com", "scdn.co", "spotifycdn.com")
        owner("Disney+", "disneyplus.com", "disney-plus.net", "bamgrid.com", "dssott.com")
        owner("TikTok", "tiktok.com", "tiktokv.com", "tiktokcdn.com", "byteoversea.com", "ibytedtos.com", "ibyteimg.com", "musical.ly")
        owner("X (Twitter)", "x.com", "twitter.com", "twimg.com", "t.co", "ads-twitter.com")
        owner("Snapchat", "snapchat.com", "sc-cdn.net", "snapkit.com")
        owner("Reddit", "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com")
        owner("Telegram", "telegram.org", "t.me")
        owner("Discord", "discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media")
        owner("Twitch", "twitch.tv", "ttvnw.net", "jtvnw.net")
        owner("LinkedIn", "linkedin.com", "licdn.com")
        owner("Pinterest", "pinterest.com", "pinimg.com")
        owner("Samsung", "samsung.com", "samsungcloud.com", "samsungapps.com", "samsungdm.com", "samsungqbe.com")
        owner("Xiaomi", "xiaomi.com", "xiaomi.net", "miui.com", "mi.com")
        owner("Huawei", "huawei.com", "hicloud.com", "dbankcloud.com")
        owner("Cloudflare", "cloudflare.com", "cloudflare-dns.com", "cloudflareinsights.com")
        owner("Fastly", "fastly.net", "fastly-insights.com")
        owner("Akamai", "akamai.net", "akamaiedge.net", "akamaized.net", "akamaihd.net", "edgekey.net", "edgesuite.net")
        owner("AppsFlyer (tracking)", "appsflyer.com", "appsflyersdk.com")
        owner("Adjust (tracking)", "adjust.com", "adjust.io")
        owner("Branch (tracking)", "branch.io", "app.link")
        owner("Amplitude (tracking)", "amplitude.com")
        owner("Mixpanel (tracking)", "mixpanel.com")
        owner("Segment (tracking)", "segment.io", "segment.com")
        owner("Braze (tracking)", "braze.com", "appboy.com")
        owner("OneSignal", "onesignal.com")
        owner("Sentry (error reports)", "sentry.io")
        owner("New Relic (tracking)", "newrelic.com", "nr-data.net")
        owner("Criteo (ads)", "criteo.com", "criteo.net")
        owner("Taboola (ads)", "taboola.com")
        owner("Outbrain (ads)", "outbrain.com")
        owner("AppLovin (ads)", "applovin.com", "applvn.com")
        owner("Unity Ads", "unityads.unity3d.com", "unityads.unitychina.cn")
        owner("Vungle (ads)", "vungle.com")
        owner("InMobi (ads)", "inmobi.com")
        owner("ironSource (ads)", "ironsrc.com", "supersonicads.com", "is.com")
        owner("PubMatic (ads)", "pubmatic.com")
        owner("Magnite (ads)", "rubiconproject.com")
        owner("Xandr (ads)", "adnxs.com")
        owner("The Trade Desk (ads)", "adsrvr.org")
        owner("Comscore (tracking)", "scorecardresearch.com")
        owner("Hotjar (tracking)", "hotjar.com", "hotjar.io")
        owner("Yandex", "yandex.ru", "yandex.net", "yandex.com", "yandex.com.tr")
        owner("Yandex Metrica (tracking)", "mc.yandex.ru", "appmetrica.yandex.net", "appmetrica.yandex.com")
        owner("PayPal", "paypal.com", "paypalobjects.com")
        owner("GitHub", "github.com", "githubusercontent.com", "github.io")
        owner("Wikipedia", "wikipedia.org", "wikimedia.org")
    }

    /** The owner of [host] or of the closest name above it; null when it is not in the list. */
    fun ownerOf(host: String): String? {
        var name = host.trimEnd('.').lowercase()
        while (true) {
            OWNERS[name]?.let { return it }
            val dot = name.indexOf('.')
            if (dot < 0) return null
            name = name.substring(dot + 1)
        }
    }

    /**
     * The owner, or the part of the name that someone registered. Good enough to count companies:
     * with names such as example.co.uk, the third part is kept too.
     */
    fun companyOf(host: String): String {
        ownerOf(host)?.let { return it.substringBefore(" (") }
        val parts = host.trimEnd('.').lowercase().split('.')
        if (parts.size <= 2) return parts.joinToString(".")
        val short = parts[parts.size - 2].length <= 3 && parts.last().length == 2
        return parts.takeLast(if (short) 3 else 2).joinToString(".")
    }

    /** All names that belong to an owner, as for a pack of rules. */
    fun domainsOf(owner: String): List<String> = OWNERS.filterValues { it == owner }.keys.sorted()

    /** The owner a person means by [text], such as "youtube". */
    fun findOwner(text: String): String? =
        OWNERS.values.firstOrNull { it.equals(text, ignoreCase = true) || it.substringBefore(" (").equals(text, ignoreCase = true) }
}
