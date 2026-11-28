// Package main is Navi's tailnet node: tsnet (Tailscale as a library) behind a few JSON calls, built as the c-shared
// library libnavitailnet.so (jni_android.go) and loaded only in the app's own ":tailnet" process. Navi's process
// reaches the tailnet through the node's SOCKS5 proxy on 127.0.0.1 (user "navi", a random password per start).
//
// This file is portable (no cgo) so the tests run on the Mac.
package main

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/ipn"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/net/socks5"
	"tailscale.com/tsnet"
	"tailscale.com/types/logger"
)

// Config is what the app sends to start the node.
type Config struct {
	// Dir is the node's state directory (the app's files/tailnet); Logout removes it.
	Dir string `json:"dir"`
	// Hostname is the node's name in the tailnet (a DNS label; the coordination server makes it unique).
	Hostname string `json:"hostname"`
	// AuthKey registers a new node (a pre-approved, tagged key from the admin console); ignored once the node exists.
	// Empty: interactive login, the status carries the login URL.
	AuthKey string `json:"authKey,omitempty"`
	// ControlURL is the coordination server; empty = Tailscale's. A Headscale server for tests or self-hosting.
	ControlURL string `json:"controlUrl,omitempty"`
	// Verbose sends tsnet's backend log (very chatty) to the Android log.
	Verbose bool `json:"verbose,omitempty"`
}

// StateDirName is the only directory name Logout removes (a safety net against a wrong path).
const StateDirName = "tailnet"

func (c Config) validate() error {
	if c.Dir == "" || !filepath.IsAbs(c.Dir) || filepath.Base(c.Dir) != StateDirName {
		return fmt.Errorf("state dir must be an absolute path ending in /%s", StateDirName)
	}
	if c.ControlURL != "" && !strings.HasPrefix(c.ControlURL, "https://") && !strings.HasPrefix(c.ControlURL, "http://") {
		return errors.New("control URL must be http(s)")
	}
	return nil
}

// sameNode reports whether a running node with config c can serve d as it is. The auth key only matters for the first
// registration (the app drops it once the node is logged in), so it does not count.
func (c Config) sameNode(d Config) bool {
	return c.Dir == d.Dir && c.Hostname == d.Hostname && c.ControlURL == d.ControlURL && c.Verbose == d.Verbose
}

// The node's states for the app (Status.State).
const (
	StateOff           = "off"           // not started (or stopped by the app)
	StateStarting      = "starting"      // started, not yet connected (also logging in with a key)
	StateNeedsLogin    = "needsLogin"    // waiting for an interactive login (Status.AuthURL) or a key
	StateNeedsApproval = "needsApproval" // logged in, an admin still has to approve the device
	StateRunning       = "running"       // connected: the proxy reaches the tailnet
	StateStopped       = "stopped"       // logged in but switched off on the coordination side
	StateError         = "error"         // could not start (Status.Error)
)

// appState maps tsnet's backend state. NeedsLogin without a login URL is the short phase right after the start (or
// a key login in progress), so it counts as starting.
func appState(backend, authURL string) string {
	switch backend {
	case ipn.Running.String():
		return StateRunning
	case ipn.NeedsMachineAuth.String():
		return StateNeedsApproval
	case ipn.Stopped.String():
		return StateStopped
	case ipn.NeedsLogin.String():
		if authURL != "" {
			return StateNeedsLogin
		}
		return StateStarting
	case ipn.InUseOtherUser.String():
		return StateError
	default: // NoState, Starting
		return StateStarting
	}
}

// Status is the node's state for the app. Version grows with every change of the fields above the counters; the
// counters (connections and bytes through the proxy) change all the time and are read with it.
type Status struct {
	Version   uint64 `json:"v"`
	State     string `json:"state"`
	IP        string `json:"ip,omitempty"`
	Tailnet   string `json:"tailnet,omitempty"`
	DNSSuffix string `json:"dnsSuffix,omitempty"`
	DNSName   string `json:"dnsName,omitempty"`
	Peers     int    `json:"peers"`
	Online    int    `json:"online"`
	AuthURL   string `json:"authUrl,omitempty"`
	Error     string `json:"error,omitempty"`
	Health    string `json:"health,omitempty"`

	Conns   int64 `json:"conns"`   // open connections through the proxy
	Total   int64 `json:"total"`   // connections since the start
	Rx      int64 `json:"rx"`      // bytes from the tailnet
	Tx      int64 `json:"tx"`      // bytes to the tailnet
	LastUse int64 `json:"lastUse"` // unix ms of the last byte through the proxy (or connection opened or closed), 0 = none
}

func (s Status) sameAs(o Status) bool {
	return s.State == o.State && s.IP == o.IP && s.Tailnet == o.Tailnet && s.DNSSuffix == o.DNSSuffix &&
		s.DNSName == o.DNSName && s.Peers == o.Peers && s.Online == o.Online && s.AuthURL == o.AuthURL &&
		s.Error == o.Error && s.Health == o.Health
}

// Proxy is how the app reaches the tailnet: SOCKS5 with username/password on the loopback.
type Proxy struct {
	Addr string `json:"addr,omitempty"`
	User string `json:"user,omitempty"`
	Pass string `json:"pass,omitempty"`
}

const (
	proxyUser = "navi"
	// dialWait bounds how long a proxied connection waits for the node to connect (a start takes 1–3 s).
	dialWait = 15 * time.Second
	// logoutWait bounds a logout of a node that first has to connect (so the coordination server forgets it).
	logoutWait = 10 * time.Second
)

// Node is the one tailnet node of the process. All methods are safe for concurrent use.
type Node struct {
	logf logger.Logf // the few lines worth keeping (start, state, errors)

	mu     sync.Mutex // start, stop, logout
	cfg    Config
	srv    *tsnet.Server
	lc     *local.Client
	ln     net.Listener
	pass   string
	cancel context.CancelFunc

	stMu    sync.Mutex
	st      Status
	changed chan struct{} // closed and replaced on every change of st

	open, total, rx, tx, lastUse atomic.Int64
}

// NewNode returns a stopped node; logf receives the node's own log lines.
func NewNode(logf logger.Logf) *Node {
	if logf == nil {
		logf = logger.Discard
	}
	return &Node{logf: logf, st: Status{State: StateOff}, changed: make(chan struct{})}
}

// Start brings the node up with cfg (state dir, hostname, key, control server) and opens the proxy. It returns once
// the backend runs; connecting continues in the background (Status, Await). A node already running with the same
// config stays as it is.
func (n *Node) Start(cfg Config) error {
	if err := cfg.validate(); err != nil {
		n.update(func(s *Status) { *s = Status{State: StateError, Error: err.Error()} })
		return err
	}
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.srv != nil && n.cfg.sameNode(cfg) {
		return nil
	}
	n.stopLocked()
	n.update(func(s *Status) { *s = Status{State: StateStarting} })

	var verbose logger.Logf
	if cfg.Verbose {
		verbose = logger.WithPrefix(n.logf, "tsnet: ")
	}
	srv := &tsnet.Server{
		Dir:        cfg.Dir,
		Hostname:   cfg.Hostname,
		AuthKey:    cfg.AuthKey,
		ControlURL: cfg.ControlURL,
		Logf:       verbose,
		UserLogf:   n.userLogf,
	}
	fail := func(err error) error {
		srv.Close()
		n.update(func(s *Status) { *s = Status{State: StateError, Error: err.Error()} })
		n.logf("start failed: %v", err)
		return err
	}
	if err := srv.Start(); err != nil {
		return fail(err)
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return fail(err)
	}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return fail(err)
	}
	pass, err := randomHex(16)
	if err != nil {
		ln.Close()
		return fail(err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	socks := &socks5.Server{Logf: n.socksLogf, Dialer: n.dialer(srv), Username: proxyUser, Password: pass}
	go socks.Serve(ln)
	n.cfg, n.srv, n.lc, n.ln, n.pass, n.cancel = cfg, srv, lc, ln, pass, cancel
	n.total.Store(0)
	n.rx.Store(0)
	n.tx.Store(0)
	go n.watch(ctx, lc)
	n.logf("started %q (control %s)", cfg.Hostname, controlName(cfg.ControlURL))
	return nil
}

// Stop closes the proxy and the node; the state on disk stays (the next Start reconnects without a login).
func (n *Node) Stop() {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.stopLocked()
}

func (n *Node) stopLocked() {
	if n.srv == nil {
		return
	}
	n.cancel()
	n.ln.Close()
	n.srv.Close()
	n.srv, n.lc, n.ln, n.pass, n.cancel = nil, nil, nil, "", nil
	n.update(func(s *Status) { *s = Status{State: StateOff} })
	n.logf("stopped")
}

// Logout signs the node out of the tailnet (the coordination server forgets its key) and removes its state. A
// stopped node with state on disk is started first (bounded), so the coordination server learns about it.
func (n *Node) Logout(cfg Config) error {
	if err := cfg.validate(); err != nil {
		return err
	}
	if n.Status().State == StateOff && hasState(cfg.Dir) {
		cfg.AuthKey = ""
		if err := n.Start(cfg); err == nil {
			n.awaitState(StateRunning, logoutWait)
		}
	}
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.lc != nil {
		ctx, cancel := context.WithTimeout(context.Background(), logoutWait)
		if err := n.lc.Logout(ctx); err != nil {
			n.logf("logout: %v", err)
		}
		cancel()
	}
	n.stopLocked()
	if err := os.RemoveAll(cfg.Dir); err != nil {
		return err
	}
	n.logf("logged out")
	return nil
}

func hasState(dir string) bool {
	_, err := os.Stat(filepath.Join(dir, "tailscaled.state"))
	return err == nil
}

// Status is the current state with the proxy's counters.
func (n *Node) Status() Status {
	n.stMu.Lock()
	s := n.st
	n.stMu.Unlock()
	s.Conns, s.Total, s.Rx, s.Tx, s.LastUse = n.open.Load(), n.total.Load(), n.rx.Load(), n.tx.Load(), n.lastUse.Load()
	return s
}

// Await returns once the status version is above after, or after timeout (then the unchanged status). The app's
// watcher thread blocks here instead of polling.
func (n *Node) Await(after uint64, timeout time.Duration) Status {
	n.stMu.Lock()
	v, ch := n.st.Version, n.changed
	n.stMu.Unlock()
	if v <= after {
		t := time.NewTimer(timeout)
		select {
		case <-ch:
		case <-t.C:
		}
		t.Stop()
	}
	return n.Status()
}

func (n *Node) awaitState(want string, timeout time.Duration) bool {
	end := time.Now().Add(timeout)
	s := n.Status()
	for s.State != want {
		left := time.Until(end)
		if left <= 0 {
			return false
		}
		s = n.Await(s.Version, left)
	}
	return true
}

// NetworkChanged makes the node look at the network again now (Android tells the app; the node itself would only
// notice within ten minutes): new local addresses, a new path to its peers.
func (n *Node) NetworkChanged() {
	n.mu.Lock()
	srv := n.srv
	n.mu.Unlock()
	if srv == nil {
		return
	}
	if nm, ok := srv.Sys().NetMon.GetOK(); ok {
		nm.InjectEvent()
	}
}

// Proxy is the SOCKS5 address and credential while the node runs.
func (n *Node) Proxy() Proxy {
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.ln == nil {
		return Proxy{}
	}
	return Proxy{Addr: n.ln.Addr().String(), User: proxyUser, Pass: n.pass}
}

// update changes the status under its lock; a real change bumps the version and wakes Await.
func (n *Node) update(f func(*Status)) {
	n.stMu.Lock()
	defer n.stMu.Unlock()
	old := n.st
	f(&n.st)
	n.st.Version = old.Version
	if n.st.sameAs(old) {
		return
	}
	n.st.Version++
	close(n.changed)
	n.changed = make(chan struct{})
}

// watch follows the backend's notifications; each one that may change the status refreshes it (coalesced).
func (n *Node) watch(ctx context.Context, lc *local.Client) {
	kick := make(chan struct{}, 1)
	go func() {
		for {
			select {
			case <-ctx.Done():
				return
			case <-kick:
				n.refresh(ctx, lc)
				// Coalesce bursts (a netmap brings many peer changes at once).
				select {
				case <-ctx.Done():
					return
				case <-time.After(250 * time.Millisecond):
				}
			}
		}
	}()
	poke := func() {
		select {
		case kick <- struct{}{}:
		default:
		}
	}
	for ctx.Err() == nil {
		w, err := lc.WatchIPNBus(ctx, ipn.NotifyInitialState|ipn.NotifyNoNetMap|ipn.NotifyPeerChanges)
		if err != nil {
			if ctx.Err() == nil {
				n.logf("watch: %v", err)
				time.Sleep(time.Second)
			}
			continue
		}
		for {
			nt, err := w.Next()
			if err != nil {
				break
			}
			if nt.ErrMessage != nil {
				msg := *nt.ErrMessage
				n.logf("backend error: %s", msg)
				n.update(func(s *Status) { s.Error = msg })
			}
			if nt.State != nil || nt.BrowseToURL != nil || nt.LoginFinished != nil || nt.SelfChange != nil ||
				nt.PeersChanged != nil || nt.PeersRemoved != nil || nt.Health != nil {
				poke()
			}
		}
		w.Close()
	}
}

func (n *Node) refresh(ctx context.Context, lc *local.Client) {
	st, err := lc.Status(ctx)
	if err != nil {
		if ctx.Err() == nil {
			n.logf("status: %v", err)
		}
		return
	}
	next := statusOf(st)
	n.update(func(s *Status) {
		prevState := s.State
		errMsg := s.Error
		*s = next
		// A backend error stays until the node connects (it explains why it does not).
		if next.State != StateRunning {
			s.Error = errMsg
		}
		if prevState != next.State {
			n.logf("state %s", next.State)
		}
	})
}

// statusOf maps tsnet's status to the app's (without counters and version).
func statusOf(st *ipnstate.Status) Status {
	s := Status{State: appState(st.BackendState, st.AuthURL)}
	if s.State == StateNeedsLogin {
		s.AuthURL = st.AuthURL
	}
	for _, ip := range st.TailscaleIPs {
		if ip.Is4() {
			s.IP = ip.String()
			break
		}
	}
	if s.IP == "" && len(st.TailscaleIPs) > 0 {
		s.IP = st.TailscaleIPs[0].String()
	}
	if st.CurrentTailnet != nil {
		s.Tailnet = st.CurrentTailnet.Name
		s.DNSSuffix = strings.TrimSuffix(st.CurrentTailnet.MagicDNSSuffix, ".")
	}
	if s.DNSSuffix == "" {
		s.DNSSuffix = strings.TrimSuffix(st.MagicDNSSuffix, ".")
	}
	if st.Self != nil {
		s.DNSName = strings.TrimSuffix(st.Self.DNSName, ".")
	}
	for _, p := range st.Peer {
		s.Peers++
		if p.Online {
			s.Online++
		}
	}
	if len(st.Health) > 0 {
		s.Health = st.Health[0]
	}
	return s
}

// dialer is the proxy's way into the tailnet: it waits (bounded) while the node connects, gives up at once while it
// waits for a person (login, approval), and counts connections and bytes for the app's idle rule. A connection it
// cannot make becomes a [failConn], never a refusal: see there.
func (n *Node) dialer(srv *tsnet.Server) func(ctx context.Context, network, addr string) (net.Conn, error) {
	return func(_ context.Context, network, addr string) (net.Conn, error) {
		// Not the SOCKS server's context: it allows 5 s, a node still starting on a slow box may need more.
		ctx, cancel := context.WithTimeout(context.Background(), dialWait)
		defer cancel()
		err := n.awaitDialable(ctx)
		var c net.Conn
		if err == nil {
			c, err = dialTailnet(ctx, srv, network, addr)
		}
		if err != nil {
			n.logf("dial %s: %v", redactAddr(addr), err)
			return newFailConn(err.Error()), nil
		}
		n.open.Add(1)
		n.total.Add(1)
		n.lastUse.Store(time.Now().UnixMilli())
		return &meteredConn{Conn: c, n: n}, nil
	}
}

// dialTailnet connects to addr only through the tunnel (a peer or a subnet route): tsnet's own Dial would reach any
// other address over the device's network, outside the tunnel — for a tailnet address that has gone (the peer offline
// or removed) the request, tokens included, would go to whatever answers it there.
func dialTailnet(ctx context.Context, srv *tsnet.Server, network, addr string) (net.Conn, error) {
	d, ok := srv.Sys().Dialer.GetOK()
	if !ok {
		return nil, errors.New("tailnet not started")
	}
	ipp, viaTailnet, err := d.UserDialPlan(ctx, network, addr)
	if err != nil {
		return nil, err
	}
	if !viaTailnet {
		return nil, fmt.Errorf("%s is not in the tailnet", redactAddr(addr))
	}
	return srv.Dial(ctx, network, ipp.String())
}

// awaitDialable returns once the node runs, at once with an error while it waits for a person or is off, or when ctx
// ends. Right after a start the backend passes through states in which tsnet's own Dial fails at once.
func (n *Node) awaitDialable(ctx context.Context) error {
	for {
		s := n.Status()
		switch s.State {
		case StateRunning:
			return nil
		case StateNeedsLogin, StateNeedsApproval, StateStopped, StateError, StateOff:
			return fmt.Errorf("tailnet not connected (%s)", s.State)
		}
		left := time.Second
		if d, ok := ctx.Deadline(); ok {
			left = time.Until(d)
		}
		if left <= 0 || ctx.Err() != nil {
			return fmt.Errorf("tailnet still connecting")
		}
		n.Await(s.Version, left)
	}
}

// newFailConn stands in for a tailnet connection that could not be made: the SOCKS server reports success and the
// client then gets an answer instead of a refused connection. A refused proxy makes HTTP clients try the next route,
// and Android's (OkHttp) always tries a direct connection last: for a tailnet address that would send the request,
// tokens included, to whatever answers that address outside the tunnel. So a plain HTTP request gets "502 Bad
// Gateway" with the reason, and a TLS ClientHello a fatal TLS alert (the client may then still try directly, but TLS
// keeps the request from anyone without the server's certificate).
func newFailConn(reason string) net.Conn {
	app, gw := net.Pipe()
	go func() {
		defer gw.Close()
		gw.SetDeadline(time.Now().Add(5 * time.Second))
		first := make([]byte, 1)
		if _, err := io.ReadFull(gw, first); err != nil {
			return
		}
		go io.Copy(io.Discard, gw) // the rest of the request
		if first[0] == 0x16 {      // a TLS handshake record
			gw.Write([]byte{0x15, 0x03, 0x03, 0x00, 0x02, 0x02, 0x28}) // fatal alert: handshake_failure
			return
		}
		body := "Navi tailnet: " + reason + "\n"
		fmt.Fprintf(gw, "HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain\r\nContent-Length: %d\r\nConnection: close\r\n\r\n%s", len(body), body)
	}()
	return failConn{app}
}

// failConn is a pipe with TCP addresses: the SOCKS server puts the local one into its reply.
type failConn struct{ net.Conn }

func (failConn) LocalAddr() net.Addr  { return &net.TCPAddr{IP: net.IPv4zero} }
func (failConn) RemoteAddr() net.Addr { return &net.TCPAddr{IP: net.IPv4zero} }

// meteredConn counts the bytes of one proxied connection and its end.
type meteredConn struct {
	net.Conn
	n    *Node
	once sync.Once
}

// Read and Write also mark the last use: an idle keep-alive connection does not count as use, a stream does.
func (c *meteredConn) Read(b []byte) (int, error) {
	k, err := c.Conn.Read(b)
	if k > 0 {
		c.n.rx.Add(int64(k))
		c.n.lastUse.Store(time.Now().UnixMilli())
	}
	return k, err
}

func (c *meteredConn) Write(b []byte) (int, error) {
	k, err := c.Conn.Write(b)
	if k > 0 {
		c.n.tx.Add(int64(k))
		c.n.lastUse.Store(time.Now().UnixMilli())
	}
	return k, err
}

func (c *meteredConn) Close() error {
	c.once.Do(func() {
		c.n.open.Add(-1)
		c.n.lastUse.Store(time.Now().UnixMilli())
	})
	return c.Conn.Close()
}

// userLogf keeps tsnet's few user-facing lines, except the login URL it repeats every few seconds (it is in the
// status; a log line would hand it to anyone who reads the log).
func (n *Node) userLogf(format string, args ...any) {
	msg := fmt.Sprintf(format, args...)
	if strings.Contains(msg, "To start this tsnet server") || strings.Contains(msg, "running state path") {
		return
	}
	n.logf("%s", msg)
}

// socksLogf drops the per-connection noise of clients that went away; real failures are logged by the dialer.
func (n *Node) socksLogf(format string, args ...any) {}

func randomHex(nbytes int) (string, error) {
	b := make([]byte, nbytes)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return hex.EncodeToString(b), nil
}

// controlName is the control server for the log: Tailscale's, or the host of a custom one.
func controlName(url string) string {
	if url == "" {
		return "tailscale"
	}
	h := strings.TrimPrefix(strings.TrimPrefix(url, "https://"), "http://")
	if i := strings.IndexAny(h, "/?"); i >= 0 {
		h = h[:i]
	}
	return h
}

// redactAddr keeps a tailnet IP for the log but not a host name the person reaches (only that it was a name).
func redactAddr(addr string) string {
	host, port, err := net.SplitHostPort(addr)
	if err != nil {
		return "?"
	}
	if _, err := netip.ParseAddr(host); err == nil {
		return addr
	}
	return "<name>:" + port
}
