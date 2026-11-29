"""Streams for the demo library's player on the emulator (player/DemoMedia.kt, config `ui.demoMedia`).

    python3 -I tools/demo_media/demo_media.py fetch    # public test clips → build/demo-media (git-ignored), the movie's
                                                       # trickplay tiles (trickplay.swift, macOS)
    python3 -I tools/demo_media/demo_media.py serve [--port 8642] [--srt-delay S] [--spin-up S] [--rate B]

`serve` answers HTTP range requests (the platform player seeks with them; `python3 -m http.server` has none) on
127.0.0.1, which the emulator reaches as 10.0.2.2. It logs whether the player's auth header arrived. Test knobs:
--srt-delay makes .srt answers wait like a media server extracting a track, --spin-up holds the first video request
like a sleeping disk (GET /spindown arms it again), --rate limits video bodies to B bytes per second (stalls).
The clips are third-party test videos and stay out of the repo; the subtitles next to this file are our own.
"""
import argparse
import http.server
import os
import re
import shutil
import socketserver
import subprocess
import sys
import threading
import time
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(os.path.dirname(os.path.dirname(HERE)), "build", "demo-media")
CLIPS = {
    # A test card with a running clock: shows whether seeks land.
    "movie.mp4": "https://media.w3.org/2010/05/video/movie_300.mp4",
    "e1.mp4": "https://media.w3.org/2010/05/sintel/trailer.mp4",
    "e2.mp4": "https://media.w3.org/2010/05/bunny/trailer.mp4",
    "hd.mp4": "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/1080/Big_Buck_Bunny_1080_10s_5MB.mp4",
}
SUBTITLES = ("movie.de.srt", "movie.en.vtt")
TYPES = {".mp4": "video/mp4", ".srt": "application/x-subrip", ".vtt": "text/vtt", ".jpg": "image/jpeg"}


def fetch():
    os.makedirs(ROOT, exist_ok=True)
    for name, url in CLIPS.items():
        path = os.path.join(ROOT, name)
        if os.path.isfile(path):
            print("have", name)
            continue
        print("fetch", name, "←", url)
        # Some hosts refuse urllib's default user agent.
        req = urllib.request.Request(url, headers={"User-Agent": "navi-demo-media/1"})
        with urllib.request.urlopen(req, timeout=60) as r, open(path + ".part", "wb") as f:
            shutil.copyfileobj(r, f)
        os.replace(path + ".part", path)
    for name in SUBTITLES:
        shutil.copyfile(os.path.join(HERE, name), os.path.join(ROOT, name))
    # The movie's trickplay tiles (DemoMedia: every 2 s, 320 px, 10 × 10 a tile → 2 tiles), made on the Mac.
    if not os.path.isfile(os.path.join(ROOT, "movie-trickplay-0.jpg")):
        if shutil.which("swift"):
            subprocess.run(["swift", os.path.join(HERE, "trickplay.swift"), os.path.join(ROOT, "movie.mp4"),
                            os.path.join(ROOT, "movie-trickplay"), "2", "320", "10", "10"], check=True)
        else:
            print("no swift: the movie has no trickplay previews")
    print("ready in", ROOT)


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    opts = None
    lock = threading.Lock()
    ready_at = None

    def log_message(self, fmt, *args):
        pass

    def do_HEAD(self):
        self.serve(head=True)

    def do_GET(self):
        self.serve(head=False)

    def empty(self, status, headers=()):
        self.send_response(status)
        for k, v in headers:
            self.send_header(k, v)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def spin_up(self):
        if self.opts.spin_up <= 0:
            return
        with Handler.lock:
            if Handler.ready_at is None:
                Handler.ready_at = time.time() + self.opts.spin_up
            wait = Handler.ready_at - time.time()
        if wait > 0:
            time.sleep(wait)

    def serve(self, head):
        name = os.path.basename(self.path.split("?")[0])
        rng = self.headers.get("Range")
        auth = "yes" if self.headers.get("Authorization", "").startswith("MediaBrowser") else "no"
        sys.stderr.write("%s %s %s auth=%s range=%s\n" % (time.strftime("%H:%M:%S"), self.command, name, auth, rng))
        if name == "spindown":
            with Handler.lock:
                Handler.ready_at = None
            return self.empty(204)
        path = os.path.join(ROOT, name)
        if not os.path.isfile(path):
            return self.empty(404)
        if name.endswith(".mp4"):
            self.spin_up()
        if name.endswith(".srt") and self.opts.srt_delay > 0:
            time.sleep(self.opts.srt_delay)
        size = os.path.getsize(path)
        start, end, status = 0, size - 1, 200
        m = re.match(r"bytes=(\d*)-(\d*)", rng or "")
        if m:
            if m.group(1):
                start = int(m.group(1))
                if m.group(2):
                    end = min(int(m.group(2)), size - 1)
            elif m.group(2):
                start = max(0, size - int(m.group(2)))
            if start >= size or end < start:
                return self.empty(416, [("Content-Range", "bytes */%d" % size)])
            status = 206
        self.send_response(status)
        self.send_header("Content-Type", TYPES.get(os.path.splitext(name)[1], "application/octet-stream"))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(end - start + 1))
        if status == 206:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        if head:
            return
        slow = self.opts.rate > 0 and name.endswith(".mp4")
        with open(path, "rb") as f:
            f.seek(start)
            left = end - start + 1
            try:
                while left > 0:
                    chunk = f.read(min(4096 if slow else 65536, left))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    left -= len(chunk)
                    if slow:
                        time.sleep(len(chunk) / self.opts.rate)
            except (BrokenPipeError, ConnectionResetError):
                pass


class Server(http.server.ThreadingHTTPServer):
    def server_bind(self):
        # HTTPServer.server_bind resolves the host name (getfqdn), which hangs without reverse DNS.
        socketserver.TCPServer.server_bind(self)
        self.server_name, self.server_port = "navi-demo", self.server_address[1]


def serve(opts):
    if not os.path.isdir(ROOT):
        sys.exit("no clips in %s: run `fetch` first" % ROOT)
    Handler.opts = opts
    sys.stderr.write("serving %s on 127.0.0.1:%d (the emulator: http://10.0.2.2:%d/)\n" % (ROOT, opts.port, opts.port))
    Server(("127.0.0.1", opts.port), Handler).serve_forever()


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("fetch")
    s = sub.add_parser("serve")
    s.add_argument("--port", type=int, default=8642)
    s.add_argument("--srt-delay", type=float, default=0.0)
    s.add_argument("--spin-up", type=float, default=0.0)
    s.add_argument("--rate", type=float, default=0.0)
    opts = p.parse_args()
    fetch() if opts.cmd == "fetch" else serve(opts)


if __name__ == "__main__":
    main()
