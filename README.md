# Rethink Multi

An Android firewall, DNS filter and multi-VPN app. It is built on
[Rethink DNS + Firewall + VPN](https://github.com/celzero/rethink-app) (v059, commit `26c9c49`), an excellent open source app,
and goes on from there: **no paid features, no servers of its own, more control over what goes where, and an explanation
behind every setting.**

It has its own app id, `com.celzero.bravedns.multivpn`, so it installs next to the original. Android runs only one VPN app at a
time, so only one of the two can be on.

## What is different from Rethink, and why

### More private

| | Rethink v059 | Rethink Multi | Why |
| --- | --- | --- | --- |
| DNS server at the start | Rethink's own | **Quad9**: a non-profit in Switzerland that blocks harmful sites | No company behind the app sees your lookups |
| The app's own servers | Rethink DNS, blocklist downloads, update checks, address information, RPN | **None** | What does not exist cannot be logged, sold or switched off |
| Paid features | Rethink Plus / RPN, with accounts, purchases and server lists | **Removed**, from the app and from the engine | Less code, nothing to buy |
| Crash reports | Sent to the developers in the Play Store version | Stay on the phone. You can share them as a file | |
| Looking up how popular a name is | The engine can ask Rethink's server | Removed | It would tell someone what you open |
| Public IP address | Shown by asking Rethink's service | Asked only when you tap, at Mullvad's public checker | |
| VPN configs on the phone | Plain text in the app's storage | **Encrypted** with a key in Android's keystore | They hold your private keys |
| Accessibility service | Used for "Block when the app is not in use" | Not needed. The rule uses Android's "Usage access" | An accessibility service can read the whole screen, and Play Protect stops such apps from being installed |

### More control

| | Where |
| --- | --- |
| **A VPN per address.** A domain, `*.wildcard`, IP address or subnet goes only through chosen VPNs, always outside them, or never through chosen ones; for one app or all apps. Its DNS lookups follow the same path. Rethink can do this only per app | Details of a domain or IP rule; "VPN…" when adding one; the IP and domain sheets in an app's details |
| **Kill switch per address and per app.** Both stay blocked while their VPN cannot be used, also after it is deleted. Rethink has it per VPN and for everything, and so does this app | Same place; app details, "Only through VPN" |
| **Home DNS.** Your own router (AdGuard Home on a Flint 2, Pi-hole, …) answers at home and, through a WireGuard VPN, on the go. If it is silent, the usual server takes over | DNS, "Home DNS" |
| **Share a VPN without root.** A local hotspot whose guests reach only the chosen VPN | VPNs, + , "Share a VPN" |
| **Paste a WireGuard config**, besides QR code and file | VPNs, + |
| **VPNs in the bottom bar** | |

Which rule wins: this app + domain, this app + IP, all apps + domain, all apps + IP. Exact names beat wildcards and narrow
wildcards beat wide ones.

### Blocklists that are yours

Rethink's lists come through its servers. Here the phone gets them straight from the people who make them, and compares names
itself, so nobody learns what you open. Pick from more than 40 lists, or add your own address.

Most lists have an **Optimized** version: only the entries that block something people really look up. Measured with popularity
rankings of DNS lookups and website visits that were not used to pick the entries:

| List | Full | Optimized | Lookups caught | Visits caught |
| --- | --: | --: | --: | --: |
| HaGeZi Pro (recommended) | 240,229 | 25,668 | 99.5% | 99.1% |
| HaGeZi Pro++ | 280,041 | 33,291 | 99.5% | 99.1% |
| OISD Big | 219,372 | 11,225 | 99.8% | 98.8% |
| AdGuard | 209,610 | 11,142 | 99.5% | 99.8% |
| HaGeZi NSFW | 314,143 | 25,968 | 95.1% | 98.3% |

"Caught" is the share of what the full list would block, weighted by popularity. **Rarely visited sites can get through**, so use the
full version of adult and security lists if that matters to you. Once a day, an Optimized list also learns from the DNS log on
the phone: what the full list would have blocked is added.

Lists update by themselves, weekly unless you change it, only while charging on Wi-Fi, and only if they changed.
The makers and their licences are shown under the lists: HaGeZi, OISD, Steven Black, 1Hosts, AdGuard, NoCoin.

For routers there is a separate set: [optimized-blocklist](https://github.com/mmkaya-ui/optimized-blocklist).

### Easier

- A **"?"** next to the settings explains them in plain words. Icons say what they do when held down or hovered over. English and Turkish.
- The first blocklist is one tap away, and "Is it blocked?" tells which list blocks a name.

### Easier on the battery

- The keepalive in VPN configs is ignored, so an idle VPN sends nothing and the radio can sleep. Can be turned off.
- No update checks, no server lists to refresh, no usage reports, no accessibility service that wakes with every window.
- Blocklists are compact hashes that are searched without unpacking; downloads wait for the charger.
- The usage log is read only when a rule has to judge a connection.

How much this saves on a real phone has not been measured.

### Bugs of the original that are fixed

- A VPN inside another VPN (hop) was forgotten after a restart.
- "Cloudflare Family" over TLS had the addresses of the unfiltered server.
- VPN configs were written in place, so a crash in between could destroy them. They are now replaced in one step.
- When no proxy was usable, the engine reported the wrong error for a DNS query.
- Android's "expanded dark theme" inverted the highlights of selected elements.
- Texts and screens that nothing used are gone.

## Limits

- Android does not send its normal Wi-Fi hotspot or USB tethering through any VPN app without root. "Share a VPN" is the
  way around it; guests have to enter the proxy by hand, and apps that ignore the proxy setting stay offline.
- Several sites can share one IP address. "Advanced DNS filtering" in the DNS settings tells them apart exactly.
- With keepalive ignored, notifications of apps behind a VPN may come late, and the phone cannot be reached from the VPN's
  side while idle.
- Set the app as Always-on VPN with "Block connections without VPN" in Android's settings, so that nothing leaks while
  the app itself is not running.
- A backup file holds the VPN keys in plain text, so that it can be restored on another phone. Keep it in a safe place.
- The ranking behind Optimized lists comes with the app and is only as new as the app.
- There is no Play Store version and no automatic update of the app.

## Build

Needs JDK 17 or newer and the Android SDK 37. Put `keystore.properties` (never commit it) in the root folder:

```properties
storeFile=/full/path/rethink-multi-release.jks
storePassword=...
keyAlias=rethink-multi
keyPassword=...
```

```bash
./gradlew :app:assembleFdroidFullRelease
```

Raise `VERSION_CODE` in `gradle.properties` for each update. Updates install only when signed with the same key.

The network engine is in [engine](engine), with the script and the patch to build it yourself. The ranking for Optimized lists is
built by [scripts/blocklists/build_popular.py](scripts/blocklists/build_popular.py).

## Licence

Three licences apply, see [NOTICE](NOTICE):

- **What Rethink Multi adds: all rights reserved.** Ask before you copy any of it, and name the source in any case. See
  [LICENSE-ADDITIONS.md](LICENSE-ADDITIONS.md).
- What comes from Rethink: [Apache License 2.0](LICENSE).
- The network engine: Mozilla Public License 2.0.

Rethink is made by [celzero](https://github.com/celzero) and many volunteers. Thank you! This app is not affiliated with them.
