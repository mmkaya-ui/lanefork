# Lanefork

![Lanefork: several VPNs at once. Every app and every website gets its own line. Next to it, two screens of the app](docs/brand/banner.png)

**Every app and every website gets its own line. If a line breaks, its traffic waits instead of leaking.**

Most VPN apps give you one switch: everything through the tunnel, or nothing. But you may want your bank outside the VPN, one
streaming site through Sweden and your home network through your router, all at the same time, on a phone that is not rooted.

Lanefork lets you decide that for each app and each website. A "line" on this page is one of your VPNs, or your normal connection. The app is
free and has no ads, no account and no server behind it.

It starts from [Rethink](https://github.com/celzero/rethink-app) v059 by celzero, which is a firewall, a DNS filter and a WireGuard client in
one, and which can already run several VPNs side by side and assign apps to them. This page is about what Lanefork adds.

[Download](https://github.com/mmkaya-ui/lanefork/releases) · [Compared with Rethink](#compared-with-rethink) ·
[New in 0.91](#new-in-091) · [What it cannot do](#what-it-cannot-do) · [Privacy](PRIVACY.md) · [Licence](#licence)

**Status: young.** Version 0.91 passed about 1,890 automated tests and [13 checks on a virtual phone](leaktest/results.md), but nobody has used it
on a real phone yet. If something looks wrong, a screenshot in an [issue](https://github.com/mmkaya-ui/lanefork/issues) is the most useful thing you can send.

| Home | Your lines | What was stopped, and why | Leak test |
| :-: | :-: | :-: | :-: |
| ![The home screen says in a few sentences where everything goes](docs/simple.png) | ![The map of all lines](docs/lines.png) | ![What was blocked and why](docs/why.png) | ![Result of the leak test](docs/leaks.png) |

The pictures on this page are the app's own screens, filled with made-up data.

## Compared with Rethink

Lanefork 0.91 next to [Rethink's code of 29 December 2026](https://github.com/celzero/rethink-app/tree/56a8d28a3). Every row was checked in
the code of both.

| | Rethink | Lanefork 0.91 |
| --- | --- | --- |
| You can choose a VPN for | Apps | Apps, websites, IP addresses and whole subnets |
| Changing the VPN that carries everything | The old one is switched off, then the new one on. Connections made in between can go outside | The new one takes over in the same step |
| Changing the VPN in between, when one runs through another | The old one is removed first. Until the next one is set, your VPN reaches its server directly and shows it your real address | The next one takes over in one step. If it does not work, the old one stays |
| The network engine cannot be restarted | The VPN is switched off | Nothing is let out while the app tries again. It gives up after several failures, but never while a kill switch is on |
| WireGuard files with your private keys | Stored as plain text in the app's own folder | Stored encrypted |
| Backup file | Not encrypted | Encrypted with AES-256 if you give it a password |
| Screenshots of pages with a private key | Possible | Blocked |
| Checking your setup | A simulator shows which rule would apply to a connection | The same simulator, a leak test that shuts each VPN for a moment and tries to get through, and a constant check of the way each connection took |
| Servers of the maker | Used for its DNS, blocklists and update checks | None |

### When Rethink is the better choice

- **You want something proven.** Rethink has been used by many people for years. Lanefork has not.
- **You have Android TV, or a phone or tablet without a 64-bit ARM chip.** Lanefork does not run on either.
- **You want updates to arrive by themselves.** Rethink is on Google Play and F-Droid. Here you download each version yourself.
- **You want an open-source licence**, or a VPN service from the makers of the app. Lanefork's source can be read, but it is
  [proprietary](LICENSE).

I have not measured speed or battery of the two side by side, so there is no claim about that here.

### New in 0.91

A [leak test](leaktest/README.md) that records every packet found faults in 0.90, and 0.91 fixes them. If you have 0.90, please update. This is new, too:

| What does this app need? | What happens to a connection | Back to an earlier day | Say it, and see what it would change |
| :-: | :-: | :-: | :-: |
| ![The app asks whether it works now](docs/find.png) | ![The steps from an app to the internet, one below the other](docs/layers.png) | ![Settings saved on the last days](docs/days.png) | ![A sentence turned into two rules](docs/words.png) |

- **Find what an app needs.** An app is broken, and one of 30 blocked addresses is the reason. Lanefork lets part of them through, asks "does
  it work now?", and halves the rest each time. After about seven answers you know which one it was, and decide whether to allow it.
- **Follow a connection.** Pick an app and a website and see each step: your own rules, the blocklists, the VPN, and which address the website
  gets to see. One switch shows what would happen if that VPN stopped.
- **See what a change would have meant.** Before you confirm, Lanefork counts in its log how many connections of the last 24 hours would have
  gone another way.
- **Go back to an earlier day.** All settings are saved once a day, on the phone only, for seven days. How things are now is saved first, so
  you can return.
- **Home in a few words.** "Everything goes through Sweden. My Bank stays outside." Tap a name to change it. The big button now pauses for 15
  minutes, and *Stop* is the small one.
- **Move over from Rethink.** Your rules, VPNs and settings come along with a backup file from Rethink, in [three steps](docs/move.png).
- **A new look.** Large titles, one main button on a screen, settings in groups, and a first page that says what the app does.
- **Also new, and described further down:** the constant check of every connection, a VPN that waits when the one in between is down, taking a
  VPN to another device, a pause that ends by itself, and the notice about new versions.

### New in 0.90

Changing VPNs without a gap, trying again instead of switching off, passwords for backups and the block on screenshots came with 0.90. So did
this:

- An app you have just installed waits until its rules are known.
- If a connection cannot be judged because of an error, it is blocked.
- Commands from apps like Tasker need a key when Android does not say which app sent them.
- The log no longer contains the names of your Wi-Fi networks.

The [release page](https://github.com/mmkaya-ui/lanefork/releases/latest) has the whole list, for older versions as well.

## For everyone

### Five choices, and you are done

The simple view asks which ads to block, which apps use the VPN, what always stays outside, whether your router's filter is used, and what
happens when the VPN drops. Behind each answer are the same settings the advanced view shows. You can switch between the two at any time and
nothing is lost.

### See where everything goes

Every VPN has a colour, on the map, in the lists, in the widget. The map shows which app and which website runs on which line, and
which line is down. Tap one to move it. Changed your mind? *Undo* is right there.

### "Why is this not working?"

Filters break things sometimes. One button shows what was stopped in the last 15 minutes, in which app, and the reason in one sentence: it is on
this list, you blocked it yourself, or its VPN is down. Allow it for an hour, or for good. After the hour the exception removes itself.

### A kill switch you can test

Press a button, and Lanefork shuts each VPN for a moment, checks that nothing gets through it, checks that every app and website on that
line would wait, and shows you the result.

While the VPN runs, Lanefork also compares the way each connection really took with what your rules say. If the two differ, it tells you
which app, where to, and which way. Nothing of this leaves the phone.

We test it from the outside, too: a virtual phone runs the app while every packet that leaves it is recorded, VPNs break off, Wi-Fi goes,
the phone restarts. [What the recordings show](leaktest/results.md), and [what the test found in version 0.90](leaktest/README.md#what-it-has-found-so-far).

### Say what you want

Type `Netflix through Sweden, my bank outside`. You see the rule before anything changes. It is done on the phone by plain matching, without AI and
without sending your words anywhere. The same field finds settings by what they do: "battery" leads to the right switch.

## For those who want more

| One website, one VPN | Sign in to your VPN | Blocklists, cut down | Your router's DNS, anywhere |
| :-: | :-: | :-: | :-: |
| ![Choosing a VPN for one address](docs/address.png) | ![Choosing a VPN service](docs/services.png) | ![Blocklists](docs/blocklists.png) | ![Home DNS](docs/home.png) |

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

With Surfshark, NordVPN, Mullvad, IVPN, Windscribe and AirVPN you do this once. After that, tap *Change server* and pick a city, with
how busy it is where the service says so. Your apps and websites stay on that line. The app asks the service for its public list of servers,
without your account and without your key. For Proton VPN, PureVPN and IPVanish
we know of no list that an app may use without your password, so there you bring one file for each place.

ExpressVPN, CyberGhost and Private Internet Access do not offer such a file on their websites, so they cannot be used here.

### AdGuard Home or Pi-hole, also when you are out

If your router filters DNS (a GL.iNet Flint 2 with AdGuard Home, say), the phone uses it at home and reaches it through your
home VPN when you are away. If the router does not answer, your usual DNS server takes over, unless you forbid that.

### Blocklists that come straight from their makers

More than 40 lists from HaGeZi, OISD, AdGuard, Steven Black, 1Hosts and NoCoin, or any list of your own. The phone downloads them and
does the matching itself.

Some also come in an **Optimized** version. Most entries on a big blocklist are names nobody ever looks up, so I kept only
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

["Share a VPN"](docs/share.png) opens a separate Wi-Fi network whose guests can reach the internet only through the VPN you picked. No root. Guests
have to type in a proxy, and apps that ignore proxies stay offline.

### Trusted places

Name your own Wi-Fi networks. In those, traffic goes out directly; on mobile data and in every other Wi-Fi it goes through the VPN. A
Wi-Fi whose name Android does not reveal counts as a strange one.

### Update watch

An app was updated on Tuesday and talks to two companies it never talked to before. Lanefork works that out from the log on your phone and tells you
who they are.

### Rule packs

Send the ready sets for Netflix, YouTube, Spotify and others down one line, or give your own rules to someone as a QR code. A
pack holds names of apps and websites, never keys or anything else of a VPN.

### And the small things

- Share a page from your browser to Lanefork and pick a line for that website. A WireGuard file can be shared the same way.
- Quick settings tiles for three VPNs, and a widget with your status and lines.
- The notification says which website is allowed for a while, and until when.
- A pause ends after 15 minutes, also when the phone sleeps or Android has closed the app in the meantime.
- Take one of your VPNs to another device, as a WireGuard file or a QR code.
- One VPN can run through another. If the one in between is down, your VPN waits, unless you allow it to connect directly.
- `nflxvideo.net` is shown as Netflix. Known owners of cryptic addresses get their real names.
- A silent weekly note: how much was blocked, and who tried most often. One tap turns it off.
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

So what does it connect to? The DNS server, VPNs and blocklists you pick. The DNS server, at first Quad9, sees the names your apps look up,
such as those of websites. When you tap to see your public IP address, it asks Mullvad's public checker. When you start the leak test, it
asks Quad9 for one address through each of your VPNs. When you change the server of a VPN, it asks that VPN's service for its list of
servers. Once a week, the edition from GitHub asks GitHub for the number of the latest version. If the DNS server stops answering, or if you turn on connection checks, it tries a few well-known addresses, such as those of
Google and Cloudflare, to see whether the internet is there. That is the whole list, and [PRIVACY.md](PRIVACY.md) has it in detail.

## Bugs of the original, fixed

- Radio buttons, checkboxes and switches kept a leftover mark after you changed your mind.
- A VPN routed through another VPN was forgotten after a restart.
- "Cloudflare Family" over TLS used the addresses of the unfiltered server.
- A crash while saving could destroy a VPN config.
- With no usable proxy, the engine reported the wrong DNS error.
- Fixed in 0.91: some name lookups and connections of one app went through the VPN of another, pings through a VPN were never
  answered, a VPN that runs through another one talked to its server directly for some seconds after the start, and soon after
  each start nothing went through a WireGuard VPN for about three seconds. Found by the
  [leak test](leaktest/README.md#what-it-has-found-so-far).
- Android's "expanded dark theme" turned highlights inside out.
- Cut-off words, unfilled placeholders and touching buttons on small phones or with large text.

## Install

You need a 64-bit ARM phone, which is nearly every phone of the last years. The app is developed with Pixels and Android 17 in mind.

1. Download the APK from [Releases](https://github.com/mmkaya-ui/lanefork/releases) and open it.
2. Allow the VPN when Android asks.
3. In Android's settings, make it the *Always-on VPN* and turn on *Block connections without VPN*. Without this, traffic can leak
   while the app itself is not running.

Its app id is `mmkaya.app.multivpn`, so it sits next to the original Rethink without touching it. Android runs one VPN app at a time,
so only one of the two can be on. The app does not update itself. The edition from GitHub asks GitHub once a week whether there is a newer
version and tells you; you can turn that off under "More".

An edition for Google Play is in preparation. It has no lists and no preset DNS servers against ads and trackers, because Google does not
want apps that use Android's VPN to touch the ads of others. Lists against malware, scams and whole topics are in it. It also has no rules by
Wi-Fi name, as these need your location in the background, and it needs Android 7, while this one runs on Android 6 too. It has its own app id, `mmkaya.app.lanefork`, so it never replaces this one. **This page describes the whole app.**

## Which rule wins?

This app + domain, then this app + IP, then all apps + domain, then all apps + IP. An exact name beats a wildcard, and a narrow
wildcard beats a wide one.

## What it cannot do

- **Android itself has gaps that no VPN app can close.** On Android 16 an app can get a small packet past the VPN. The leak test page in the app explains it
  and how to switch it off with a computer.
- **Nothing protects you while the app itself is not running**, except Android's own *Block connections without VPN*. See [Install](#install).
  Even then Android looks up names outside, so your provider can see which site an app wants to open until the VPN app is back.
- **Google Play services can go around every VPN**, even with that setting on, and so can other apps with special rights that came with the
  phone. [Google calls this intended](https://issuetracker.google.com/issues/250529027). The [leak test](leaktest/results.md) caught Play services doing it.
- **Pings cannot follow the rule of an app**, because Android does not tell a VPN app whose ping it is. They go where everything else goes, and
  not outside while an app has to wait for its VPN.
- **Android's normal hotspot and USB tethering** bypass every VPN app unless the phone is rooted. That is why "Share a VPN" exists.
- **Some pages load parts from other addresses.** If you send a website down another line and something is missing there, "Why is this not
  working?" helps you find the address.
- **Two websites on one IP address** can be mixed up. "Advanced DNS filtering" in the DNS settings tells them apart.
- **Notifications** of apps behind a VPN can be late, because idle VPNs stay silent. You can turn that saving off.
- **A backup file** holds your VPN keys, so that another phone can restore it. Give it a password: without one, the keys are in there in plain text.

## What is in this repository

| Folder | What it holds |
| --- | --- |
| [app](app) | The Android app, in Kotlin and Jetpack Compose. Files that came from Rethink and were changed say so at the top |
| [engine](engine) | The network engine: what was changed in Firestack, which is written in Go, and the script that builds it |
| [leaktest](leaktest) | The leak test from the outside: two VPN servers in Go, a recorder, and thirteen checks |
| [scripts](scripts) | The comparison of the published app with its source, the ranking behind the Optimized lists, and the pictures on this page |

## Build it

To check the published app, as the [licence](LICENSE) allows.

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

The edition for Google Play is `:app:bundlePlayFullRelease`.

**Check the published app:** the same source gives the same app, apart from the signature. Check out the commit
that the release names, build it without a `keystore.properties`, and compare:

```bash
python3 scripts/same_app.py the-published.apk app/build/outputs/apk/fdroidFull/release/app-fdroid-full-arm64-v8a-release-unsigned.apk
```

Raise `VERSION_CODE` in `gradle.properties` for each update. Android only accepts an update signed with the same key. The network
engine has its own build script in [engine](engine), and
[scripts/blocklists/build_popular.py](scripts/blocklists/build_popular.py) makes the ranking behind the Optimized lists.

## Licence

**Lanefork is proprietary. All rights reserved.** You can read the source and use the published app privately. Copying, changing, sharing
or reusing any of it, in whatever project, needs written permission first, and credit in any case. See [LICENSE](LICENSE).

Two parts belong to others and stay under their own licences: the code that comes from Rethink
([Apache License 2.0](licenses/Apache-2.0.txt)) and the network engine, including the changes made to it here
([Mozilla Public License 2.0](licenses/MPL-2.0.txt)). [NOTICE](NOTICE) names everyone whose work is in here.

Thank you to [celzero](https://github.com/celzero) and everyone who built Rethink. This is an independent project, not affiliated with
or endorsed by them, or by any VPN service named here.
