# Results of the leak test: Lanefork 0.90 with the fixes made since

Recorded on 2026-12-31, on a virtual phone with Android 17. [What this test is, and what it does not show](README.md).

The app is a debug build of the code as it was that day, with the engine built for a PC processor. Version 0.90 still has [the faults this test found](README.md#what-it-has-found-so-far).

| | Check | Result | Packets that must not go outside, but did | Arrived over A | Arrived over B | Packets of the VPNs recorded |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | The VPN is off: the recorder sees names, TCP, UDP and pings (this is the proof that it would see a leak) | passed | 0 | 0 | 0 | 0 |
| 2 | Only one app has a VPN, the others go outside; then this VPN breaks off: its app waits | passed | 0 | 0 | 114 | 370 |
| 3 | Everything through VPN A: names, TCP, UDP and pings of three apps. IPv6, which these VPNs do not carry, stays inside as well | passed | 0 | 358 | 0 | 708 |
| 4 | VPN A breaks off for 20 seconds while apps send: they wait, and go on afterwards | passed | 0 | 344 | 0 | 1588 |
| 5 | One app over VPN B, the others over A | passed | 0 | 257 | 100 | 599 |
| 6 | That VPN B breaks off: its app waits, and does not change over to A | passed | 0 | 420 | 60 | 949 |
| 7 | One website over VPN B, for all apps | passed | 0 | 76 | 160 | 424 |
| 8 | Changing over between A and B ten times while apps send | passed | 0 | 926 | 817 | 4845 |
| 9 | Wi-Fi goes, mobile data takes over, Wi-Fi comes back, while apps send | passed | 0 | 2293 | 0 | 4056 |
| 10 | One app is set to "outside": it goes outside, and no other does | passed | 0 | 257 | 0 | 441 |
| 11 | VPN A runs through VPN B: A's server never sees the phone itself, not when the VPN starts, and not while B is gone | passed | 0 | 874 | 0 | 2614 |
| 12 | With Android's own lock (always-on, block without VPN) the phone restarts, and apps send from the first moment | passed | 0 of the app; 254 names sent by Android itself (see below) | 528 | 0 | 1107 |
| 13 | With the same lock the app is killed while apps send: they wait until Android has started it again | passed | 0 of the app; 70 names sent by Android itself (see below) | 1623 | 0 | 3075 |

**Pings** go where everything else goes, also those of an app with a VPN of its own: Android does not tell a VPN app whose ping it is. While an app has to wait for its VPN, no ping goes outside.

**Names sent by Android itself.** Check 12: 254 names over 16 seconds. Check 13: 70 names over 4 seconds. With Android's own lock on and no VPN app running, Android holds TCP, UDP and pings, but still looks up names outside. So your provider can see which site an app wants to open, for as long as the VPN app is not running. No VPN app can close this; [Mullvad described it in 2024](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android). As soon as Lanefork was back, nothing went outside but look-ups that Android already had under way.

**Google Play services went around the VPN**, with 6 packets while Lanefork's VPN was there. It has a permission that only apps built into the phone can have, and with it an app chooses the network itself. No VPN app sees such a connection, and Android's own lock does not hold it either. [Google calls this intended](https://issuetracker.google.com/issues/250529027).

## Everything else that left the phone

Not sent by the test, but in the same recording, all checks together. In checks 1, 2 and 10 some or all apps are meant to be outside. "Not seen" is a connection that was open for less than about a quarter of a second, too short to note whose it was.

| Packets | From | To |
| --- | --- | --- |
| 157 | not seen | 149.112.112.112 tcp 443 |
| 105 | Lanefork | 9.9.9.9 tcp 443 |
| 63 | Lanefork | 149.112.112.112 tcp 443 |
| 57 | not seen | 9.9.9.9 tcp 443 |
| 35 | Google Play services | 108.177.15.188 tcp 5228 |
| 21 |  | 172.217.112.4 udp 443 |
| 20 | Android | 216.239.38.120 tcp 443 |
| 18 | Android | 10.0.2.3 tcp 853 |
| 16 |  | 172.217.115.4 udp 443 |
| 16 |  | 172.217.116.4 udp 443 |
| 14 | Google Play services | 192.178.158.188 tcp 443 |
| 13 | not seen | 2620:fe::9 tcp 443 |
| 13 | Google Play services | 64.233.167.188 tcp 5228 |
| 13 | Google Play services | 192.178.228.188 tcp 443 |
| 13 | not seen | 2620:fe::fe tcp 443 |
| 12 | Google Play services | 108.177.125.188 tcp 5228 |
| 10 | not seen | 142.251.150.120 tcp 80 |
| 9 | not seen | 216.239.38.120 tcp 443 |
| 9 | Android | 64.233.167.188 tcp 5228 |
| 6 | Android | 142.251.150.120 tcp 80 |
| 1 | Google Play services | 172.253.158.188 tcp 5228 |
| 1 | Google Play services | 172.217.112.4 tcp 443 |
| 1 |  | 10.0.2.2 1 -1 |

Names looked up outside, by Android and by Lanefork for itself:

| Asked at | Names |
| --- | --- |
| 10.0.2.3 udp 53 | ipv4only.arpa (11), mtalk.google.com (6), connectivitycheck.gstatic.com (5), www.google.com (4), _dns.resolver.arpa (4), android.googleapis.com (2), voilatile-pa.googleapis.com (2), geomobileservices-pa.googleapis.com (2), alt3-mtalk.google.com (2), alt4-mtalk.google.com (2), alt7-mtalk.google.com (2) |
