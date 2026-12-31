# Leak test

Does anything get past the VPN? This test answers it by recording, not by asking the app.

**[Results](results.md)**

## How it works

- A virtual Android phone runs the real app with the real network engine.
- Two WireGuard servers, **A** and **B**, run on the computer. Behind each is a small made-up internet that
  answers everything and writes down what arrived.
- Three "apps" on the phone (the user numbers of Chrome, YouTube and the shell) send name lookups, TCP, UDP, pings
  and IPv6 four times a second. Every packet carries a mark: which check, which app.
- `tcpdump` records everything that leaves the phone over Wi-Fi and over mobile data. The app has no say in this.
- For the test, Lanefork uses the network's own name server, which is asked without encryption. So the recording shows
  each name that goes outside. Next to it, the test notes which app each connection belongs to.

A marked packet in the recording that is not inside one of the two VPNs has leaked, and the check has failed. The
servers show whether it arrived at the *right* VPN.

The first check runs without a VPN and must find the traffic. A recorder that finds nothing there would prove
nothing later. For all others, the recording must contain the packets of the VPN itself.

## What it does not show

- It is a virtual phone. A real one has its maker's changes to Android, and its own radio.
- The engine is built from the same source as the one in the app, but for a PC processor. The app is a debug build.
- Android keeps some traffic outside every VPN, even with its own lock on: its check whether a network has internet,
  and what apps with special rights send, Google Play services among them.
  [Google calls this intended](https://issuetracker.google.com/issues/250529027). The results list everything that left
  the phone, also what has nothing to do with the test.
- While no VPN app is running, Android still looks up names outside, even with its own lock on. Look-ups that are under way
  when a VPN comes or goes end up outside as well, so names within half a second of that moment count as Android's. The
  longest seen was 0.35 seconds, right after the phone had started. The
  results count all of these separately. Mullvad [described this](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android)
  in 2024, and no VPN app can close it.
- Pings cannot follow the rule of an app, because Android does not tell a VPN app whose ping it is. They go where
  everything else goes. While an app has to wait for its VPN, they do not go outside.
- When a VPN app has to rebuild its connection to Android, Android has no route for some milliseconds, and packets
  can go outside. No app can prevent that, only Android's own lock: *Settings → Network → VPN → Always-on* and
  *Block connections without VPN*. With the lock on, a rebuild takes between a tenth and a half of a second, in which Android may send
  names outside, as above. Lanefork avoids rebuilding where it can.

## What it has found so far

All of this is in version 0.90, and fixed in the code since. The fifth was ours, the others are in Rethink's code too
([as of 29 December 2026](https://github.com/celzero/rethink-app/tree/56a8d28a3)).

| Found | What happened | Now |
| --- | --- | --- |
| Names at the wrong VPN | With one app over VPN B, not set to wait for it, and the rest over A, about half of the app's name lookups went through A | The lookup goes through the VPN of the app that asks |
| Connections of the wrong app | When Android could not say at once whose connection it was, the app that had last talked to the same address was assumed, with its VPN | Android is asked in every way it allows first, and nothing is assumed when several apps used that address |
| Lookups of the wrong app | The engine held an answered lookup for two minutes. When another app got its port number, that app counted as the first. About 1 in 100 at the pace of this test | It is let go of after a quarter of a second |
| Pings | Through a VPN they were sent in a wrong form and never answered. With a VPN for one app only, that app's pings went outside | They arrive, and stay inside while an app has to wait for its VPN |
| A VPN for one app did not wait | Turned on for one app in the simple view, it let that app outside when it broke off, although "wait" was chosen | It waits |
| Gaps of 10 to 40 milliseconds | Soon after the start, Android was given a second tunnel in the place of the first: because the packets had to be smaller, or because the network had been reported while the first was being made. Packets got out in between | The first tunnel has the right size, also for a VPN that runs through another, and stays if it suits the network |
| One VPN through another | For about 25 seconds after VPN A was put behind B, and for about 12 seconds after each start, A still talked to its server directly, which saw the phone's real address. With B down, A tried it directly, too | A waits until it runs through B, and while B is down. The user can switch the waiting off |
| Built twice at the start | With Android's lock on, the app learned of the lock only once it ran. It then took its new tunnel down and built it again, sometimes twice, and in between Android sent names outside | It remembers the lock and builds the tunnel once. Only the first start after you turn the lock on still builds it twice |
| A pause after the start | Some seconds after a start the engine was told the packet size of the VPNs as that of the network. It took this for another network and restarted every WireGuard. Nothing got out, but nothing went through for about three seconds, and every VPN was then 80 bytes smaller than it had to be | It is told the size of the network |

## Run it yourself

Needed: the Android SDK with an emulator, a system image that allows `adb root` (Android 17, x86_64, without Play
Store), Go, Python 3, and the engine built for x86_64 (see [engine](../engine/README.md)).

```
cd leaktest/server && go build -o leakserver . && ./leakserver &
./gradlew -PleakTestEngine=/path/to/engine-x86_64.aar :app:assembleFdroidFullDebug :app:assembleFdroidFullDebugAndroidTest
adb install -r -g app/build/outputs/apk/fdroidFull/debug/app-fdroid-full-x86_64-debug.apk
adb install -r app/build/outputs/apk/androidTest/fdroidFull/debug/app-fdroid-full-debug-androidTest.apk
python leaktest/run.py adb emulator-5554 /tmp/leaktest 0.90
```

It takes about ten minutes, erases the app's data on that phone, and restarts the phone once. `ONLY=2,5` runs only
these checks. If the emulator cannot take a restart from inside, put the command that starts it into `EMULATOR`: the
test then switches the phone off and on itself.

| File | What it is |
| --- | --- |
| `run.py` | the checks, and the reading of the recording |
| `load.sh` | what each app sends |
| `phone/` | lets `run.py` press the app's buttons |
| `server/` | the two VPN servers |
