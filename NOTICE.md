# Third-party notices

All of Navi's repository, code and media, is under the MIT licence ([`LICENSE`](LICENSE)). This file lists what the APK ships of others, and what
the repository only uses while building or testing. The full licence texts travel with the APK
(`app/src/main/assets/licenses/navi.txt`, `plugins/tailscale/src/main/assets/licenses/tailnet.txt`) and are listed on
the TV under Einstellungen → System → Open Source.

## Shipped in the APK

| Part | Where | Licence |
|---|---|---|
| Kotlin standard library (JetBrains) | compiled into the app (R8 keeps what is used) | Apache-2.0 |
| Material Symbols (Google), the icons | `app/src/main/res/drawable/ic_*.xml` (`tools/fetch_icons.py`) | Apache-2.0 |
| Go runtime and standard library | `libnavitailnet.so` (`plugins/tailscale/go`) | BSD-3-Clause + Go PATENTS grant |
| tailscale.com (tsnet) v1.106.0 | `libnavitailnet.so` | BSD-3-Clause + PATENTS grant |
| github.com/tailscale/wireguard-go | `libnavitailnet.so` | MIT |
| gvisor.dev/gvisor | `libnavitailnet.so` | Apache-2.0 |
| golang.org/x/crypto, net, sync, sys, term, text, time, exp | `libnavitailnet.so` | BSD-3-Clause + PATENTS grant |
| github.com/gaissmai/bart | `libnavitailnet.so` | MIT |
| github.com/go-json-experiment/json | `libnavitailnet.so` | BSD-3-Clause |
| github.com/golang/groupcache, github.com/google/btree, go4.org/mem | `libnavitailnet.so` | Apache-2.0 |
| github.com/huin/goupnp | `libnavitailnet.so` | BSD-2-Clause |
| github.com/klauspost/compress | `libnavitailnet.so` | Apache-2.0, parts BSD-3-Clause and MIT |
| go4.org/netipx | `libnavitailnet.so` | BSD-3-Clause |

The Go modules are exactly those the Android build links (`plugins/tailscale/go/licenses.sh` regenerates
`tailnet.txt` from `go list`; versions in `plugins/tailscale/go/go.mod`).

Navi's own media — the design's art (`art/design`, `assets/design`), the console pictures (`art/sources`,
`assets/sources`, without brand logos), the weather pictures (`art/weather`, `assets/weather`), the synthesised sounds
(`tools/soundgen`, `assets/sounds`) and the song „Waldlicht“ (`art/music`, `assets/sounds/music.m4a`) — were made for
Navi and are MIT like the code. The weather pictures were generated with an image model; their provenance (C2PA) is
embedded in `art/weather/*.png`. The fonts are the system's (Roboto on Android TV); none are shipped.

## Not shipped

- **Spotify Web Playback SDK:** loaded at run time from Spotify (`sdk.scdn.co`) into Navi's hidden WebView when
  Spotify plays on the TV; Spotify's own terms apply.
- **Build and test tools:** Gradle, the Android Gradle Plugin, the Android SDK and NDK, Go (all fetched by
  `scripts/setup.sh` or Gradle); JUnit 4 (EPL-1.0) and `com.vaadin.external.google:android-json` (Apache-2.0) for the
  JVM tests only; Headscale (BSD-3-Clause), built by `tools/tailnet_dev.sh` into the git-ignored `build/` for local
  tests only.

## Trademarks

PlayStation, PS5 (Sony Interactive Entertainment), Nintendo Switch (Nintendo), Xbox (Microsoft), Samsung, Tizen,
Swisscom, Wingo, Spotify, Jellyfin, Home Assistant, Tailscale, Android and Google are trademarks of their owners. Navi
is not affiliated with or endorsed by any of them; the names only say what Navi works with. The PlayStation and
Nintendo plugins are unofficial (README → Unofficial plugins).
