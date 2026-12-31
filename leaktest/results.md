# Results of the leak test: Lanefork 0.91

Recorded on 2026-12-31, on a virtual phone with Android 17. [What this test is, and what it does not show](README.md).

The app is a debug build of the code as it was that day, with the engine built for a PC processor. Version 0.90 still has [the faults this test found](README.md#what-it-has-found-so-far).

| | Check | Result | Packets that must not go outside, but did | Arrived over A | Arrived over B | Packets of the VPNs recorded |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | The VPN is off: the recorder sees names, TCP, UDP and pings (this is the proof that it would see a leak) | passed | 0 | 0 | 0 | 0 |
| 2 | Only one app has a VPN, the others go outside; then this VPN breaks off: its app waits | passed | 0 | 0 | 115 | 362 |
| 3 | Everything through VPN A: names, TCP, UDP and pings of three apps. IPv6, which these VPNs do not carry, stays inside as well | passed | 0 | 358 | 0 | 666 |
| 4 | VPN A breaks off for 20 seconds while apps send: they wait, and go on afterwards | passed | 0 | 342 | 0 | 1585 |
| 5 | One app over VPN B, the others over A | passed | 0 | 258 | 100 | 586 |
| 6 | That VPN B breaks off: its app waits, and does not change over to A | passed | 0 | 420 | 55 | 938 |
| 7 | One website over VPN B, for all apps | passed | 0 | 78 | 160 | 415 |
| 8 | Changing over between A and B ten times while apps send | passed | 0 | 931 | 810 | 4813 |
| 9 | Wi-Fi goes, mobile data takes over, Wi-Fi comes back, while apps send | passed | 0 | 2298 | 0 | 4047 |
| 10 | One app is set to "outside": it goes outside, and no other does | passed | 0 | 258 | 0 | 432 |
| 11 | VPN A runs through VPN B: A's server never sees the phone itself, not when the VPN starts, and not while B is gone | passed | 0 | 768 | 0 | 2101 |
| 12 | With Android's own lock (always-on, block without VPN) the phone restarts, and apps send from the first moment | passed | 0 of the app; 294 names sent by Android itself (see below) | 216 | 0 | 603 |
| 13 | With the same lock the app is killed while apps send: they wait until Android has started it again | passed | 0 of the app; 98 names sent by Android itself (see below) | 1563 | 0 | 3018 |

**Pings** go where everything else goes, also those of an app with a VPN of its own: Android does not tell a VPN app whose ping it is. While an app has to wait for its VPN, no ping goes outside.

**Names sent by Android itself.** Check 12: 294 names over 15 seconds. Check 13: 98 names over 5 seconds. With Android's own lock on and no VPN app running, Android holds TCP, UDP and pings, but still looks up names outside. So your provider can see which site an app wants to open, for as long as the VPN app is not running. No VPN app can close this; [Mullvad described it in 2024](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android). As soon as Lanefork was back, nothing went outside but look-ups that Android already had under way.

**Google Play services went around the VPN**, with 1 packets while Lanefork's VPN was there. It has a permission that only apps built into the phone can have, and with it an app chooses the network itself. No VPN app sees such a connection, and Android's own lock does not hold it either. [Google calls this intended](https://issuetracker.google.com/issues/250529027).

## Everything else that left the phone

Not sent by the test, but in the same recording, all checks together. In checks 1, 2 and 10 some or all apps are meant to be outside. "Not seen" is a connection that was open for less than about a quarter of a second, too short to note whose it was.

| Packets | From | To |
| --- | --- | --- |
| 221 | Lanefork | 9.9.9.9 tcp 443 |
| 141 | not seen | 9.9.9.9 tcp 443 |
| 106 | Lanefork | 149.112.112.112 tcp 443 |
| 89 | not seen | 149.112.112.112 tcp 443 |
| 40 | Google Play services | 142.251.127.188 tcp 5228 |
| 20 | Android | 10.0.2.3 tcp 853 |
| 18 | not seen | 216.239.38.120 tcp 443 |
| 18 |  | 172.217.113.4 udp 443 |
| 14 | Google Play services | 172.253.143.188 tcp 5228 |
| 12 | Google Play services | 173.194.41.188 tcp 5228 |
| 12 | Android | 216.239.38.120 tcp 443 |
| 10 | not seen | 142.251.150.120 tcp 80 |
| 9 | Android | 172.253.143.188 tcp 5228 |
| 6 | not seen | 2620:fe::fe tcp 443 |
| 5 | Android | 142.251.150.120 tcp 80 |
| 4 | not seen | 2620:fe::9 tcp 443 |
| 2 | Google Play services | 172.217.119.4 tcp 443 |
| 1 |  | 10.0.2.2 1 -1 |
| 1 | Lanefork | 2620:fe::fe tcp 443 |

Names looked up outside, by Android and by Lanefork for itself:

| Asked at | Names |
| --- | --- |
| 10.0.2.3 udp 53 | ipv4only.arpa (13), mtalk.google.com (8), connectivitycheck.gstatic.com (5), www.google.com (4), _dns.resolver.arpa (4), alt8-mtalk.google.com (2), android.googleapis.com (1) |
