# Store listing drafts (Google Play, Android TV)

Drafts for Play Console → Grow → Store presence → Main store listing, German (default) and English. Limits: title ≤ 30,
short description ≤ 80, full description ≤ 4000 characters (checked with `python3 -I tools/storeshots/listing_check.py`).
Other companies' names appear only to say what Navi works with (Play's metadata policy: no logos, no claims of a
partnership, no keyword lists); the last paragraph says Navi is independent. Before publishing: the owner's choice of
the name (play-store.md → Policy → P1) and on Spotify (P8): the texts describe the Play build with Spotify; without
it the MUSIK/MUSIC paragraph and the name in the last paragraph go. Play's TV opt-in wants "Android TV" in the
description: it is in the first sentence.

## Deutsch (de-DE, Standardsprache)

**Titel:** Navi – Filme, Serien, Zuhause

**Kurzbeschreibung:** Deine Mediathek und dein Zuhause auf einer ruhigen Startseite für Android TV.

**Beschreibung:**

```
Navi ist eine ruhige, schnelle Startseite für Android TV: deine Filme und Serien und dein Zuhause auf einen Blick, mit grossen Bildern und einer leuchtenden Fee, die dem Fokus folgt.

ANSEHEN
• Deine eigene Jellyfin-Mediathek: Weiterschauen, Als Nächstes, Neu hinzugefügt, Filme und Serien nach Genre, Sammlungen, Besetzung
• Eigener Player: Tonspuren, Untertitel, Qualität, Kapitel, Intro überspringen, Spulen-Vorschau
• Profile für die ganze Familie, auf Wunsch mit PIN
• Anfragen über Seerr: Titel, die noch fehlen, direkt vom Sofa aus wünschen

ZUHAUSE
• Home Assistant: Lichter, Storen, Heizung und Szenen mit der Fernbedienung steuern
• Das Wetter deines Zuhauses auf der Startseite

MUSIK
• Dein Spotify-Konto: zuletzt gehört, Playlists, Künstler und Wiedergabe auf deinen Geräten

FERNSEHER UND QUELLEN
• Samsung-Fernseher: Eingänge umschalten und Lautstärke über die lokale Schnittstelle des Fernsehers
• Konsolen und Player an den HDMI-Eingängen als eigene Quellen

EINRICHTEN OHNE TIPPEN
• Ein Assistent führt durch alles; Adressen und Anmeldungen gibst du bequem am Handy ein (QR-Code)
• Alles ausser der Mediathek ist freiwillig
• „Beispiele ansehen“ zeigt Navi mit erfundenen Filmen und Geräten, ganz ohne Konten

FÜR TÜFTLER
• Lokale REST-Schnittstelle und MCP für Home Assistant und KI-Assistenten, nur mit gekoppelten Geräten
• Fernzugang zur eigenen Mediathek über dein Tailscale-Netz
• Zwei Designs (Klar und Fokus), hell und dunkel

DEINE DATEN BLEIBEN BEI DIR
Navi hat kein eigenes Konto, keine Werbung, keine Analyse und keinen eigenen Server. Navi spricht nur mit den Diensten, die du selbst einrichtest, und speichert deine Anmeldungen nur auf dem Fernseher.

Navi braucht für Filme und Serien einen eigenen Jellyfin-Server. Navi ist ein unabhängiges Open-Source-Projekt und steht in keiner Verbindung zu Jellyfin, Spotify, Home Assistant, Samsung, Seerr oder Tailscale; die Namen gehören ihren Inhabern.
```

## English (en-US)

**Title:** Navi – Films, Series, Home

**Short description:** Your media library and smart home on one calm start screen for Android TV.

**Full description:**

```
Navi is a calm, fast start screen for Android TV: your films and series and your home at a glance, with big pictures and a glowing fairy that follows the focus.

WATCH
• Your own Jellyfin library: continue watching, next up, recently added, films and series by genre, collections, cast
• Navi's own player: audio tracks, subtitles, quality, chapters, skip intro, seek preview
• Profiles for the whole family, with a PIN if you like
• Requests through Seerr: ask for what is missing, right from the sofa

HOME
• Home Assistant: lights, blinds, heating and scenes with the remote
• Your home's weather on the start screen

MUSIC
• Your Spotify account: recently played, playlists, artists and playback on your devices

TV AND SOURCES
• Samsung TVs: switch inputs and volume through the TV's local interface
• Consoles and players on the HDMI inputs as sources of their own

SET UP WITHOUT TYPING
• An assistant guides you through everything; addresses and logins are typed on your phone (QR code)
• Everything but the media library is optional
• "Look at samples" shows Navi with made-up films and devices, without any account

FOR TINKERERS
• A local REST API and MCP for Home Assistant and AI assistants, for paired devices only
• Remote access to your own library through your Tailscale network
• Two designs (Klar and Fokus), light and dark

YOUR DATA STAYS WITH YOU
Navi has no account of its own, no ads, no analytics and no server of its own. It talks only to the services you set up yourself and keeps your logins on the TV.

Films and series need your own Jellyfin server. Navi is an independent open-source project, not affiliated with Jellyfin, Spotify, Home Assistant, Samsung, Seerr or Tailscale; their names belong to their owners.
```

## Other fields

| Field | Value |
|---|---|
| App category | Apps · Entertainment (alternative: Video Players & Editors) |
| Tags | Media player, Entertainment, Smart home (Play's tag list; up to 5) |
| Contact e-mail | the owner's support address (required, shown publicly; a dedicated one, not a private mailbox) |
| Website | optional: the project page (e.g. GitHub Pages with the privacy policy) |
| Privacy policy | the hosted `docs/release/privacy.html` (play-store.md → Owner) |
| Graphics | `docs/release/graphics/`: `icon-512.png`, `feature-1024x500-<lang>.png`, `tv-banner-1280x720.png`, `screenshots/<lang>/*.jpg` (TV screenshots, 1920×1080) |
