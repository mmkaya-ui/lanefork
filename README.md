# Rethink Multi

**Send each app, and each website, through the VPN you choose. If that VPN drops, the traffic stops instead of leaking.**

Most VPN apps give you one switch: everything through the tunnel, or nothing. But you may want your bank outside the VPN, one
streaming site through Sweden and your home network through your router, all at the same time, on a phone that is not rooted.

[Rethink](https://github.com/celzero/rethink-app) by celzero already did a good part of that: it is a firewall, a DNS filter and a
WireGuard client in one, and it can run several VPNs side by side and assign apps to them. This app starts from Rethink v059 and
goes further. It is free and has no ads, no account and no server behind it.

**Status: young.** It has more than 1,700 automated tests, but few hours on real phones so far. If something looks wrong, a
screenshot in an [issue](https://github.com/mmkaya-ui/rethink-multi-vpn-extended/issues) is the most useful thing you can send.

## What it does that Rethink does not

| One website, one VPN | Sign in to your VPN | Blocklists, cut down | Your router's DNS, anywhere |
| :-: | :-: | :-: | :-: |
| ![Choosing a VPN for one address](docs/address.png) | ![Choosing a VPN service](docs/sign-in.png) | ![Blocklists](docs/blocklists.png) | ![Home DNS](docs/home.png) |

### Rules for single websites, not only for apps

Pick a domain, a `*.wildcard`, an IP address or a whole subnet, and say where it goes: only through certain VPNs, never through
certain VPNs, or outside all of them. For one app or for every app. The DNS lookup takes the same road, so the name does not
leak either.

### A kill switch for each rule

If the VPN of a website or an app is off, broken or deleted, that website or app is blocked. Everything else carries on. Rethink's
kill switches, per VPN and for the whole phone, are still there too.

### Sign in to your VPN service, safely

Tap **+** on the VPNs tab and choose NordVPN, Surfshark, Proton VPN, Mullvad, PureVPN, IPVanish, Windscribe, IVPN or AirVPN. The
service's own site opens in *your browser*, so this app never sees your password. The app tells you which buttons to press there,
and you import the file you get. Anything else that hands out a WireGuard file works too: QR code, file or paste.

ExpressVPN, CyberGhost and Private Internet Access do not offer such a file on their websites, so they cannot be used here.

### AdGuard Home or Pi-hole, also when you are out

If your router filters DNS (a GL.iNet Flint 2 with AdGuard Home, say), the phone uses it at home and reaches it through your
home VPN when you are away. If the router does not answer, your usual DNS server takes over, unless you forbid that.

### Blocklists that come straight from their makers

More than 40 lists from HaGeZi, OISD, AdGuard, Steven Black, 1Hosts and NoCoin, or any list of your own. The phone downloads them and
does the matching itself.

The interesting part is the **Optimized** versions. Most entries on a big blocklist are names nobody ever looks up, so I kept only
the ones that matter:

| | Entries | Optimized | Still blocks, weighted by real traffic |
| --- | --: | --: | --: |
| HaGeZi Pro | 240,229 | 25,668 | 99.5% |
| HaGeZi Pro++ | 280,041 | 33,291 | 99.5% |
| OISD Big | 219,372 | 11,225 | 99.8% |
| AdGuard | 209,610 | 11,142 | 99.5% |
| HaGeZi NSFW | 314,143 | 25,968 | 95.1% |

That is measured with DNS lookup rankings that were not used to pick the entries. The catch: rarely visited sites can slip through. Use the
full list where that matters, such as on a child's phone. The same idea for routers, updated every night, is in
[optimized-blocklist](https://github.com/mmkaya-ui/optimized-blocklist).

### Lend someone your VPN

"Share a VPN" opens a separate Wi-Fi network whose guests can reach the internet only through the VPN you picked. No root. Guests
have to type in a proxy, and apps that ignore proxies stay offline.

### And the small things

- A **?** next to the settings says what they do in plain words. In English and Turkish.
- VPN configs are encrypted on the phone. They hold your private keys.
- "Block apps that are not in use" works without an accessibility service, which could read your whole screen.
- An idle VPN sends nothing, so the radio can sleep. I have not measured yet how much battery that saves.

## What is gone

| Rethink v059 | Here |
| --- | --- |
| Starts with Rethink's own DNS | Starts with [Quad9](https://quad9.net), a non-profit in Switzerland. Change it to anything |
| Blocklists, update checks and IP information through Rethink's servers | None of these connections. The code is out of the app and out of the engine |
| Rethink Plus, accounts and purchases | Removed |
| Crash reports go to the developers in the Play Store version | They stay on the phone until you share them |

So what does it connect to? The DNS server, VPNs and blocklists you pick. When you tap to see your public IP address, it asks Mullvad's
public checker. That is the whole list.

## Bugs of the original, fixed

- Radio buttons, checkboxes and switches kept a leftover mark after you changed your mind.
- A VPN routed through another VPN was forgotten after a restart.
- "Cloudflare Family" over TLS used the addresses of the unfiltered server.
- A crash while saving could destroy a VPN config.
- With no usable proxy, the engine reported the wrong DNS error.
- Android's "expanded dark theme" turned highlights inside out.
- Cut-off words, unfilled placeholders and touching buttons on small phones or with large text.

## Install

You need a 64-bit ARM phone, which is nearly every phone of the last years. The app is developed with Pixels and Android 17 in mind.

1. Download the APK from [Releases](https://github.com/mmkaya-ui/rethink-multi-vpn-extended/releases) and open it.
2. Allow the VPN when Android asks.
3. In Android's settings, make it the *Always-on VPN* and turn on *Block connections without VPN*. Without this, traffic can leak
   while the app itself is not running.

Its app id is `mmkaya.app.multivpn`, so it sits next to the original Rethink without touching it. Android runs one VPN app at a time,
so only one of the two can be on. There is no Play Store version, and the app does not update itself.

## Which rule wins?

This app + domain, then this app + IP, then all apps + domain, then all apps + IP. An exact name beats a wildcard, and a narrow
wildcard beats a wide one.

## What it cannot do

- **Android's normal hotspot and USB tethering** bypass every VPN app unless the phone is rooted. That is why "Share a VPN" exists.
- **Two websites on one IP address** can be mixed up. "Advanced DNS filtering" in the DNS settings tells them apart.
- **Notifications** of apps behind a VPN can be late, because idle VPNs stay silent. You can turn that saving off.
- **A backup file** holds your VPN keys in plain text, so that another phone can restore it. Keep it somewhere safe.

## Build it yourself

You need JDK 17 or newer and Android SDK 37. Put `keystore.properties` in the root folder and never commit it:

```properties
storeFile=/full/path/your-key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

```bash
./gradlew :app:assembleFdroidFullRelease
```

Raise `VERSION_CODE` in `gradle.properties` for each update. Android only accepts an update signed with the same key. The network
engine has its own build script in [engine](engine), and
[scripts/blocklists/build_popular.py](scripts/blocklists/build_popular.py) makes the ranking behind the Optimized lists.

## Licence

You can read all of the source here, but not all of it is open source:

- **What this project adds: all rights reserved.** Ask first, and name the source in any case. See
  [LICENSE-ADDITIONS.md](LICENSE-ADDITIONS.md).
- What comes from Rethink: [Apache License 2.0](LICENSE).
- The network engine: Mozilla Public License 2.0.

[NOTICE](NOTICE) has the details.

Thank you to [celzero](https://github.com/celzero) and everyone who built Rethink. This is an independent project, not affiliated with
or endorsed by them, or by any VPN service named here.
