# Lanefork

![Lanefork: several VPNs at once. Every app and every website gets its own line. Next to it, two screens of the app](docs/brand/banner.png)

**Several VPNs at once on one Android phone. Every app and every website gets its own line. If a line breaks, its traffic waits instead of
leaking.**

Most VPN apps give you one switch: everything through the tunnel, or nothing. But you may want your bank outside the VPN, one
streaming site through Sweden and your home network through your router, all at the same time, on a phone that is not rooted.

Lanefork lets you decide that for each app and each website. A "line" on this page is one of your VPNs, or your normal connection. The app is
free and has no ads, no account and no server behind it.

**[Download the APK](https://github.com/mmkaya-ui/lanefork/releases/latest)** · [Install](#install) · [What it can do](#what-it-can-do) ·
[Compared with Rethink](#compared-with-rethink) · [What it cannot do](#what-it-cannot-do) · [Privacy](PRIVACY.md) · [Licence](#licence)

| Home | A line is down | Every line, and what runs on it | Leak test |
| :-: | :-: | :-: | :-: |
| ![The home screen: the phone in the middle, a coloured line to each VPN, and what runs on it](docs/simple.png) | ![The home screen when a VPN is down: its line is broken and red, and its apps wait](docs/down.png) | ![The map of all lines with their apps and websites](docs/lines.png) | ![Result of the leak test](docs/leaks.png) |

The pictures on this page are the app's own screens, filled with made-up data. [What is new](#versions).

**Status: young.** 0.93 is 0.92 with a corrected About page. 0.92 passed about 1,950 automated tests and [13 checks on a virtual
phone](leaktest/results.md) that record every packet. It was also tried by hand for one evening on a real phone, a Pixel 8 Pro with Android
17: the update, a VPN for one app and for all apps, a website with its own line, the tiles, a pause, the leak test in the app, Wi-Fi to
mobile data and back, and a restart of the phone. That showed a few more faults, and they are fixed. Not tried on a real phone: the widgets,
two VPNs at once, and *Change server* with a real account. If something looks wrong, a screenshot in an
[issue](https://github.com/mmkaya-ui/lanefork/issues) is the most useful thing you can send.

Lanefork starts from [Rethink](https://github.com/celzero/rethink-app) v059 by celzero, which is a firewall, a DNS filter and a WireGuard client
in one, and which can already run several VPNs side by side and assign apps to them. This page is about what Lanefork adds.

## What it can do

### Choose a line for every app and every website

Pick an app, a domain, a `*.wildcard`, an IP address or a whole subnet, and say where it goes: through a certain VPN, never through certain
VPNs, or outside all of them. For one app or for every app. The DNS lookup takes the same road, so the name does not leak either.

If you do not want to think about rules, stay in the simple view. It asks five things: which ads to block, which apps use the VPN, what always
stays outside, whether your router's filter is used, and what happens when the VPN drops. Behind each answer are the same settings that the
advanced view shows, and you can switch between the two at any time.

You can also type it: `Netflix through Sweden, my bank outside`. You see the rules before anything changes. This is plain matching on the phone,
without AI and without sending your words anywhere.

| A line for one app | A line for one website | Say what you want | What happens to a connection |
| :-: | :-: | :-: | :-: |
| ![Choosing the line of an app](docs/app.png) | ![Choosing a VPN for one address](docs/address.png) | ![A sentence turned into two rules](docs/words.png) | ![The steps from an app to the internet, one below the other](docs/layers.png) |

### Know what happens when a VPN breaks

- **Each rule can wait.** If the VPN of an app or a website is off, broken or deleted, that app or website is blocked and everything else carries
  on. Rethink's kill switches, per VPN and for the whole phone, are still there too.
- **You can test it.** Press a button, and Lanefork shuts each VPN for a moment, checks that nothing gets through, checks that every app and
  website on that line would wait, and shows you the result.
- **It keeps checking.** While the VPN runs, Lanefork compares the way each connection really took with what your rules say. If the two differ,
  it tells you which app, where to, and which way. Nothing of this leaves the phone.
- **It is tested from the outside, too.** A virtual phone runs the app while every packet that leaves it is recorded, VPNs break off, Wi-Fi goes
  and the phone restarts. [What the recordings show](leaktest/results.md), [what they found in 0.90](leaktest/README.md#what-it-has-found-so-far),
  and [how to repeat it](leaktest/README.md).

### Find out why something does not work

Filters break things sometimes. One button shows what was stopped in the last 15 minutes, in which app, and the reason in one sentence: it is on
this list, you blocked it yourself, or its VPN is down. Allow it for an hour, or for good. After the hour the exception removes itself.

If an app is broken and one of 30 blocked addresses is the reason, Lanefork lets part of them through, asks "does it work now?", and halves the
rest each time. After about seven answers you know which one it was.

### Change things without worry

Before you confirm a change, Lanefork counts in its log how many connections of the last 24 hours would have gone another way. *Undo* is right
there afterwards. And all settings are saved once a day, on the phone only, for seven days, so you can go back to an earlier day.

| What was stopped, and why | What does this app need? | Back to an earlier day | Sign in to your VPN |
| :-: | :-: | :-: | :-: |
| ![What was blocked and why](docs/why.png) | ![The app asks whether it works now](docs/find.png) | ![Settings saved on the last days](docs/days.png) | ![Choosing a VPN service](docs/services.png) |

### Use the VPN you already pay for

Tap **+** on the VPNs tab and choose NordVPN, Surfshark, Proton VPN, Mullvad, PureVPN, IPVanish, Windscribe, IVPN or AirVPN. The service's own
site opens in *your browser*, so this app never sees your password. The app tells you which buttons to press there, and you import the file you
get. Anything else that hands out a WireGuard file works too: QR code, file or paste.

With Surfshark, NordVPN, Mullvad, IVPN, Windscribe and AirVPN you do this once. After that, tap *Change server* and pick a city, with how busy it
is where the service says so. Your apps and websites stay on that line. One file is enough because these services accept the key in it on all of
their servers, and publish the list of these. The app gets that list without your account or your key, and changes only the server. For Proton
VPN, PureVPN and IPVanish we know of no list that an app may use without your password, so there you bring one file for each place. ExpressVPN,
CyberGhost and Private Internet Access do not offer such a file on their websites, so they cannot be used here.

One VPN can also run through another. If the one in between is down, your VPN waits, unless you allow it to connect directly.

### Block ads and trackers

More than 40 lists from HaGeZi, OISD, AdGuard, Steven Black, 1Hosts and NoCoin, or any list of your own. They come straight from their makers,
and the phone does the matching itself. You can turn on several: a name is blocked if one of them has it. The app looks for new versions of your
lists once a week, or daily, monthly or never if you choose that. It does so while the phone charges on Wi-Fi, and downloads only what has
changed. *Update now* does it at once.

19 of them also come in an **Optimized** version, among them all the big ad lists. That is the same list cut short, not several lists merged into
one. Most entries on a big blocklist are names nobody ever looks up, so the phone keeps only those that match the most looked-up names and the most
visited sites, at most a fifth of the list. Once a day it adds what your own apps looked up and only the full list would have blocked, if the DNS
log is on. Five examples:

| | Entries | Optimized | Still blocks, weighted by real traffic |
| --- | --: | --: | --: |
| HaGeZi Pro | 240,229 | 25,668 | 99.5% |
| HaGeZi Pro++ | 280,041 | 33,291 | 99.5% |
| OISD Big | 219,372 | 11,225 | 99.8% |
| AdGuard | 209,610 | 11,142 | 99.5% |
| HaGeZi NSFW | 314,143 | 25,968 | 95.1% |

That is measured with DNS lookup rankings that were not used to pick the entries. The catch: rarely visited sites can slip through. Use the full
list where that matters, such as on a child's phone. The same idea for routers, updated every night, is in
[optimized-blocklist](https://github.com/mmkaya-ui/optimized-blocklist).

### At home and on the road

- **AdGuard Home or Pi-hole, also when you are out.** If your router filters DNS, the phone uses it at home and reaches it through your home VPN
  when you are away. If the router does not answer, your usual DNS server takes over, unless you forbid that.
- **Trusted places.** Name your own Wi-Fi networks. In those, traffic goes out directly; on mobile data and in every other Wi-Fi it goes
  through the VPN. A Wi-Fi whose name Android does not reveal counts as a strange one.
- **Lend someone your VPN.** This opens a separate Wi-Fi network whose guests can reach the internet only through the VPN you picked. No root.
  Guests have to type in a proxy, and apps that ignore proxies stay offline.

| Blocklists, cut down | Your router's DNS, anywhere | Share a VPN | Coming from Rethink |
| :-: | :-: | :-: | :-: |
| ![Blocklists](docs/blocklists.png) | ![Home DNS](docs/home.png) | ![Sharing a VPN as a Wi-Fi network](docs/share.png) | ![Moving over from Rethink in three steps](docs/move.png) |

<details>
<summary><b>And the smaller things</b></summary>

- **Update watch.** An app was updated on Tuesday and talks to two companies it never talked to before. Lanefork works that out from the log on
  your phone and tells you who they are.
- **Rule packs.** Send the ready sets for Netflix, YouTube, Spotify and others down one line, or give your own rules to someone as a QR code. A
  pack holds names of apps and websites, never keys or anything else of a VPN.
- **Move over from Rethink.** Your rules, VPNs and settings come along with a backup file from Rethink, in three steps.
- Share a page from your browser to Lanefork and pick a line for that website. A WireGuard file can be shared the same way.
- Take one of your VPNs to another device, as a WireGuard file or a QR code.
- Quick settings tiles for three VPNs, and six widgets, such as your lines, a pause, or the line of one app.
- A pause ends after 15 minutes, also when the phone sleeps or Android has closed the app in the meantime.
- The notification says which website is allowed for a while, and until when.
- `nflxvideo.net` is shown as Netflix. Known owners of cryptic addresses get their real names.
- A silent weekly note: how much was blocked, and who tried most often. One tap turns it off.
- A **?** next to the settings says what they do in plain words.
- An app you have just installed waits until its rules are known.
- "Block apps that are not in use" works without an accessibility service, which could read your whole screen.
- An idle VPN sends nothing, so the radio can sleep. I have not measured yet how much battery that saves.

**Which rule wins?** This app + domain, then this app + IP, then all apps + domain, then all apps + IP. An exact name beats a wildcard, and a
narrow wildcard beats a wide one.

</details>

## Install

You need a phone with Android 7 or newer and a 64-bit ARM chip, which is nearly every phone of the last years. The app is developed with Pixels
and Android 17 in mind.

1. Download the APK from the [latest release](https://github.com/mmkaya-ui/lanefork/releases/latest) and open it.
2. Allow the VPN when Android asks.
3. In Android's settings, make it the *Always-on VPN* and turn on *Block connections without VPN*. Without this, traffic can leak while the app
   itself is not running.

The app does not update itself. Once a week it asks GitHub whether there is a newer version and tells you; you can turn that off under "More".
Install a new version over the old one, and your settings, VPNs and rules stay.

It sits next to the original Rethink without touching it (its app id is `mmkaya.app.multivpn`), but Android runs only one VPN app at a time.

**This page describes the whole app, the one you get here.** An edition for Google Play is in preparation. Google does not want VPN apps to touch
the ads of others, so that one has no lists and no preset DNS servers against ads and trackers. It also has no rules by Wi-Fi name, as these
need your location in the background. It is a separate app, `mmkaya.app.lanefork`, and never replaces this one.

## Compared with Rethink

Lanefork 0.93 next to [Rethink's code of 29 December 2026](https://github.com/celzero/rethink-app/tree/56a8d28a3). Every row was checked in the
code of both.

| | Rethink | Lanefork 0.93 |
| --- | --- | --- |
| You can choose a VPN for | Apps | Apps, websites, IP addresses and whole subnets |
| Changing the VPN that carries everything | The old one is switched off, then the new one on. Connections made in between can go outside | The new one takes over in the same step |
| Changing the VPN in between, when one runs through another | The old one is removed first. Until the next one is set, your VPN reaches its server directly and shows it your real address | The next one takes over in one step. If it does not work, the old one stays |
| The network engine cannot be restarted | The VPN is switched off | Nothing is let out while the app tries again. It gives up after several failures, but never while a kill switch is on |
| WireGuard files with your private keys | Stored as plain text in the app's own folder | Stored encrypted |
| Backup file | Not encrypted | Encrypted with AES-256 if you give it a password |
| Screenshots of pages with a private key | Possible | Blocked |
| Checking your setup | A simulator shows which rule would apply to a connection | The same simulator, a leak test that shuts each VPN for a moment and tries to get through, and a constant check of the way each connection took |
| At first, names are looked up at | Rethink's own DNS | [Quad9](https://quad9.net), a non-profit in Switzerland. Change it to anything |
| Servers of the maker | Used for its DNS, blocklists and update checks | None. The code for them is out of the app and out of the engine |
| Accounts and purchases | Rethink Plus | None |
| Crash reports | Go to the developers in the Play Store version | Stay on the phone until you share them |

**When Rethink is the better choice**

- **You want something proven.** Rethink has been used by many people for years. Lanefork has not.
- **You have Android TV, or a phone or tablet without a 64-bit ARM chip.** Lanefork does not run on either.
- **You want updates to arrive by themselves.** Rethink is on Google Play and F-Droid. Here you download each version yourself.
- **You want an open-source licence**, or a VPN service from the makers of the app. Lanefork's source can be read, but it is
  [proprietary](LICENSE).

I have not measured speed or battery of the two side by side, so there is no claim about that here.

<details>
<summary><b>Bugs of the original that are fixed here</b></summary>

- Some name lookups and connections of one app went through the VPN of another, pings through a VPN were never answered, a VPN that runs through
  another one talked to its server directly for some seconds after the start, and soon after each start nothing went through a WireGuard VPN for
  about three seconds. Found by the [leak test](leaktest/README.md#what-it-has-found-so-far), fixed in 0.91.
- A VPN routed through another VPN was forgotten after a restart.
- "Cloudflare Family" over TLS used the addresses of the unfiltered server.
- A crash while saving could destroy a VPN config.
- With no usable proxy, the engine reported the wrong DNS error.
- Radio buttons, checkboxes and switches kept a leftover mark after you changed your mind.
- Android's "expanded dark theme" turned highlights inside out.
- Cut-off words, unfilled placeholders and touching buttons on small phones or with large text.

</details>

## What it cannot do

- **Android itself has gaps that no VPN app can close.** On Android 16 an app can get a small packet past the VPN. The leak test page in the app
  explains it and how to switch it off with a computer.
- **Nothing protects you while the app itself is not running**, except Android's own *Block connections without VPN*. See [Install](#install).
  Even then Android looks up names outside, so your provider can see which site an app wants to open until the VPN app is back.
- **Google Play services can go around every VPN**, even with that setting on, and so can other apps with special rights that came with the
  phone. [Google calls this intended](https://issuetracker.google.com/issues/250529027). The [leak test](leaktest/results.md) caught Play
  services doing it.
- **Pings cannot follow the rule of an app**, because Android does not tell a VPN app whose ping it is. They go where everything else goes, and
  not outside while an app has to wait for its VPN.
- **Android's normal hotspot and USB tethering** bypass every VPN app unless the phone is rooted. That is why "Share a VPN" exists.
- **Some pages load parts from other addresses.** If you send a website down another line and something is missing there, "Why is this not
  working?" helps you find the address.
- **Two websites on one IP address** can be mixed up. "Advanced DNS filtering" in the DNS settings tells them apart.
- **Notifications** of apps behind a VPN can be late, because idle VPNs stay silent. You can turn that saving off.
- **A backup file** holds your VPN keys, so that another phone can restore it. Give it a password: without one, the keys are in there in plain
  text.

## What it connects to

- The DNS server, VPNs and blocklists you pick. The DNS server, at first Quad9, sees the names your apps look up, such as those of websites.
- Mullvad's public checker, when you tap to see your public IP address.
- Quad9, for one address through each of your VPNs, when you start the leak test.
- A VPN service, for its list of servers, when you tap *Change server*. Without your account and without your key.
- GitHub, once a week, for the number of the latest version.
- A few well-known addresses, such as those of Google and Cloudflare, if the DNS server stops answering or if you turn on connection checks, to
  see whether the internet is there.

That is the whole list, and [PRIVACY.md](PRIVACY.md) has it in detail.

## Versions

**New in 0.93**

- **The About page shows the licences**: Lanefork's own, and those of every library in it. Until 0.92 it said there that the app is under
  Apache 2.0. That is the licence of the parts from Rethink, not of Lanefork.

**New in 0.92**

- **A home screen that shows where everything goes.** The phone in the middle, a coloured line to each VPN, and on it what runs there. A line
  that is down is broken and red.
- **One colour for each VPN**, the same on the home screen, in the lists, on the page of an app and in the widgets.
- **A line for an app, chosen on its own page**, and a page "Activity" that shows the last 24 hours and which line each connection took.
- **Six widgets**: your lines, on and off, how much was blocked, changing the line, a pause, and the line of one app.
- **Six languages besides English**: Turkish, German, French, Spanish, and Portuguese of Brazil and of Portugal. Other languages come from
  Rethink and are translated in part.
- **A VPN whose server never answers** is shown as down. 0.91 said that it runs.
- **Android 7 is needed.** 0.91 installs on Android 6, but can close by itself there.

**0.91** brought the [leak test](leaktest/README.md) that records every packet, and fixes the faults it found in 0.90. If you have 0.90, please
update. **0.90** closed the gap when changing VPNs, and brought passwords for backups. The
[release page](https://github.com/mmkaya-ui/lanefork/releases/latest) has the whole list, for older versions as well.

## Read it, build it, check it

| Folder | What it holds |
| --- | --- |
| [app](app) | The Android app, in Kotlin and Jetpack Compose. Files that came from Rethink and were changed say so at the top |
| [engine](engine) | The network engine: what was changed in Firestack, which is written in Go, and the script that builds it |
| [leaktest](leaktest) | The leak test from the outside: two VPN servers in Go, a recorder, and thirteen checks |
| [scripts](scripts) | The comparison of the published app with its source, the ranking behind the Optimized lists, and the pictures on this page |

The [licence](LICENSE) allows you to build the app in order to check the published one. You need JDK 17 or newer and Android SDK 37.

```bash
./gradlew :app:assembleFdroidFullRelease
```

**The same source gives the same app**, apart from the signature. Check out the commit that the release names, build it, and compare:

```bash
python3 scripts/same_app.py the-published.apk app/build/outputs/apk/fdroidFull/release/app-fdroid-full-arm64-v8a-release-unsigned.apk
```

<details>
<summary><b>For my own releases</b></summary>

To sign, put `keystore.properties` in the root folder and never commit it:

```properties
storeFile=/full/path/your-key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Raise `VERSION_CODE` in `gradle.properties` for each update. Android only accepts an update signed with the same key. The edition for Google
Play is `:app:bundlePlayFullRelease`. The network engine has its own build script in [engine](engine), and
[scripts/blocklists/build_popular.py](scripts/blocklists/build_popular.py) makes the ranking behind the Optimized lists.

</details>

## Licence

**Lanefork is proprietary. All rights reserved.** You can read the source and use the published app privately. Copying, changing, sharing
or reusing any of it, in whatever project, needs written permission first, and credit in any case. See [LICENSE](LICENSE).

Two parts belong to others and stay under their own licences: the code that comes from Rethink
([Apache License 2.0](licenses/Apache-2.0.txt)) and the network engine, including the changes made to it here
([Mozilla Public License 2.0](licenses/MPL-2.0.txt)). [NOTICE](NOTICE) names everyone whose work is in here, and
[this list](licenses/LIBRARIES.txt) has every library with its licence.

Thank you to [celzero](https://github.com/celzero) and everyone who built Rethink. This is an independent project, not affiliated with
or endorsed by them, or by any VPN service named here.
