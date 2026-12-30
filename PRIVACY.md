# Lanefork privacy policy

*Last changed: 30 December 2026. For the Android app Lanefork, in both editions: the whole app (`mmkaya.app.multivpn`) and the one for
Google Play (`mmkaya.app.lanefork`). Developer: mmkaya-ui.*

**In short: Lanefork has no servers, no accounts, no ads and no analytics. The developer receives no data from the app. The names that your
apps look up, such as those of websites, go to the DNS server you chose, at first Quad9.**

## What stays on your phone

- **Your VPN configurations and rules.** The configurations hold your private keys and are stored encrypted. They are never sent anywhere.
- **The log of connections and lookups.** It shows you which app talked to whom. At first, entries are deleted after one day. In the settings
  you can choose another time, from one hour to seven days, or turn the log off.
- **The list of your installed apps.** You need it to pick which app uses which VPN.
- **Technical logs and crash reports.** They leave the phone only if you share them yourself.

Android does not include the app's data in its cloud backup, nor when you move to a new phone. A backup that you make in the app is a file, and goes where you save it. Once a day the app also saves its settings for itself, so that you can go back to an earlier day: 7 copies, encrypted, in its private folder on this phone. You can turn this off under "More", "Back to an earlier day", which deletes them.

## What leaves your phone, and to whom

| When | What happens |
| --- | --- |
| Always while the app is on | Your traffic goes where you send it: directly to the internet, or encrypted through the VPN or proxy that you added |
| An app looks up a name | The name is asked at the DNS server you chose, at first [Quad9](https://quad9.net/privacy/policy/). For a few names, such as the sign-in page of a public Wi-Fi, the DNS server of the network you are in is asked. Lookups at Quad9 are normally encrypted, those at the server of a network usually are not |
| The DNS server does not answer | The app tries to reach one address each of Google and Cloudflare, to tell you whether the DNS server or the internet is down |
| You turn on blocklists | The app downloads the lists from GitHub, where their makers publish them, and looks for updates there. If you added a list of your own, it is downloaded from the address you entered |
| Once a week, only in the edition from GitHub | The app asks GitHub for the number of the latest version. It sends nothing about you or your phone. You can turn this off under "More", "New versions" |
| You tap *Change server* | The app asks that VPN's service for its public list of servers, without your account and without your key |
| You tap to see your public IP address | The app asks Mullvad's public checker |
| You start the leak test | The app asks Quad9 for one address through each of your VPNs |
| You turn on connection checks, or test them | The app checks whether a few public addresses can be reached, for example those of Cloudflare, Google, Mozilla or Let's Encrypt. You can change them |

Whoever answers such a request sees the IP address that it comes from, as with any visit to a website, and handles it under their own privacy
policy. Your VPN service sees what any VPN service sees. The app sells nothing, and shares nothing beyond
the connections in this table.

Google Play counts it as data "collected" and "shared" when an app sends it to another company, even if the developer never sees it. That is
why the app's page there lists "web browsing history": it means the lookups at the DNS server, and nothing else.

## Permissions

- **VPN.** This is what the app is for. Without it, it could not send apps through different VPNs. The edition for Google Play first shows
  on a screen of its own what is shared, and starts no VPN before you agree.
- **Installed apps.** To let you set a rule for each app.
- **Location.** The whole app asks for it only if you use rules by the name of a Wi-Fi, because Android ties that name to the location. The
  edition for Google Play has no such rules. On Android 12 and older, both ask before you share a VPN with guests, because Android requires it
  for opening a Wi-Fi. The app does not read or store where you are.
- **Usage access.** Only if you turn on *Block apps that are not in use*, so that the app knows which app is on the screen.
- **Camera.** Only to scan a QR code. **Notifications.** To show the status and warnings. **Nearby devices and local network.** To share a VPN
  with guests and to reach a DNS server at home.

## Deleting your data

You can delete the log in the app at any time. Removing the app from your phone deletes everything it stored. As the developer has no data
of yours, there is nothing else to delete.

## Children

The app is not made for children, and the developer receives no data from anyone.

## Changes and questions

Changes to this policy appear on this page, and its history shows every earlier version. For questions, open an
[issue on GitHub](https://github.com/mmkaya-ui/lanefork/issues). Issues are public, so do not post configurations, keys or logs there.
