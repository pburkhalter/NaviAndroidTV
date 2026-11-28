// The dev tailnet's peer "media" (tools/tailnet_dev.sh): a tsnet node on the Mac that serves, on its tailnet address
// port 80, what the owner's media node would — the demo library's clips (build/demo-media, with HTTP range requests
// for the player's seeks), a test picture and test downloads — so the emulator's Navi can be tried through a real
// tunnel without touching the owner's tailnet.
//
//	GET /<file>        the demo clips and subtitles (tools/demo_media fetch)
//	GET /picture.png   a 1280×720 test picture
//	GET /big/<MB>      <MB> megabytes of pseudo-random bytes (throughput)
//	GET /ws            a WebSocket that says "hello <host>" and closes
//	GET /ping          "pong <hostname>"
package main

import (
	"context"
	"crypto/sha1"
	"encoding/base64"
	"flag"
	"fmt"
	"image"
	"image/color"
	"image/png"
	"io"
	"log"
	"math/rand"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	"tailscale.com/tsnet"
)

func main() {
	dir := flag.String("dir", "", "state directory")
	control := flag.String("control", "", "coordination server (Headscale)")
	key := flag.String("key", "", "pre-auth key (first start only)")
	media := flag.String("media", "", "directory with the demo clips")
	name := flag.String("hostname", "media", "node name")
	flag.Parse()

	s := &tsnet.Server{Dir: *dir, Hostname: *name, ControlURL: *control, AuthKey: *key, UserLogf: log.Printf}
	defer s.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	st, err := s.Up(ctx)
	cancel()
	if err != nil {
		log.Fatalf("up: %v", err)
	}
	ln, err := s.Listen("tcp", ":80")
	if err != nil {
		log.Fatalf("listen: %v", err)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("/ping", func(w http.ResponseWriter, r *http.Request) { fmt.Fprintf(w, "pong %s\n", *name) })
	mux.HandleFunc("/picture.png", picture)
	mux.HandleFunc("/big/", big)
	mux.HandleFunc("/ws", websocket)
	if *media != "" {
		mux.Handle("/", logged(http.FileServer(http.Dir(*media))))
	}
	dns := strings.TrimSuffix(st.Self.DNSName, ".")
	log.Printf("ready: http://%s/ and http://%s/", st.TailscaleIPs[0], dns)
	go func() {
		sig := make(chan os.Signal, 1)
		signal.Notify(sig, syscall.SIGINT, syscall.SIGTERM)
		<-sig
		ln.Close()
	}()
	if err := http.Serve(ln, mux); err != nil && !strings.Contains(err.Error(), "closed") {
		log.Printf("serve: %v", err)
	}
}

func logged(h http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		log.Printf("%s %s range=%q from %s", r.Method, r.URL.Path, r.Header.Get("Range"), r.RemoteAddr)
		h.ServeHTTP(w, r)
	})
}

func picture(w http.ResponseWriter, r *http.Request) {
	img := image.NewRGBA(image.Rect(0, 0, 1280, 720))
	for y := 0; y < 720; y++ {
		for x := 0; x < 1280; x++ {
			img.Set(x, y, color.RGBA{uint8(x / 5), uint8(y / 3), 160, 255})
		}
	}
	w.Header().Set("Content-Type", "image/png")
	png.Encode(w, img)
}

// websocket answers the upgrade (RFC 6455), sends one text message "hello <hostname>" and closes: enough to see a
// WebSocket (Navi's raw-socket path, core SocketProxy) arrive through the tunnel.
func websocket(w http.ResponseWriter, r *http.Request) {
	key := r.Header.Get("Sec-WebSocket-Key")
	hj, ok := w.(http.Hijacker)
	if key == "" || !ok {
		http.Error(w, "websocket only", http.StatusBadRequest)
		return
	}
	c, buf, err := hj.Hijack()
	if err != nil {
		return
	}
	defer c.Close()
	h := sha1.Sum([]byte(key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
	fmt.Fprintf(buf, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: %s\r\n\r\n",
		base64.StdEncoding.EncodeToString(h[:]))
	msg := []byte("hello " + r.Host)
	buf.Write([]byte{0x81, byte(len(msg))})
	buf.Write(msg)
	buf.Write([]byte{0x88, 0})
	buf.Flush()
	log.Printf("websocket from %s", r.RemoteAddr)
	time.Sleep(200 * time.Millisecond)
}

func big(w http.ResponseWriter, r *http.Request) {
	mb, err := strconv.Atoi(strings.TrimPrefix(r.URL.Path, "/big/"))
	if err != nil || mb <= 0 || mb > 4096 {
		http.Error(w, "GET /big/<MB>", http.StatusBadRequest)
		return
	}
	n := int64(mb) << 20
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Content-Length", strconv.FormatInt(n, 10))
	t0 := time.Now()
	k, _ := io.CopyN(w, rand.New(rand.NewSource(1)), n)
	d := time.Since(t0)
	log.Printf("big %d MB to %s in %v (%.1f Mbit/s)", k>>20, r.RemoteAddr, d.Round(time.Millisecond), float64(k)*8/d.Seconds()/1e6)
}
