package moe.nodan.jmusicbot.audio

import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist
import com.sedmelluq.discord.lavaplayer.track.AudioTrack

/** What happened to a Track intake request. */
sealed interface IntakeOutcome {

    /**
     * [position] is 0 when the Track started playing immediately, otherwise its 1-based Queue position.
     * [attachedPlaylist] is the playlist a single selected Track came from, offered for [TrackIntake.addRest].
     */
    data class Added(val track: AudioTrack, val position: Int, val attachedPlaylist: AudioPlaylist? = null) : IntakeOutcome {
        val startedPlaying: Boolean get() = position == 0
    }

    data class TooLong(val track: AudioTrack) : IntakeOutcome

    /** A whole playlist was queued: [added] of its [total] Tracks; the rest were too long. */
    data class PlaylistAdded(val name: String?, val total: Int, val added: Int) : IntakeOutcome

    /** Search results; the caller lets the user pick one and passes it to [TrackIntake.add]. */
    data class Choices(val tracks: List<AudioTrack>) : IntakeOutcome

    data object NoMatches : IntakeOutcome

    data class Failed(val message: String?, val common: Boolean) : IntakeOutcome

    data class PlaylistFileLoaded(val name: String, val added: Int, val errors: List<ItemError>) : IntakeOutcome

    /** A Playlist file line that produced no Tracks. [index] is 0-based. */
    data class ItemError(val index: Int, val item: String, val reason: String)
}
