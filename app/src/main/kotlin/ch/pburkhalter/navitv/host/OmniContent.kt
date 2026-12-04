package ch.pburkhalter.navitv.host

import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem

internal sealed interface OmniContent {
    class Video(val details: MediaDetails, val episode: MediaItem?) : OmniContent
    class Audio(val entry: MusicEntry, val play: Boolean) : OmniContent
}
