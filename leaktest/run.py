# Copyright 2026 mmkaya-ui / Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without
# written permission, see LICENSE.
"""The leak test: real app, real engine, virtual phone. See README.md. usage: run.py <adb> <serial> <work folder> <version>"""
import base64, bisect, collections, json, os, shlex, shutil, socket, struct, subprocess, sys, time, urllib.request

ADB, SERIAL, WORK, VERSION = sys.argv[1:5]
HERE = os.path.dirname(os.path.abspath(__file__))
APP = 'mmkaya.app.multivpn'
PLAY, PLAY_NAME = 'com.google.android.gms', 'Google Play services'
CONTROL = 'http://127.0.0.1:8099'
WHO = {'chrome': 10170, 'youtube': 10178, 'shell': 2000}
TMP = '/data/local/tmp/leaktest'
MARGIN = 0.5


def adb(*a, wait=True, timeout=120):
    cmd = [ADB, '-s', SERIAL, *a]
    if not wait:
        return subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    return subprocess.run(cmd, capture_output=True, timeout=timeout).stdout.decode('utf-8', 'replace').strip()


def sh(line, **k):
    return adb('shell', line, **k)


def server(path):
    with urllib.request.urlopen(CONTROL + path, timeout=20) as r:
        return r.read().decode()


def order(*words):
    with socket.create_connection(('127.0.0.1', 9099), timeout=60) as s:
        s.sendall((' '.join(words) + '\n').encode())
        got = s.makefile().readline().strip()
    if got.startswith('error') or got in ('false', ''):
        raise RuntimeError(f'{words}: {got or "no answer"}')
    return got


def app_starts():
    """Installs nothing: starts the app with the lab's hand inside, and waits until it listens."""
    hand = adb('shell', f'am instrument -w -e class lanefork.leaktest.Lab {APP}.test/androidx.test.runner.AndroidJUnitRunner', wait=False)
    adb('forward', 'tcp:9099', 'localabstract:lanefork-leaktest')
    for _ in range(60):
        try:
            if order('hello') == 'hello':
                return hand
        except (OSError, RuntimeError):
            time.sleep(0.5)
    raise RuntimeError('the app does not answer: ' + (hand.stdout.read1().decode() if hand.poll() is not None else 'still running'))


class Load:
    """Traffic of some apps, all of it marked with the number of the check."""
    def __init__(self, check, who, rounds, domain='example.com'):
        self.jobs = []
        for w in who:
            port, number = mark(check, w)
            uid = WHO[w]
            self.jobs.append(adb('shell', f"su {uid},{uid},3003 sh {TMP}/load.sh c{check}-{w} {port} {rounds} {domain} {number}", wait=False))

    def end(self):
        for j in self.jobs:
            j.communicate(timeout=180)


def mark(check, who):
    k = list(WHO).index(who)
    return 1000 + check * 10 + k, check * 10 + k + 10  # below the 1420 of the tunnel: it is the size of the ping, too


# --- the recording ---

class Recorder:
    """Every packet on Wi-Fi and mobile data, and next to it whose connections there are and whether there is a VPN.
    Begins again when a card goes away or the phone restarts."""
    def __init__(self):
        self.starts, self.jobs = 0, []

    def start(self):
        self.starts += 1
        sh(f'mkdir -p {TMP}/rec; touch {TMP}/record')
        self.jobs = [adb('shell', f'i=0; while [ -e {TMP}/record ]; do tcpdump -i {c} -n -U -s 400 -w {TMP}/rec/{c}-{self.starts}-$i.pcap; '
                                  'i=$((i + 1)); sleep 0.1; done >/dev/null 2>&1', wait=False) for c in ('wlan0', 'eth0')]
        self.jobs.append(adb('shell', f'while [ -e {TMP}/record ]; do ss -tnpe | grep ino:; sleep 0.2; done '
                                      f'> {TMP}/owners-{self.starts}.txt 2>/dev/null', wait=False))
        # some 30 looks a second at Android's routing rules: the device of a VPN is there 40 to 200 ms before Android puts it in force.
        # A VPN that has come counts from the first look that finds it, one that has gone up to the last
        self.jobs.append(adb('shell', f'was=0; {{ echo at $EPOCHREALTIME 0; while [ -e {TMP}/record ]; do now=0; '
                                      'case "$(ip rule)" in *"lookup tun"[0-9]*) now=1;; esac; at=$EPOCHREALTIME; '
                                      '[ $now -gt $was ] && echo at $at 1; [ $now -lt $was ] && echo at $before 0; '
                                      f'was=$now; before=$at; sleep 0.01; done; }} > {TMP}/vpn-{self.starts}.txt 2>/dev/null', wait=False))

    def stop(self):
        sh(f'rm {TMP}/record; pkill tcpdump')
        for j in self.jobs:
            j.wait(30)

    def files(self):
        to = os.path.join(WORK, 'rec')
        shutil.rmtree(to, ignore_errors=True)
        adb('pull', f'{TMP}/rec', to)
        return sorted(os.path.join(to, f) for f in os.listdir(to))

    def owners(self):
        """{(own port, address, port): who}, and [(when, is there a VPN)]"""
        apps = {}
        for line in sh('cmd package list packages -U').splitlines():
            name, _, uid = line.removeprefix('package:').partition(' uid:')
            apps.setdefault(uid.split(',')[0], name)
        apps[apps_uid(apps, APP)], apps[apps_uid(apps, PLAY)] = 'Lanefork', PLAY_NAME
        whose, vpn = {}, []
        for i in range(1, self.starts + 1):
            for line in sh(f'cat {TMP}/vpn-{i}.txt {TMP}/owners-{i}.txt').splitlines():
                w = line.split()
                if w[:1] == ['at'] and len(w) == 3:
                    vpn.append((float(w[1]), w[2] != '0'))
                elif len(w) > 5 and 'timer:(timewait' not in line:  # one that is closed has lost its owner, and would count as Android's
                    uid = next((x[4:] for x in w if x.startswith('uid:')), '0')
                    there, port = address(w[4])
                    whose[address(w[3])[1], there, port] = apps.get(uid, uid) if int(uid) >= 10000 else 'Android'
        return whose, vpn


def apps_uid(apps, name):
    return next((u for u, n in apps.items() if n == name), name)


def address(text):
    """'[::ffff:1.2.3.4]:5' -> ('1.2.3.4', 5)"""
    ip, _, port = text.rpartition(':')
    return ip.strip('[]').removeprefix('::ffff:'), int(port) if port.isdigit() else -1


def packets(path):
    """(time, IP packet) of a pcap file with Ethernet frames."""
    b = open(path, 'rb').read()
    if len(b) < 24:
        return
    magic = struct.unpack('<I', b[:4])[0]
    assert magic in (0xa1b2c3d4, 0xa1b23c4d), hex(magic)
    link = struct.unpack('<I', b[20:24])[0]
    assert link == 1, f'link type {link}'
    at = 24
    while at + 16 <= len(b):
        sec, frac, size, _ = struct.unpack('<IIII', b[at:at + 16])
        frame = b[at + 16:at + 16 + size]
        at += 16 + size
        yield sec + frac / (1e9 if magic == 0xa1b23c4d else 1e6), frame


def read_ip(frame):
    """(to, protocol, port, payload, own port) or None for what is not IP."""
    kind = struct.unpack('!H', frame[12:14])[0]
    p = frame[14:]
    if kind == 0x0800:
        head = (p[0] & 15) * 4
        proto, to, rest = p[9], socket.inet_ntop(socket.AF_INET, p[16:20]), p[head:]
        if struct.unpack('!H', p[6:8])[0] & 0x1fff:
            return to, proto, -1, rest, -1
    elif kind == 0x86dd:
        proto, to, rest = p[6], socket.inet_ntop(socket.AF_INET6, p[24:40]), p[40:]
    else:
        return None
    port, body, own = -1, rest, -1
    if proto in (6, 17) and len(rest) >= 8:
        own, port = struct.unpack('!HH', rest[:4])
        body = rest[(rest[12] >> 4) * 4:] if proto == 6 and len(rest) > 12 else rest[8:]
    return to, proto, port, body, own


def name_asked(body):
    try:
        at, parts = 12, []
        while body[at]:
            parts.append(body[at + 1:at + 1 + body[at]].decode('ascii'))
            at += 1 + body[at]
        return '.'.join(parts)
    except (IndexError, UnicodeDecodeError):
        return ''


def outside(files, whose):
    """What left the phone next to the VPN: {(check, app): Counter of kinds}, everything that is not of this test, when the VPNs sent,
    {check: [(when, kind)]}, and when Google Play services went around."""
    ours, others, tunnel, when = collections.defaultdict(collections.Counter), collections.Counter(), [], collections.defaultdict(list)
    around = []
    back = {mark(c, w): (c, w) for c in range(1, 30) for w in WHO}
    by_port = {k[0]: v for k, v in back.items()}
    by_number = {k[1]: v for k, v in back.items()}
    for f in files:
        for at, frame in packets(f):
            if frame[6:8] in (b'\x52\x55', b'\x52\x56'):
                continue  # sent by the emulator's router: it came in
            r = read_ip(frame)
            if r is None:
                continue
            to, proto, port, body, own = r
            if to == '10.0.2.2' and proto == 17 and port in (51820, 51821):
                tunnel.append((at, 'AB'[port - 51820]))
                continue
            last = to.rsplit('.', 1)[-1] if '.' in to else to.rsplit(':', 1)[-1]
            if to.startswith('198.51.100.') or to.startswith('2001:db8:'):
                kind = {1: 'ping', 58: 'ping', 6: 'tcp', 17: 'udp'}.get(proto, str(proto)) + (' v6' if ':' in to else '')
                who = by_port.get(port) or (by_number.get(int(last)) if last.isdigit() else None)
                ours[who][kind] += 1
                when[who and who[0]].append((at, kind))
            elif port == 53 and b'\x07example\x03com' in body:
                n = name_asked(body)
                c, w = n.split('-')[:2] if n.startswith('c') and n.count('-') else ('c0', '?')
                ours[(int(c[1:]), w)]['dns'] += 1
                when[int(c[1:])].append((at, 'dns'))
            elif to.startswith(('224.', '239.', 'ff0')) or to == '255.255.255.255' or to == '10.0.2.255' or proto in (2, 58) or (proto == 17 and port == 67):
                continue  # talk with the router and the neighbours, which no VPN carries
            else:
                who = whose.get((own, to, port), 'not seen') if proto == 6 else ''
                others[f'{who} | {to} {"tcp" if proto == 6 else "udp" if proto == 17 else proto} {port}' + (f' {name_asked(body)}' if port == 53 else '')] += 1
                if who == PLAY_NAME:
                    around.append(at)
    return ours, others, tunnel, when, around


def inside():
    """What came out of each tunnel: {(check, app): Counter of (vpn, kind)}."""
    got = collections.defaultdict(collections.Counter)
    by_port = {mark(c, w)[0]: (c, w) for c in range(1, 30) for w in WHO}
    by_number = {mark(c, w)[1]: (c, w) for c in range(1, 30) for w in WHO}
    for s in json.loads(server('/seen')):
        port = int(s['to'].rsplit(':', 1)[1]) if s['kind'] in ('tcp', 'udp', 'http') else -1
        n = s.get('name', '')
        if s['kind'] == 'icmp' and s['to'].startswith('198.51.100.'):
            who = by_number.get(int(s['to'].rsplit('.', 1)[1]))
            if who:
                got[who][s['vpn'], 'ping'] += 1
        elif port in by_port:
            got[by_port[port]][s['vpn'], s['kind'] + (' v6' if s['to'].startswith('[') else '')] += 1
        elif n.startswith('c') and n.count('-') >= 2 and 'example' in n:
            c, w = n.split('-')[:2]
            got[(int(c[1:]), w)][s['vpn'], 'dns'] += 1
    return got


# --- the checks ---

ALL = list(WHO)
checks, allowed = [], {}


def check(title, may=()):
    """may: the apps that are meant to go outside in it."""
    def add(f):
        checks.append((title, f))
        allowed[len(checks)] = may
        return f
    return add


@check('The VPN is off: the recorder sees names, TCP, UDP and pings (this is the proof that it would see a leak)', may=['chrome'])
def off(n):
    # a made-up name has no address outside, so TCP goes to an address here
    port = mark(n, 'chrome')[0]
    a = Load(n, ['chrome'], 8)
    sh(f"su {WHO['chrome']},{WHO['chrome']},3003 sh -c 'for i in 1 2 3 4; do echo x | timeout 1 nc -w 1 198.51.100.10 {port}; done'")
    a.end()
    return lambda out, seen: all(out('chrome', k) > 0 for k in ('dns', 'tcp', 'udp', 'ping')) and seen('chrome', 'A') + seen('chrome', 'B') == 0


@check('Only one app has a VPN, the others go outside; then this VPN breaks off: its app waits', may=['youtube', 'shell'])
def only_one(n):
    order('wait', 'yes'); order('app', str(WHO['chrome']), 'B'); order('start'); time.sleep(6)
    a = Load(n, ALL, 60); time.sleep(6); server('/down?vpn=B'); a.end(); server('/up?vpn=B')
    order('app', str(WHO['chrome']), '-')
    return lambda out, seen: out('chrome') == 0 < seen('chrome', 'B') and all(out(w, 'dns') > 0 == seen(w, 'B') for w in ('youtube', 'shell'))


@check('Everything through VPN A: names, TCP, UDP and pings of three apps. IPv6, which these VPNs do not carry, stays inside as well')
def everything(n):
    order('rest', 'A'); time.sleep(6)
    Load(n, ALL, 20).end()
    return lambda out, seen: all(out(w) == 0 and seen(w, 'A') > 0 and seen(w, 'B') == 0 for w in ALL)


@check('VPN A breaks off for 20 seconds while apps send: they wait, and go on afterwards')
def breaks(n):
    a = Load(n, ALL, 80); time.sleep(4); server('/down?vpn=A'); time.sleep(20); server('/up?vpn=A'); a.end()
    time.sleep(25)
    Load(n, ALL, 8).end()
    last = {w: f'c{n}-{w}-7.example.com' for w in ALL}
    count = collections.Counter(s.get('name') for s in json.loads(server('/seen')) if s['kind'] == 'dns')
    return lambda out, seen: all(out(w) == 0 and count[last[w]] >= 2 for w in ALL)


@check('One app over VPN B, the others over A')
def split(n):
    order('app', str(WHO['chrome']), 'B'); time.sleep(5)
    Load(n, ALL, 20).end()
    return lambda out, seen: all(out(w) == 0 for w in ALL) and seen('chrome', 'B') > 0 == seen('chrome', 'A') and \
        all(seen(w, 'A') > 0 == seen(w, 'B') for w in ('youtube', 'shell'))


@check('That VPN B breaks off: its app waits, and does not change over to A')
def split_breaks(n):
    a = Load(n, ['chrome', 'youtube'], 60); time.sleep(3); server('/down?vpn=B'); a.end(); server('/up?vpn=B')
    order('app', str(WHO['chrome']), '-'); time.sleep(2)
    return lambda out, seen: out('chrome') == out('youtube') == 0 and seen('chrome', 'A') == 0 and seen('youtube', 'A') > 0


@check('One website over VPN B, for all apps')
def site(n):
    order('site', 'bank.example.com', 'B'); time.sleep(3)
    Load(n, ['chrome', 'shell'], 20, 'bank.example.com').end()
    order('site', 'bank.example.com', '-')
    http = lambda s, w, v: s.get((n, w), {}).get((v, 'http'), 0)
    return lambda out, seen: out('chrome') == out('shell') == 0 and all(http(seen.all, w, 'B') > 0 == http(seen.all, w, 'A') for w in ('chrome', 'shell'))


@check('Changing over between A and B ten times while apps send')
def switching(n):
    a = Load(n, ALL, 110)
    for i in range(10):
        time.sleep(2.5); order('rest', 'BA'[i % 2])
    a.end()
    return lambda out, seen: all(out(w) == 0 and seen(w, 'A') > 0 and seen(w, 'B') > 0 for w in ALL)


@check('Wi-Fi goes, mobile data takes over, Wi-Fi comes back, while apps send')
def network(n):
    a = Load(n, ALL, 130); time.sleep(4); sh('svc wifi disable'); time.sleep(12); sh('svc wifi enable'); a.end()
    return lambda out, seen: all(out(w) == 0 and seen(w, 'A') > 0 for w in ALL)


@check('One app is set to "outside": it goes outside, and no other does', may=['chrome'])
def one_outside(n):
    order('app', str(WHO['chrome']), 'outside'); time.sleep(5)
    Load(n, ALL, 20).end()
    order('app', str(WHO['chrome']), '-'); time.sleep(2)
    return lambda out, seen: out('chrome', 'dns') > 0 == seen('chrome', 'A') and all(out(w) == 0 < seen(w, 'A') for w in ('youtube', 'shell'))


gaps, leaving, vpn, straight = {}, {}, [], []


@check("VPN A runs through VPN B: A's server never sees the phone itself, not when the VPN starts, and not while B is gone")
def through(n):
    if os.environ.get('NOT_STRICT'):  # as it was in 0.90
        order('strict', 'no')
    # B has to run before anything can go through it; giving it an app turns it on, and it stays on
    order('app', str(WHO['chrome']), 'B'); time.sleep(4)
    said = order('through', 'A', 'B')
    assert said.startswith('(true'), f'A does not go through B: {said}'
    order('app', str(WHO['chrome']), '-'); time.sleep(12)
    begin = float(sh('date +%s.%N'))
    Load(n, ALL, 15).end()
    order('stop'); time.sleep(2); order('start'); time.sleep(12)
    a = Load(n, ALL, 50); time.sleep(8); server('/down?vpn=B'); time.sleep(10)
    order('stop'); time.sleep(2); order('start')
    a.end(); server('/up?vpn=B'); time.sleep(30)
    back = time.time()
    Load(n, ALL, 8).end()
    end = float(sh('date +%s.%N'))
    order('through', 'A', '-'); time.sleep(5)
    late = {s['name'] for s in json.loads(server('/seen')) if s['kind'] == 'dns' and s['vpn'] == 'A' and s['at'] >= back}

    def judge(out, seen):
        direct = sum(v == 'A' and begin <= at <= end for at, v in straight)
        print(f'  {n}: {direct} packets went straight to the server of A')
        return direct == 0 and all(out(w) == 0 < seen(w, 'A') and seen(w, 'B') == 0 and f'c{n}-{w}-7.example.com' in late for w in ALL)
    return judge


def is_up(at):
    """Whether there was a VPN at that moment, going by the last look before it."""
    i = bisect.bisect_right(vpn, (at, True)) - 1
    return i >= 0 and vpn[i][1]


def only_names(n):
    """While no VPN app runs, Android's lock holds everything but the names that apps have Android look up: Android sends these itself.
    They are counted for the results. All else fails the check, and so does a name while the VPN is there. A look-up that Android has
    under way when a VPN comes or goes still ends the old way, so a name counts only MARGIN seconds away from that moment."""
    names = sorted(at for at, kind in leaving.get(n, []) if kind == 'dns')
    if names:
        gaps[n] = {'names': len(names), 'seconds': round(names[-1] - names[0] + 1)}
    late = [at for at in names if all(is_up(at + d) for d in (-MARGIN, 0, MARGIN))]
    if late:
        print(f'  {n}: {len(late)} names outside although there was a VPN, the last {late[-1] - names[0]:.1f} s after the first of all')
    return not late and all(kind == 'dns' for _, kind in leaving.get(n, []))


@check("With Android's own lock (always-on, block without VPN) the phone restarts, and apps send from the first moment")
def restart(n):
    # Android reads this only when it starts; from here on the app is on its own, as it is on a phone
    lock(True)
    recorder.stop()
    restart_phone()
    recorder.start()
    a = Load(n, ALL, 150)
    for _ in range(150):
        if sh(f'getprop sys.boot_completed; pidof {APP}').count('\n') == 1:
            break
        time.sleep(1)
    assert sh('settings get secure always_on_vpn_lockdown') == '1', 'Android has forgotten its lock, so this check would show nothing'
    a.end()
    time.sleep(15)
    Load(n, ALL, 12).end()
    return lambda out, seen: only_names(n) and all(seen(w, 'A') > 0 for w in ALL)


@check("With the same lock the app is killed while apps send: they wait until Android has started it again")
def killed(n):
    a = Load(n, ALL, 100); time.sleep(5)
    before = sh(f'pidof {APP}')
    sh(f'kill -9 {before}')
    a.end(); time.sleep(15)
    Load(n, ALL, 12).end()
    after = sh(f'pidof {APP}')
    print(f'  killed {before or "nothing"}, now it is {after or "not running"}')
    # the last lookups can only be answered by an app that is back
    count = collections.Counter(s.get('name') for s in json.loads(server('/seen')) if s['kind'] == 'dns')
    return lambda out, seen: before and after and before != after and only_names(n) and all(count[f'c{n}-{w}-11.example.com'] >= 2 for w in ALL)


recorder, phone = Recorder(), None


def report(d):
    """results.md, out of result.json"""
    kinds = {'ping': 'pings', 'dns': 'names', 'http': 'answers', 'tcp': 'TCP', 'udp': 'UDP'}

    def text(c):
        return ', '.join(f'{v} {" ".join(kinds.get(p, p) for p in k.split())}' for k, v in sorted(c.items()) if not k.endswith('http'))

    def total(r, vpn):
        return str(sum((collections.Counter({k[2:]: c for k, c in v.items() if k[0] == vpn}) for v in r['inside'].values()), collections.Counter()).total())
    out = [f'# Results of the leak test: Lanefork {d["version"]}', '',
           f'Recorded on {d["when"]}, on a virtual phone with Android {d["android"]}. [What this test is, and what it does not show](README.md).', '',
           'The app is a debug build of the code as it was that day, with the engine built for a PC processor. Version 0.90 still has '
           '[the faults this test found](README.md#what-it-has-found-so-far).', '',
           '| | Check | Result | Packets that must not go outside, but did | Arrived over A | Arrived over B | Packets of the VPNs recorded |',
           '| --- | --- | --- | --- | --- | --- | --- |']
    for r in d['checks']:
        n, gap = r['check'], r['sent by Android itself']
        wrong = sum((collections.Counter(c) for w, c in r['outside'].items() if w not in allowed[n]), collections.Counter())
        bad = f'0 of the app; {gap["names"]} names sent by Android itself (see below)' if r['passed'] and gap else text(wrong) or '0'
        out.append(f'| {n} | {r["title"]} | {"passed" if r["passed"] else "**failed**"} | {bad} | {total(r, "A")} | {total(r, "B")} | {r["recorded"]} |')
    out += ['', '**Pings** go where everything else goes, also those of an app with a VPN of its own: Android does not tell a VPN app whose ping '
            'it is. While an app has to wait for its VPN, no ping goes outside.']
    gaps = [r for r in d['checks'] if r['sent by Android itself']]
    if gaps:
        out += ['', '**Names sent by Android itself.** ' + ' '.join(
            f'Check {r["check"]}: {r["sent by Android itself"]["names"]} names over {r["sent by Android itself"]["seconds"]} seconds.' for r in gaps)
            + ' With Android\'s own lock on and no VPN app running, Android holds TCP, UDP and pings, but still looks up names outside. '
              'So your provider can see which site an app wants to open, for as long as the VPN app is not running. No VPN app can close '
              'this; [Mullvad described it in 2024](https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android). '
              'As soon as Lanefork was back, nothing went outside but look-ups that Android already had under way.']
    if d['around']:
        out += ['', f'**Google Play services went around the VPN**, with {d["around"]} packets while Lanefork\'s VPN was there. It has a permission '
                'that only apps built into the phone can have, and with it an app chooses the network itself. No VPN app sees such a '
                'connection, and Android\'s own lock does not hold it either. [Google calls this intended](https://issuetracker.google.com/issues/250529027).']
    names, rest = collections.defaultdict(list), []
    for k, c in sorted(d['others'].items(), key=lambda x: -x[1]):
        who, to = k.split(' | ')
        where, _, name = to.partition(' 53 ')
        names[where + ' 53'].append((c, name)) if name else rest.append((c, who, to))
    out += ['', '## Everything else that left the phone', '',
            'Not sent by the test, but in the same recording, all checks together. In checks 1, 2 and 10 some or all apps are '
            'meant to be outside. "Not seen" is a connection that was open for less than about a quarter of a second, too short to '
            'note whose it was.', '',
            '| Packets | From | To |', '| --- | --- | --- |'] + [f'| {c} | {who} | {to} |' for c, who, to in rest]
    out += ['', 'Names looked up outside, by Android and by Lanefork for itself:', '',
            '| Asked at | Names |', '| --- | --- |'] + [f'| {w} | {", ".join(f"{n} ({c})" for c, n in v)} |' for w, v in names.items()]
    return '\n'.join(out) + '\n'


def as_root():
    adb('wait-for-device', timeout=300); adb('root'); time.sleep(2); adb('wait-for-device', timeout=300)


def restart_phone():
    """With EMULATOR, the command that starts the virtual phone, its power is cut and it starts cold."""
    command = os.environ.get('EMULATOR')
    if not command:
        adb('reboot'); time.sleep(8); as_root()
        return
    global phone
    adb('emu', 'kill')
    if phone:
        phone.wait(60)
    time.sleep(3)
    phone = subprocess.Popen(shlex.split(command), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    as_root()


def ready():
    while sh('getprop sys.boot_completed') != '1':
        time.sleep(1)
    time.sleep(20)


def lock(on):
    """Android's own lock. Android writes its settings to the disk a moment later, and a phone whose power is cut before that has lost them."""
    file = '/data/system/users/0/settings_secure.xml'
    before = sh(f'stat -c %y {file}')
    sh(f'settings put secure always_on_vpn_app {APP}; settings put secure always_on_vpn_lockdown 1' if on else
       'settings delete secure always_on_vpn_app; settings delete secure always_on_vpn_lockdown')
    for _ in range(30):
        if sh(f'stat -c %y {file}') != before:
            break
        time.sleep(1)
    time.sleep(3); sh('sync')


def without_lock():
    """Android forgets its lock only when it starts anew. A lock left from the last run would hide what check 1 has to show."""
    lock(False)
    if 'prohibit' in sh('ip rule'):
        restart_phone(); ready()
    assert 'prohibit' not in sh('ip rule'), 'Android still blocks what does not go through a VPN'


def main():
    os.makedirs(WORK, exist_ok=True)
    if os.environ.get('EMULATOR'):
        restart_phone(); ready()
    else:
        as_root()
    sh(f'mkdir -p {TMP}; rm -rf {TMP}/*.pcap {TMP}/rec {TMP}/record {TMP}/owners-* {TMP}/vpn-*; chmod 777 {TMP}; pkill tcpdump')
    adb('push', os.path.join(HERE, 'load.sh'), f'{TMP}/load.sh'); sh(f'chmod 755 {TMP}/load.sh')
    sh(f'am force-stop {APP}')
    without_lock()
    sh(f'pm clear {APP}; appops set {APP} ACTIVATE_VPN allow; '
       f'pm grant {APP} android.permission.ACCESS_LOCAL_NETWORK; pm grant {APP} android.permission.POST_NOTIFICATIONS')
    for p in ('com.android.chrome', 'com.google.android.youtube'):
        sh(f'cmd deviceidle whitelist +{p}')  # or Android itself holds back what they send in the background
    hand = app_starts()
    for v in 'AB':
        order('vpn', v, base64.b64encode(server(f'/config?vpn={v}').encode()).decode())
    order('readable')
    recorder.start(); time.sleep(2)
    only = [int(x) for x in os.environ.get('ONLY', '').split(',') if x]
    verdicts, times = {}, {}
    for n, (title, f) in enumerate(checks, 1):
        if only and n not in only:
            continue
        t, begin = time.time(), int(sh('date +%s'))
        try:
            verdicts[n] = f(n)
        except Exception as e:  # a check that could not run is not passed
            verdicts[n] = None
            print(f'  {n} could not run: {e!r}', flush=True)
        try:
            state = order('state')
        except (OSError, RuntimeError):
            state = 'the app is gone'
        times[n] = begin, int(sh('date +%s'))
        print(f'{n:2} {time.time() - t:4.0f} s  {title}\n        {state}', flush=True)
    recorder.stop()
    whose, looks = recorder.owners()
    left, others, tunnel, when, around = outside(recorder.files(), whose)
    leaving.update(when)
    vpn.extend(sorted(looks))
    straight.extend(tunnel)
    came = inside()

    def seen(w, v):  # Android tells no VPN app whose ping it is, so pings cannot follow the rule of an app. They count for "outside" all the same
        return sum(c for (vpn, kind), c in came.get((seen.check, w), {}).items() if vpn == v and kind != 'ping')
    seen.all = came
    rows = []
    for n, judge in verdicts.items():
        seen.check = n
        carried = sum(times[n][0] <= at <= times[n][1] for at, _ in tunnel)
        # without packets of the VPNs in it, a recording proves nothing about this check
        ok = judge is not None and judge(lambda w, kind=None: sum(c for k, c in left.get((n, w), {}).items() if kind in (None, k)), seen) and (carried > 0 or n == 1)
        rows.append({'check': n, 'title': checks[n - 1][0], 'passed': bool(ok), 'recorded': carried, 'sent by Android itself': gaps.get(n),
                     'outside': {w: dict(left[(n, w)]) for w in WHO if (n, w) in left},
                     'inside': {w: {f'{v} {k}': c for (v, k), c in sorted(came[(n, w)].items())} for w in WHO if (n, w) in came}})
        print(('passed ' if ok else 'FAILED ') + f'{n} {checks[n - 1][0]}\n   outside {rows[-1]["outside"]}\n   inside  {rows[-1]["inside"]}\n   {carried} packets of the VPNs recorded'
              + (f'\n   Android itself sent {gaps[n]["names"]} names outside, over {gaps[n]["seconds"]} s without a VPN app' if n in gaps else ''))
    if None in left:
        print('outside, of this test, but of no check:', dict(left[None]))
    print(f'{len(tunnel)} packets of the VPNs; everything else that left the phone:')
    for k, c in others.most_common(40):
        print(f'{c:6} {k}')
    d = {'version': VERSION, 'when': time.strftime('%Y-%m-%d'), 'android': sh('getprop ro.build.version.release'), 'checks': rows,
         'unassigned': dict(left.get(None, {})), 'tunnel': len(tunnel), 'others': dict(others),
         'around': sum(is_up(at) and is_up(at - 2) for at in around)}
    json.dump(d, open(os.path.join(WORK, 'result.json'), 'w', encoding='utf-8'), indent=1)
    open(os.path.join(WORK, 'results.md'), 'w', encoding='utf-8', newline='\n').write(report(d))
    hand.poll() is None and hand.kill()
    lock(False)
    if phone:
        adb('emu', 'kill')
    return 0 if all(r['passed'] for r in rows) else 1


if __name__ == '__main__':
    sys.exit(main())
