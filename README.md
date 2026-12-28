# Rethink Multi

A private build of [Rethink DNS + Firewall + VPN](https://github.com/celzero/rethink-app) for Android, with more
control over what goes through which WireGuard VPN. Based on Rethink v059, commit `26c9c49`.

It has its own app id, `com.celzero.bravedns.multivpn`, so it installs next to the original. Android runs only one VPN
app at a time, so only one of the two can be on.

## What Rethink already does

Several WireGuard VPNs at once, a VPN per app, a kill switch per VPN and one for everything, VPNs only on mobile data or
on chosen Wi-Fi networks, one VPN inside another, import by QR code and file, block and trust rules, logs.

## What this build adds

| Feature | Where |
| --- | --- |
| **A VPN per address.** A domain, `*.wildcard`, IP address or subnet can go only through chosen VPNs, always outside them, or never through chosen ones, for one app or all apps. Its DNS lookups follow the same path. | Details of a domain or IP rule; "VPN…" when adding one; the IP and domain sheets in an app's details |
| **Kill switch per address.** An address set to a VPN is blocked while that VPN cannot be used, also after the VPN is deleted. Can be turned off per address. | Same place |
| **Kill switch per app.** | App details, "Only through VPN" |
| **Paste a config.** | VPN list, + |
| **Ignore keepalive in configs.** On by default, so idle VPNs send nothing and the radio can sleep. | Network settings |
| **Share a VPN without root.** A local-only hotspot without internet, plus an HTTP and SOCKS5 proxy that lead only into the chosen VPN. | VPN list, + , "Share a VPN" |

Which rule wins: this app + domain, this app + IP, all apps + domain, all apps + IP. Exact names beat wildcards and
narrow wildcards beat wide ones.

## Limits

- Android does not send its normal Wi-Fi hotspot or USB tethering through any VPN app without root. "Share a VPN" is the
  way around it; guests have to enter the proxy by hand, and apps that ignore the proxy setting stay offline.
- Several sites can share one IP address. "Advanced DNS filtering" in the DNS settings tells them apart exactly.
- With keepalive ignored, notifications of apps behind a VPN may come late, and the phone cannot be reached from the VPN's
  side while idle.
- Set the app as Always-on VPN with "Block connections without VPN" in Android's settings, so that nothing leaks while
  the app itself is not running.
- Rethink's rule "Block when the app is not in use" is left out. It needs an accessibility service, and Google Play
  Protect refuses to install apps from outside a store that have one.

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

## License

Apache License 2.0, as the original; see [LICENSE](LICENSE). Rethink is made by [celzero](https://github.com/celzero);
this build is not affiliated with them. Its network engine, [firestack](https://github.com/celzero/firestack), is
unchanged and licensed under MPL 2.0.
