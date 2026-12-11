# Benachrichtigungen — drafts

The owner's feature (2026-12-04): a bell in the header tools of both designs, a small dot while something is unread;
OK opens a compact list worked with the remote, Back closes it and puts the focus back on the bell. Nothing pops up
during playback; entries wait in the list. Only two kinds of entries: a requested title that is now in the library
(„<Titel> ist verfügbar.“, OK opens its details) and a problem of a configured service (with its one action; it goes
by itself when the service is back). „Alle löschen“ clears the list. Requests are approved automatically, so there is
no „neue Anfrage“ or „Status geändert“. Read state and filter per Navi profile.

1920 × 1080. Generator: `docs/designs/fokus/pages_benachrichtigungen.py` (`python3 pages_benachrichtigungen.py`, then
`./render.sh benachrichtigungen_…`; the gallery lists them under „Benachrichtigungen“). The Fokus drafts use
`build.py`, `fokus.css` and Home as the owner chose it (`home_live_einheitlich`). The Klar drafts are HTML styled after
Klar's tokens (`assets/designs/clear/design.json`) and drafts. Titles and names are made up; pictures are the repo's own.

| Draft | Shows |
|---|---|
| `b1-fokus-glocke.jpg` | Fokus Home: the bell with the unread dot (accent) between the profile and the divider; the focus on the Ansehen card |
| `b2-fokus-glocke-fokus.jpg` | the bell focused (white fill, dark bell; the dot keeps a white ring) |
| `b3-fokus-liste.jpg` | the open list: a panel under the bell, its right edge on the content edge, over the dimmed page (the header stays bright, the bell drawn „open“). „Benachrichtigungen · 2 neu“, the filter Meine · Alle (Meine chosen); „Jetzt verfügbar“ with three titles (poster, „Film · angefragt von dir · vor 12 Min.“, a dot on the unread ones); „Dienste“ with „Home Assistant nicht erreichbar · Erneut versuchen“; „Alle löschen“. Focus on the first entry |
| `b4-fokus-liste-alle.jpg` | the filter on „Alle“ (focused): other profiles' titles mixed in by time, „angefragt von Leo“; only one's own entries carry the unread dot |
| `b5-fokus-alle-loeschen.jpg` | the focus on „Alle löschen“; two service problems („Spotify-Anmeldung abgelaufen · Einrichten ›“); the hint „Störungen bleiben, bis der Dienst zurück ist“ |
| `b6-fokus-leer.jpg` | the empty list: „Keine Benachrichtigungen“, one line what will show here; no „Alle löschen“; the focus on the filter |
| `b7-klar-glocke.jpg` | Klar Start: the bell with the dot in the tools (search · settings · profile · bell · divider · clock); the focus on the Ansehen card (rim) |
| `b8-klar-glocke-fokus.jpg` | Klar: the bell focused with the Lichtsaum |
| `b9-klar-liste.jpg` | Klar: the open list as a light glass sheet under the bell over Klar's scrim; the focused entry with the rim, the filter as a tab capsule |
| `b10-fokus-details.jpg` | after OK on „Sternenpfad ist verfügbar.“: its details („Home · Filme · Sternenpfad“), the focus on „▶ Abspielen“, a chip „Neu verfügbar · angefragt von dir“; the bell without its dot |

Since 2026-12-11 (owner: variants A + D of six) the unread bell is drawn in the accent as a whole (line and a faint
fill) with the dot, its focused disc in the accent with the bell dark; the drafts above show the dot alone. Under
„Alle“ other people's unread titles count and carry the row dot too.

## How it works in the drafts

- **Bell:** right of the profile, before the divider and the clock (status next to the clock, the panel opens straight
  under it at the content edge). Dot = something unread for the active profile. Up from the content reaches the tools
  as today; Down from the bell does nothing while the list is closed (or goes to the page like the other tools).
- **List:** sections „Jetzt verfügbar“ (newest first) and „Dienste“; the filter acts only on „Jetzt verfügbar“, the
  service problems show in both. A problem's row is one action (OK = „Erneut versuchen“, „Einrichten ›“ opens the
  service's setup); a title's row opens its details and closes the list.
- **Read:** opening the list marks everything read (the bell's dot goes); the rows keep their dots while the list is
  open, so one sees what was new.
- **Problems** come only from services that are configured and used: „Mediathek nicht erreichbar“ (Jellyfin),
  „Fernzugang getrennt“ (Tailscale, only when signed in), „Home Assistant nicht erreichbar“, „Spotify-Anmeldung
  abgelaufen“.

## Open questions

1. **Bell placement:** between the profile and the divider (drafted), or first in the tools (left of search; in Fokus
   left of the views tool when a page has one)? The drafted place changes the profile's position by one tool.
2. **Bell without anything:** always shown (drafted, empty list b6) or only while there are entries?
3. **Dot colour and problems:** the accent dot for everything, or a different mark (e.g. „!“) while a service is
   down? Fokus allows one accent only; a problem could also show its row without a dot.
4. **Order:** problems at the bottom („Dienste“, drafted) or on top because they are current?
5. **„Alle löschen“:** clears the titles of the filter shown or all of the profile's? Problems stay until the service
   is back (drafted with a hint) — or may they be hidden until they change? Is a confirmation needed (drafted without)?
   Single entries: no delete per row in the drafts (would need a long OK or a second key).
6. **How many:** at most ~30 entries / 14 days per profile? The panel shows about five rows and scrolls with the focus.
7. **„Alle“:** only when the request account may see other users' requests (Seerr's MANAGE_REQUESTS / REQUEST_VIEW);
   do other profiles' entries ever count as unread for me (drafted: no)? Which name shows — the Navi profile's
   („Leo“) or the Seerr user's?
8. **Back after details:** from the details opened through the bell, does Back return to the page under it with the list
   closed (drafted path „Home · Filme · Sternenpfad“) or reopen the list? And should the path rather be
   „Home · Sternenpfad“ since the library was not walked?
9. **The fairy (Klar):** stays silent (the Seerr decision „the fairy announces nothing“) or says „Sternenpfad ist da.“
   once when Navi is in front and nothing plays?
10. **Start's live cards:** should a newly available title also show on Ansehen's card, or only in the list?
11. **API/MCP:** list and clear notifications per profile (`GET/DELETE /api/v1/notifications`), so Home Assistant could
    say „Sternenpfad ist verfügbar“ — wanted?
