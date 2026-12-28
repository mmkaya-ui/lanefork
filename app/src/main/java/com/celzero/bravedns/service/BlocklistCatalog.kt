/*
 * Copyright 2026 mmkaya-ui
 * Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
 * permission, see LICENSE.
 */
package com.celzero.bravedns.service

import androidx.annotation.StringRes
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R

/** What the lists of a group are for. [tag] stands behind a list's name in the logs. */
enum class BlocklistGroup(@StringRes val title: Int, @StringRes val hint: Int, val tag: String) {
    ADS(R.string.bl_group_ads, R.string.bl_group_ads_hint, "Ads"),
    SECURITY(R.string.bl_group_security, R.string.bl_group_security_hint, "Security"),
    DEVICE(R.string.bl_group_device, R.string.bl_group_device_hint, "Device"),
    CONTENT(R.string.bl_group_content, R.string.bl_group_content_hint, "Content"),
    BYPASS(R.string.bl_group_bypass, R.string.bl_group_bypass_hint, "Bypass"),
    OWN(R.string.bl_group_own, R.string.bl_group_own_hint, "Own")
}

/**
 * A list that anyone can download. [entries] is its size in December 2026, shown until the app has
 * the list itself. [ranked] lists have an "Optimized" version, see [Blocklists].
 */
data class BlocklistSource(
    val id: String,
    val name: String,
    val group: BlocklistGroup,
    val url: String,
    val entries: Int = 0,
    @StringRes val about: Int = 0,
    val ranked: Boolean = false,
    val maker: BlocklistMaker? = null
)

/** Who makes the lists, and the licence they are free under. */
enum class BlocklistMaker(val label: String, val licence: String, val page: String) {
    HAGEZI("HaGeZi", "GPL-3.0", "https://github.com/hagezi/dns-blocklists"),
    OISD("OISD", "GPL-3.0", "https://github.com/sjhgvr/oisd"),
    STEVENBLACK("Steven Black", "MIT", "https://github.com/StevenBlack/hosts"),
    ONEHOSTS("1Hosts", "MPL-2.0", "https://github.com/badmojr/1Hosts"),
    ADGUARD("AdGuard", "GPL-3.0", "https://github.com/AdguardTeam/AdGuardSDNSFilter"),
    NOCOIN("NoCoin", "MIT", "https://github.com/hoshsadiq/adblock-nocoin-list")
}

/** The lists the app knows. They come straight from where their makers publish them. */
object BlocklistCatalog {
    /** The one to start with: strong, rarely breaks anything. */
    val RECOMMENDED = if (BuildConfig.AD_BLOCKING) "hz_pro" else "hz_tifmed"

    private const val HZ = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/"
    private const val OISD = "https://raw.githubusercontent.com/sjhgvr/oisd/main/domainswild2_"
    private const val SB = "https://raw.githubusercontent.com/StevenBlack/hosts/master/"
    private const val ONE = "https://raw.githubusercontent.com/badmojr/1Hosts/master/"
    private const val AG =
        "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_15_DnsFilter/filter.txt"
    private const val COIN = "https://raw.githubusercontent.com/hoshsadiq/adblock-nocoin-list/master/hosts.txt"

    private fun hz(id: String, name: String, g: BlocklistGroup, file: String, n: Int, about: Int, ranked: Boolean = false) =
        BlocklistSource("hz_$id", "HaGeZi $name", g, "$HZ$file-onlydomains.txt", n, about, ranked, BlocklistMaker.HAGEZI)

    private val everything: List<BlocklistSource> = listOf(
        hz("light", "Light", BlocklistGroup.ADS, "light", 101_000, R.string.bl_hz_light, true),
        hz("multi", "Normal", BlocklistGroup.ADS, "multi", 196_000, R.string.bl_hz_multi, true),
        hz("pro", "Pro", BlocklistGroup.ADS, "pro", 240_000, R.string.bl_hz_pro, true),
        hz("proplus", "Pro++", BlocklistGroup.ADS, "pro.plus", 280_000, R.string.bl_hz_proplus, true),
        hz("ultimate", "Ultimate", BlocklistGroup.ADS, "ultimate", 305_000, R.string.bl_hz_ultimate, true),
        BlocklistSource("oisd_small", "OISD Small", BlocklistGroup.ADS, "${OISD}small.txt", 71_000, R.string.bl_oisd_small, true, BlocklistMaker.OISD),
        BlocklistSource("oisd_big", "OISD Big", BlocklistGroup.ADS, "${OISD}big.txt", 219_000, R.string.bl_oisd_big, true, BlocklistMaker.OISD),
        BlocklistSource("adguard", "AdGuard DNS filter", BlocklistGroup.ADS, AG, 210_000, R.string.bl_adguard, true, BlocklistMaker.ADGUARD),
        BlocklistSource("sb_base", "Steven Black", BlocklistGroup.ADS, "${SB}hosts", 86_000, R.string.bl_sb_base, true, BlocklistMaker.STEVENBLACK),
        BlocklistSource("hosts1_lite", "1Hosts Lite", BlocklistGroup.ADS, "${ONE}Lite/domains.wildcards", 102_000, R.string.bl_hosts1_lite, true, BlocklistMaker.ONEHOSTS),
        BlocklistSource("hosts1_xtra", "1Hosts Xtra", BlocklistGroup.ADS, "${ONE}Xtra/domains.wildcards", 786_000, R.string.bl_hosts1_xtra, true, BlocklistMaker.ONEHOSTS),
        hz("popup", "Pop-up ads", BlocklistGroup.ADS, "popupads", 74_000, R.string.bl_hz_popup, true),

        hz("tifmini", "Threats Mini", BlocklistGroup.SECURITY, "tif.mini", 131_000, R.string.bl_hz_tifmini),
        hz("tifmed", "Threats Medium", BlocklistGroup.SECURITY, "tif.medium", 260_000, R.string.bl_hz_tifmed),
        hz("tif", "Threats Full", BlocklistGroup.SECURITY, "tif", 871_000, R.string.bl_hz_tif),
        hz("fake", "Fake shops", BlocklistGroup.SECURITY, "fake", 9_700, R.string.bl_hz_fake),
        BlocklistSource("nocoin", "NoCoin", BlocklistGroup.SECURITY, COIN, 300, R.string.bl_nocoin, false, BlocklistMaker.NOCOIN),
        hz("dyndns", "Dynamic DNS", BlocklistGroup.SECURITY, "dyndns", 1_900, R.string.bl_hz_dyndns),
        hz("hoster", "Risky hosting", BlocklistGroup.SECURITY, "hoster", 1_400, R.string.bl_hz_hoster),
        hz("urlshort", "Link shorteners", BlocklistGroup.SECURITY, "urlshortener", 9_400, R.string.bl_hz_urlshort),

        hz("n_win", "Windows & Office", BlocklistGroup.DEVICE, "native.winoffice", 400, R.string.bl_native),
        hz("n_samsung", "Samsung", BlocklistGroup.DEVICE, "native.samsung", 200, R.string.bl_native),
        hz("n_xiaomi", "Xiaomi", BlocklistGroup.DEVICE, "native.xiaomi", 350, R.string.bl_native),
        hz("n_huawei", "Huawei", BlocklistGroup.DEVICE, "native.huawei", 150, R.string.bl_native),
        hz("n_oppo", "Oppo & Realme", BlocklistGroup.DEVICE, "native.oppo-realme", 500, R.string.bl_native),
        hz("n_vivo", "Vivo", BlocklistGroup.DEVICE, "native.vivo", 300, R.string.bl_native),
        hz("n_apple", "Apple", BlocklistGroup.DEVICE, "native.apple", 100, R.string.bl_native),
        hz("n_amazon", "Amazon", BlocklistGroup.DEVICE, "native.amazon", 400, R.string.bl_native),
        hz("n_lg", "LG webOS TV", BlocklistGroup.DEVICE, "native.lgwebos", 500, R.string.bl_native),
        hz("n_roku", "Roku", BlocklistGroup.DEVICE, "native.roku", 70, R.string.bl_native),
        hz("n_tiktok", "TikTok tracking", BlocklistGroup.DEVICE, "native.tiktok", 500, R.string.bl_hz_tiktok),

        hz("n_tiktokx", "TikTok", BlocklistGroup.CONTENT, "native.tiktok.extended", 900, R.string.bl_hz_tiktokx),
        hz("social", "Social networks", BlocklistGroup.CONTENT, "social", 8_300, R.string.bl_hz_social),
        BlocklistSource("sb_social", "Steven Black Social", BlocklistGroup.CONTENT, "${SB}alternates/social-only/hosts", 3_800, R.string.bl_hz_social, false, BlocklistMaker.STEVENBLACK),
        hz("gamblingmini", "Gambling Mini", BlocklistGroup.CONTENT, "gambling.mini", 72_000, R.string.bl_gambling, true),
        hz("gamblingmed", "Gambling Medium", BlocklistGroup.CONTENT, "gambling.medium", 112_000, R.string.bl_gambling, true),
        hz("gambling", "Gambling Full", BlocklistGroup.CONTENT, "gambling", 751_000, R.string.bl_gambling, true),
        BlocklistSource("sb_gambling", "Steven Black Gambling", BlocklistGroup.CONTENT, "${SB}alternates/gambling-only/hosts", 6_800, R.string.bl_gambling, true, BlocklistMaker.STEVENBLACK),
        BlocklistSource("oisd_nsfw", "OISD NSFW", BlocklistGroup.CONTENT, "${OISD}nsfw.txt", 505_000, R.string.bl_nsfw, true, BlocklistMaker.OISD),
        hz("nsfw", "NSFW", BlocklistGroup.CONTENT, "nsfw", 314_000, R.string.bl_nsfw, true),
        BlocklistSource("sb_porn", "Steven Black Porn", BlocklistGroup.CONTENT, "${SB}alternates/porn-only/hosts", 77_000, R.string.bl_nsfw, true, BlocklistMaker.STEVENBLACK),
        hz("piracy", "Piracy", BlocklistGroup.CONTENT, "anti.piracy", 65_000, R.string.bl_piracy),
        BlocklistSource("sb_fakenews", "Steven Black Fake news", BlocklistGroup.CONTENT, "${SB}alternates/fakenews-only/hosts", 2_200, R.string.bl_fakenews, false, BlocklistMaker.STEVENBLACK),

        hz("doh", "Other DNS, VPN & proxy", BlocklistGroup.BYPASS, "doh-vpn-proxy-bypass", 15_000, R.string.bl_hz_doh),
        hz("nosafe", "Search without SafeSearch", BlocklistGroup.BYPASS, "nosafesearch", 100, R.string.bl_hz_nosafe)
    )

    /** What the edition for Google Play leaves out: ads, trackers, and lists that nobody has looked at. */
    private val notOnPlay = setOf(BlocklistGroup.ADS, BlocklistGroup.DEVICE, BlocklistGroup.OWN)

    internal fun offers(group: BlocklistGroup, adBlocking: Boolean = BuildConfig.AD_BLOCKING): Boolean =
        adBlocking || group !in notOnPlay

    internal fun offered(adBlocking: Boolean): List<BlocklistSource> = everything.filter { offers(it.group, adBlocking) }

    val all: List<BlocklistSource> = offered(BuildConfig.AD_BLOCKING)

    val makers: List<BlocklistMaker> = BlocklistMaker.entries.filter { m -> all.any { it.maker == m } }

    private val byId = all.associateBy { it.id }

    fun get(id: String): BlocklistSource? = byId[id]
}
