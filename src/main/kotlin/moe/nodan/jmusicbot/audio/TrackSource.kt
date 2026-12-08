package moe.nodan.jmusicbot.audio

import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist
import com.sedmelluq.discord.lavaplayer.track.AudioTrack
import java.util.concurrent.CompletableFuture

/**
 * Resolves an identifier (URL, `ytsearch:` query, local path) into a [LoadResult].
 * Loads that share an ordering key complete in submission order.
 */
fun interface TrackSource {
    fun load(orderingKey: Any, identifier: String): CompletableFuture<LoadResult>
}

sealed interface LoadResult {
    data class TrackFound(val track: AudioTrack) : LoadResult
    data class PlaylistFound(val playlist: AudioPlaylist) : LoadResult
    data object NoMatches : LoadResult
    data class Failed(val message: String?, val common: Boolean) : LoadResult
}

/** Production [TrackSource]: lavaplayer's ordered loader. */
class LavaplayerTrackSource(private val manager: AudioPlayerManager) : TrackSource {
    override fun load(orderingKey: Any, identifier: String): CompletableFuture<LoadResult> {
        val result = CompletableFuture<LoadResult>()
        manager.loadItemOrdered(orderingKey, identifier, object : AudioLoadResultHandler {
            override fun trackLoaded(track: AudioTrack) {
                result.complete(LoadResult.TrackFound(track))
            }

            override fun playlistLoaded(playlist: AudioPlaylist) {
                result.complete(LoadResult.PlaylistFound(playlist))
            }

            override fun noMatches() {
                result.complete(LoadResult.NoMatches)
            }

            override fun loadFailed(exception: FriendlyException) {
                result.complete(LoadResult.Failed(exception.message, exception.severity == FriendlyException.Severity.COMMON))
            }
        })
        return result
    }
}
