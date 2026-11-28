package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"golang.org/x/net/proxy"
	"tailscale.com/ipn/store/mem"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

func TestASCIIJSON(t *testing.T) {
	b, _ := json.Marshal(map[string]string{"e": "Grüezi · 🚀"})
	got := asciiJSON(b)
	for _, c := range []byte(got) {
		if c >= 0x80 {
			t.Fatalf("non-ASCII byte in %q", got)
		}
	}
	var back map[string]string
	if err := json.Unmarshal([]byte(got), &back); err != nil || back["e"] != "Grüezi · 🚀" {
		t.Fatalf("round trip: %v %q", err, back["e"])
	}
	if asciiJSON([]byte(`{"a":1}`)) != `{"a":1}` {
		t.Fatal("ASCII must pass unchanged")
	}
}

func TestAppState(t *testing.T) {
	cases := []struct{ backend, url, want string }{
		{"Running", "", StateRunning},
		{"NeedsLogin", "https://login.example/a/1", StateNeedsLogin},
		{"NeedsLogin", "", StateStarting}, // right after the start, or a key login under way
		{"NeedsMachineAuth", "", StateNeedsApproval},
		{"Stopped", "", StateStopped},
		{"Starting", "", StateStarting},
		{"NoState", "", StateStarting},
		{"InUseOtherUser", "", StateError},
	}
	for _, c := range cases {
		if got := appState(c.backend, c.url); got != c.want {
			t.Errorf("appState(%s, %q) = %s, want %s", c.backend, c.url, got, c.want)
		}
	}
}

func TestConfigValidate(t *testing.T) {
	ok := Config{Dir: "/data/user/0/app/files/tailnet"}
	if err := ok.validate(); err != nil {
		t.Fatal(err)
	}
	for _, bad := range []Config{
		{},
		{Dir: "relative/tailnet"},
		{Dir: "/data/user/0/app/files"}, // Logout would remove the whole files dir
		{Dir: "/x/tailnet", ControlURL: "ftp://control"},
	} {
		if bad.validate() == nil {
			t.Errorf("%+v must be refused", bad)
		}
	}
	a := Config{Dir: "/x/tailnet", Hostname: "navi", AuthKey: "k1"}
	if !a.sameNode(Config{Dir: "/x/tailnet", Hostname: "navi"}) {
		t.Error("a dropped key must not restart the node")
	}
	if a.sameNode(Config{Dir: "/x/tailnet", Hostname: "navi-2"}) {
		t.Error("a new hostname needs a restart")
	}
}

func TestAwaitWakesOnChange(t *testing.T) {
	n := NewNode(nil)
	v := n.Status().Version
	done := make(chan Status)
	go func() { done <- n.Await(v, 5*time.Second) }()
	time.Sleep(20 * time.Millisecond)
	n.update(func(s *Status) { s.State = StateStarting })
	select {
	case s := <-done:
		if s.Version != v+1 || s.State != StateStarting {
			t.Fatalf("got %+v", s)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("Await did not wake up")
	}
	// The same status again is no change.
	n.update(func(s *Status) { s.State = StateStarting })
	if s := n.Await(v+1, 30*time.Millisecond); s.Version != v+1 {
		t.Fatalf("version moved without a change: %d", s.Version)
	}
}

func TestMeteredConn(t *testing.T) {
	n := NewNode(nil)
	a, b := net.Pipe()
	n.open.Add(1)
	c := &meteredConn{Conn: a, n: n}
	go func() { buf := make([]byte, 5); io.ReadFull(b, buf); b.Write([]byte("ok")); b.Close() }()
	c.Write([]byte("hello"))
	io.ReadAll(c)
	c.Close()
	c.Close()
	s := n.Status()
	if s.Tx != 5 || s.Rx != 2 || s.Conns != 0 || s.LastUse == 0 {
		t.Fatalf("counters %+v", s)
	}
}

func TestFailConnAnswers(t *testing.T) {
	c := newFailConn("tailnet not connected (needsLogin)")
	io.WriteString(c, "GET /Items HTTP/1.1\r\nHost: 100.64.0.9\r\nX-Emby-Token: secret\r\n\r\n")
	b, _ := io.ReadAll(c)
	if !strings.HasPrefix(string(b), "HTTP/1.1 502 Bad Gateway\r\n") || !strings.Contains(string(b), "needsLogin") {
		t.Fatalf("plain HTTP got %q", b)
	}
	c = newFailConn("x")
	c.Write([]byte{0x16, 0x03, 0x01, 0x00, 0x05, 1, 2, 3, 4, 5}) // the start of a ClientHello
	b, _ = io.ReadAll(c)
	if len(b) != 7 || b[0] != 0x15 || b[5] != 2 {
		t.Fatalf("TLS got % x", b)
	}
}

// TestNodeThroughProxy runs a real tailnet in the process: Tailscale's test coordination server with its own DERP
// and STUN, a peer serving HTTP, and our node; then fetches from the peer through the node's SOCKS5 proxy by IP and
// by MagicDNS name, restarts from the saved state and logs out.
func TestNodeThroughProxy(t *testing.T) {
	if testing.Short() {
		t.Skip("starts a tailnet")
	}
	netns.SetEnabled(false)
	t.Cleanup(func() { netns.SetEnabled(true) })
	derpMap := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	control := &testcontrol.Server{DERPMap: derpMap, DNSConfig: &tailcfg.DNSConfig{Proxied: true}, MagicDNSDomain: "tail-test.ts.net"}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)
	controlURL := control.HTTPTestServer.URL

	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	peer := &tsnet.Server{Dir: t.TempDir(), ControlURL: controlURL, Hostname: "media", Store: new(mem.Store), Ephemeral: true}
	t.Cleanup(func() { peer.Close() })
	if _, err := peer.Up(ctx); err != nil {
		t.Fatal(err)
	}
	peerIP, _ := peer.TailscaleIPs()
	ln, err := peer.Listen("tcp", ":80")
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "hello from media") }))

	dir := filepath.Join(t.TempDir(), StateDirName)
	cfg := Config{Dir: dir, Hostname: "navi-test", ControlURL: controlURL}
	n := NewNode(t.Logf)
	t.Cleanup(n.Stop)
	if err := n.Start(cfg); err != nil {
		t.Fatal(err)
	}

	get := func(p Proxy, url string) (string, error) {
		d, err := proxy.SOCKS5("tcp", p.Addr, &proxy.Auth{User: p.User, Password: p.Pass}, proxy.Direct)
		if err != nil {
			return "", err
		}
		c := &http.Client{Timeout: 20 * time.Second, Transport: &http.Transport{
			DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) { return d.Dial(network, addr) },
		}}
		r, err := c.Get(url)
		if err != nil {
			return "", err
		}
		defer r.Body.Close()
		b, err := io.ReadAll(r.Body)
		return string(b), err
	}
	// Right after the start the node still connects: the first request waits for it instead of failing.
	p := n.Proxy()
	if body, err := get(p, fmt.Sprintf("http://%s/", peerIP)); err != nil || body != "hello from media" {
		t.Fatalf("by IP while starting: %q %v (%+v)", body, err, n.Status())
	}
	if s := n.Status(); s.State != StateRunning || s.IP == "" || s.Peers < 1 || s.DNSSuffix == "" {
		t.Fatalf("status %+v", s)
	}
	if body, err := get(p, "http://media.tail-test.ts.net/"); err != nil || body != "hello from media" {
		t.Fatalf("by MagicDNS name: %q %v", body, err)
	}
	if _, err := get(Proxy{Addr: p.Addr, User: p.User, Pass: "wrong"}, fmt.Sprintf("http://%s/", peerIP)); err == nil {
		t.Fatal("a wrong password must be refused")
	}
	// A tailnet address nobody has, and an address outside the tailnet (a server on this machine): the proxy never
	// connects outside the tunnel, and answers itself (502) instead of refusing, which a client would route around.
	if body, err := get(p, "http://100.100.1.1:81/"); err != nil || !strings.Contains(body, "not in the tailnet") {
		t.Fatalf("unknown tailnet address: %q %v", body, err)
	}
	local := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { io.WriteString(w, "outside") }))
	defer local.Close()
	if body, err := get(p, local.URL); err != nil || !strings.Contains(body, "not in the tailnet") {
		t.Fatalf("address outside the tailnet: %q %v", body, err)
	}
	if s := n.Status(); s.Total < 2 || s.Rx == 0 || s.Tx == 0 {
		t.Fatalf("counters %+v", s)
	}

	// Stopped and started again: the saved state logs in without a key or URL.
	n.Stop()
	if s := n.Status(); s.State != StateOff {
		t.Fatalf("after stop: %+v", s)
	}
	if err := n.Start(cfg); err != nil {
		t.Fatal(err)
	}
	if !n.awaitState(StateRunning, 60*time.Second) {
		t.Fatalf("not running after restart: %+v", n.Status())
	}
	if body, err := get(n.Proxy(), fmt.Sprintf("http://%s/", peerIP)); err != nil || !strings.HasPrefix(body, "hello") {
		t.Fatalf("after restart: %q %v", body, err)
	}

	if err := n.Logout(cfg); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(dir); !os.IsNotExist(err) {
		t.Fatalf("state dir still there: %v", err)
	}
	if s := n.Status(); s.State != StateOff {
		t.Fatalf("after logout: %+v", s)
	}
}
