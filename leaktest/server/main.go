// Copyright 2026 mmkaya-ui / Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without
// written permission, see LICENSE.

// Two WireGuard servers for the leak test. Behind each is an internet of its own: every address answers, every name
// has an address, and each connection is written down with the server that it came through.
package main

import (
	"context"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"hash/fnv"
	"io"
	"log"
	"net"
	"net/http"
	"net/netip"
	"os"
	"strings"
	"sync"
	"time"

	"golang.org/x/net/dns/dnsmessage"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun"
	"gvisor.dev/gvisor/pkg/buffer"
	"gvisor.dev/gvisor/pkg/tcpip"
	"gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
	"gvisor.dev/gvisor/pkg/tcpip/header"
	"gvisor.dev/gvisor/pkg/tcpip/link/channel"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
	"gvisor.dev/gvisor/pkg/tcpip/network/ipv6"
	"gvisor.dev/gvisor/pkg/tcpip/stack"
	"gvisor.dev/gvisor/pkg/tcpip/transport/icmp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
	"gvisor.dev/gvisor/pkg/tcpip/transport/udp"
	"gvisor.dev/gvisor/pkg/waiter"
)

const mtu = 1420

// Seen is one thing that came out of a tunnel.
type Seen struct {
	At    float64 `json:"at"`
	Vpn   string  `json:"vpn"`
	Kind  string  `json:"kind"` // tcp, udp, dns, icmp
	To    string  `json:"to"`
	Name  string  `json:"name,omitempty"`
	Bytes int     `json:"bytes,omitempty"`
}

var (
	mu   sync.Mutex
	seen = []Seen{}
)

func note(s Seen) {
	s.At = float64(time.Now().UnixMilli()) / 1000
	mu.Lock()
	seen = append(seen, s)
	mu.Unlock()
}

// inside is the network card of one server: what WireGuard decrypts goes in, answers come out.
type inside struct {
	name   string
	self   string // this computer, as the phone sees it
	ep     *channel.Endpoint
	events chan tun.Event
	done   context.Context
	end    context.CancelFunc
}

func (t *inside) File() *os.File           { return nil }
func (t *inside) MTU() (int, error)        { return mtu, nil }
func (t *inside) Name() (string, error)    { return t.name, nil }
func (t *inside) Events() <-chan tun.Event { return t.events }
func (t *inside) BatchSize() int           { return 1 }
func (t *inside) Close() error             { t.end(); return nil }

func (t *inside) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	pkt := t.ep.ReadContext(t.done)
	if pkt == nil {
		return 0, os.ErrClosed
	}
	defer pkt.DecRef()
	view := pkt.ToView()
	defer view.Release()
	sizes[0] = copy(bufs[0][offset:], view.AsSlice())
	return 1, nil
}

func (t *inside) Write(bufs [][]byte, offset int) (int, error) {
	for _, b := range bufs {
		p := b[offset:]
		if len(p) == 0 {
			continue
		}
		proto := header.IPv4ProtocolNumber
		if p[0]>>4 == 6 {
			proto = header.IPv6ProtocolNumber
		}
		t.pings(p)
		pkt := stack.NewPacketBuffer(stack.PacketBufferOptions{Payload: buffer.MakeWithData(p)})
		t.ep.InjectInbound(proto, pkt)
		pkt.DecRef()
	}
	return len(bufs), nil
}

func (t *inside) pings(p []byte) {
	if p[0]>>4 == 4 && len(p) > 28 && p[9] == 1 && p[20] == 8 {
		to, _ := netip.AddrFromSlice(p[16:20])
		note(Seen{Vpn: t.name, Kind: "icmp", To: to.String()})
	} else if p[0]>>4 == 6 && len(p) > 48 && p[6] == 58 && p[40] == 128 {
		to, _ := netip.AddrFromSlice(p[24:40])
		note(Seen{Vpn: t.name, Kind: "icmp", To: to.String()})
	}
}

func (t *inside) serve() error {
	s := stack.New(stack.Options{
		NetworkProtocols:   []stack.NetworkProtocolFactory{ipv4.NewProtocol, ipv6.NewProtocol},
		TransportProtocols: []stack.TransportProtocolFactory{tcp.NewProtocol, udp.NewProtocol, icmp.NewProtocol4, icmp.NewProtocol6},
	})
	if err := s.CreateNIC(1, t.ep); err != nil {
		return fmt.Errorf("%v", err)
	}
	s.SetPromiscuousMode(1, true) // it is every address
	s.SetSpoofing(1, true)
	s.SetRouteTable([]tcpip.Route{{Destination: header.IPv4EmptySubnet, NIC: 1}, {Destination: header.IPv6EmptySubnet, NIC: 1}})
	s.SetTransportProtocolHandler(tcp.ProtocolNumber, tcp.NewForwarder(s, 0, 1024, func(r *tcp.ForwarderRequest) {
		id := r.ID()
		var wq waiter.Queue
		ep, err := r.CreateEndpoint(&wq)
		r.Complete(err != nil)
		if err == nil {
			go t.web(gonet.NewTCPConn(&wq, ep), id.LocalAddress.String(), id.LocalPort)
		}
	}).HandlePacket)
	s.SetTransportProtocolHandler(udp.ProtocolNumber, udp.NewForwarder(s, func(r *udp.ForwarderRequest) bool {
		id := r.ID()
		var wq waiter.Queue
		ep, err := r.CreateEndpoint(&wq)
		if err == nil {
			go t.datagrams(gonet.NewUDPConn(&wq, ep), id.LocalAddress.String(), id.LocalPort)
		}
		return true
	}).HandlePacket)
	return nil
}

func (t *inside) web(c net.Conn, to string, port uint16) {
	defer c.Close()
	at := net.JoinHostPort(to, fmt.Sprint(port))
	note(Seen{Vpn: t.name, Kind: "tcp", To: at})
	b := make([]byte, 4096)
	c.SetDeadline(time.Now().Add(20 * time.Second))
	n, _ := c.Read(b)
	if port == 53 && n > 2 { // a lookup over TCP begins with its length
		if a := t.answer(b[2:n], to); a != nil {
			c.Write(append([]byte{byte(len(a) >> 8), byte(len(a))}, a...))
		}
		return
	}
	host := ""
	for _, l := range strings.Split(string(b[:n]), "\r\n") {
		if len(l) > 5 && strings.EqualFold(l[:5], "host:") {
			host = strings.TrimSpace(l[5:])
		}
	}
	note(Seen{Vpn: t.name, Kind: "http", To: at, Name: host, Bytes: n})
	fmt.Fprintf(c, "HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n%s\n", len(t.name)+1, t.name)
}

func (t *inside) datagrams(c net.Conn, to string, port uint16) {
	defer c.Close()
	if to == t.self { // one VPN through the other: pass it on to the other server
		t.pass(c, port)
		return
	}
	b := make([]byte, 4096)
	for {
		c.SetDeadline(time.Now().Add(20 * time.Second))
		n, err := c.Read(b)
		if err != nil {
			return
		}
		if port == 53 {
			if a := t.answer(b[:n], to); a != nil {
				c.Write(a)
			}
			continue
		}
		note(Seen{Vpn: t.name, Kind: "udp", To: net.JoinHostPort(to, fmt.Sprint(port)), Bytes: n})
		c.Write([]byte(t.name))
	}
}

func (t *inside) pass(c net.Conn, port uint16) {
	other, err := net.Dial("udp", net.JoinHostPort("127.0.0.1", fmt.Sprint(port)))
	if err != nil {
		return
	}
	defer other.Close()
	note(Seen{Vpn: t.name, Kind: "vpn", To: fmt.Sprint(port)})
	go func() {
		b := make([]byte, 4096)
		for {
			n, err := other.Read(b)
			if err != nil {
				return
			}
			c.Write(b[:n])
		}
	}()
	b := make([]byte, 4096)
	for {
		c.SetReadDeadline(time.Now().Add(60 * time.Second))
		n, err := c.Read(b)
		if err != nil {
			return
		}
		other.Write(b[:n])
	}
}

// addressOf gives a name an address out of the ranges that are kept for examples; no real server has one.
func addressOf(name string) ([4]byte, [16]byte) {
	h := fnv.New32a()
	h.Write([]byte(strings.ToLower(name)))
	x := h.Sum32()
	four := [4]byte{198, 51, 100, byte(x%200) + 20}
	six := [16]byte{0x20, 0x01, 0x0d, 0xb8, 0, 1, 0, 0, 0, 0, 0, 0, byte(x >> 24), byte(x >> 16), byte(x >> 8), byte(x)}
	return four, six
}

func (t *inside) answer(q []byte, server string) []byte {
	var m dnsmessage.Message
	if m.Unpack(q) != nil || len(m.Questions) == 0 {
		return nil
	}
	ask := m.Questions[0]
	name := strings.TrimSuffix(ask.Name.String(), ".")
	note(Seen{Vpn: t.name, Kind: "dns", To: server, Name: name})
	four, six := addressOf(name)
	m.Response, m.RecursionAvailable, m.Additionals = true, true, nil
	h := dnsmessage.ResourceHeader{Name: ask.Name, Class: ask.Class, TTL: 5}
	switch ask.Type {
	case dnsmessage.TypeA:
		m.Answers = []dnsmessage.Resource{{Header: h, Body: &dnsmessage.AResource{A: four}}}
	case dnsmessage.TypeAAAA:
		m.Answers = []dnsmessage.Resource{{Header: h, Body: &dnsmessage.AAAAResource{AAAA: six}}}
	}
	out, _ := m.Pack()
	return out
}

func key() (private, public []byte) {
	k, err := ecdh.X25519().GenerateKey(rand.Reader)
	if err != nil {
		log.Fatal(err)
	}
	return k.Bytes(), k.PublicKey().Bytes()
}

func main() {
	port := flag.Int("port", 51820, "UDP port of the first server; the second takes the next one")
	control := flag.String("control", "127.0.0.1:8099", "where the test asks what was seen")
	host := flag.String("host", "10.0.2.2", "this computer, as the phone sees it")
	flag.Parse()

	configs := map[string]string{}
	servers := map[string]*device.Device{}
	for i, name := range []string{"A", "B"} {
		ctx, end := context.WithCancel(context.Background())
		t := &inside{name, *host, channel.New(1024, mtu, ""), make(chan tun.Event, 4), ctx, end}
		if err := t.serve(); err != nil {
			log.Fatal(err)
		}
		mine, minePublic := key()
		phone, phonePublic := key()
		// not the one for Windows: it stops receiving for good once a phone it answers is switched off
		d := device.NewDevice(t, conn.NewStdNetBind(), device.NewLogger(device.LogLevelError, name+": "))
		if err := d.IpcSet(fmt.Sprintf("private_key=%s\nlisten_port=%d\npublic_key=%s\nallowed_ip=0.0.0.0/0\nallowed_ip=::/0\n",
			hex.EncodeToString(mine), *port+i, hex.EncodeToString(phonePublic))); err != nil {
			log.Fatal(err)
		}
		if err := d.Up(); err != nil {
			log.Fatal(err)
		}
		servers[name] = d
		configs[name] = fmt.Sprintf("[Interface]\nPrivateKey = %s\nAddress = 10.7%d.0.2/32, fd07:%d::2/128\nDNS = 10.7%d.0.1\nMTU = %d\n\n"+
			"[Peer]\nPublicKey = %s\nAllowedIPs = 0.0.0.0/0, ::/0\nEndpoint = %s:%d\nPersistentKeepalive = 15\n",
			base64.StdEncoding.EncodeToString(phone), i, i+1, i, mtu, base64.StdEncoding.EncodeToString(minePublic), *host, *port+i)
	}

	http.HandleFunc("/config", func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, configs[r.FormValue("vpn")]) })
	http.HandleFunc("/seen", func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		json.NewEncoder(w).Encode(seen)
	})
	http.HandleFunc("/down", func(w http.ResponseWriter, r *http.Request) { say(w, servers[r.FormValue("vpn")].Down()) })
	http.HandleFunc("/up", func(w http.ResponseWriter, r *http.Request) { say(w, servers[r.FormValue("vpn")].Up()) })
	log.Printf("ready: A on %d, B on %d, control on %s", *port, *port+1, *control)
	log.Fatal(http.ListenAndServe(*control, nil))
}

func say(w http.ResponseWriter, err error) {
	if err != nil {
		http.Error(w, err.Error(), 500)
		return
	}
	io.WriteString(w, "ok")
}
