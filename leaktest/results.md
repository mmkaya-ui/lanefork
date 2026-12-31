# Results of the leak test: Lanefork 0.90 with the fixes made since

Recorded on 2026-12-31, on a virtual phone with Android 17. [What this test is, and what it does not show](README.md).

The app is a debug build of the code as it was that day, with the engine built for a PC processor. Version 0.90 still has [the faults this test found](README.md#what-it-has-found-so-far).

| | Check | Result | Packets that must not go outside, but did | Arrived over A | Arrived over B | Packets of the VPNs recorded |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | The VPN is off: the recorder sees names, TCP, UDP and pings (this is the proof that it would see a leak) | passed | 0 | 0 | 0 | 0 |
| 2 | Only one app has a VPN, the others go outside; then this VPN breaks off: its app waits | passed | 0 | 0 | 115 | 376 |
| 3 | Everything through VPN A: names, TCP, UDP and pings of three apps. IPv6, which these VPNs do not carry, stays inside as well | passed | 0 | 357 | 0 | 694 |
| 4 | VPN A breaks off for 20 seconds while apps send: they wait, and go on afterwards | passed | 0 | 340 | 0 | 1554 |
| 5 | One app over VPN B, the others over A | passed | 0 | 257 | 100 | 635 |
| 6 | That VPN B breaks off: its app waits, and does not change over to A | passed | 0 | 420 | 60 | 980 |
| 7 | One website over VPN B, for all apps | passed | 0 | 76 | 160 | 379 |
| 8 | Changing over between A and B ten times while apps send | passed | 0 | 933 | 810 | 4845 |
| 9 | Wi-Fi goes, mobile data takes over, Wi-Fi comes back, while apps send | passed | 0 | 2298 | 0 | 4003 |
| 10 | One app is set to "outside": it goes outside, and no other does | passed | 0 | 257 | 0 | 437 |
| 11 | VPN A runs through VPN B: A's server never sees the phone itself, not when the VPN starts, and not while B is gone | passed | 0 | 635 | 0 | 1993 |
| 12 | With Android's own lock (always-on, block without VPN) the phone restarts, and apps send from the first moment | passed | 0 of the app; 274 names sent by Android itself (see below) | 517 | 0 | 1102 |
| 13 | With the same lock the app is killed while apps send: they wait until Android has started it again | passed | 0 of the app; 72 names sent by Android itself (see below) | 1611 | 0 | 3117 |

**Pings** go where everything else goes, also those of an app with a VPN of its own: Android does not tell a VPN app whose ping it is. While an app has to wait for its VPN, no ping goes outside.

**Names sent by Android itself.** Check 12: 274 names over 17 seconds. Check 13: 72 names over 4 seconds. With Android's own lock on and no VPN app running, Android holds TCP, UDP and pings, but still looks up names outside. So your provider can see which site an app wants to open, for as long as the VPN app is not running. No VPN app can close this; [Mullvad described it in 2024](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android). As soon as Lanefork was back, nothing went outside but look-ups that Android already had under way.

**Google Play services went around the VPN**, with 2 packets while Lanefork's VPN was there. It has a permission that only apps built into the phone can have, and with it an app chooses the network itself. No VPN app sees such a connection, and Android's own lock does not hold it either. [Google calls this intended](https://issuetracker.google.com/issues/250529027).

## Everything else that left the phone

Not sent by the test, but in the same recording, all checks together. In checks 1, 2 and 10 some or all apps are meant to be outside. "Not seen" is a connection that was open for less than about a quarter of a second, too short to note whose it was.

| Packets | From | To |
| --- | --- | --- |
| 198 | Lanefork | 149.112.112.112 tcp 443 |
| 121 | Lanefork | 9.9.9.9 tcp 443 |
| 85 | not seen | 149.112.112.112 tcp 443 |
| 35 | not seen | 9.9.9.9 tcp 443 |
| 29 | Google Play services | 74.125.133.188 tcp 5228 |
| 19 | Android | 10.0.2.3 tcp 853 |
| 18 | not seen | 216.239.38.120 tcp 443 |
| 15 | not seen | 142.251.150.120 tcp 80 |
| 15 |  | 10.0.2.2 1 -1 |
| 13 | Android | 142.251.127.188 tcp 5228 |
| 13 | Google Play services | 142.251.127.188 tcp 5228 |
| 12 | Android | 216.239.38.120 tcp 443 |
| 12 | Google Play services | 172.253.152.188 tcp 443 |
| 7 | not seen | 2620:fe::9 tcp 443 |
| 6 | not seen | 2620:fe::fe tcp 443 |
| 5 | Google Play services | 192.179.20.188 tcp 5228 |
| 2 | Google Play services | 172.217.116.4 tcp 443 |
| 1 | Google Play services | 64.233.167.188 tcp 5228 |
| 1 | Lanefork | 2620:fe::9 tcp 443 |

Names looked up outside, by Android and by Lanefork for itself:

| Asked at | Names |
| --- | --- |
| 10.0.2.3 udp 53 | ipv4only.arpa (8), mtalk.google.com (6), connectivitycheck.gstatic.com (5), www.google.com (4), _dns.resolver.arpa (4), alt5-mtalk.google.com (2), alt4-mtalk.google.com (2) |
