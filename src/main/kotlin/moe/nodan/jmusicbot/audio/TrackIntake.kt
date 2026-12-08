package moe.nodan.jmusicbot.audio

import com.jagrosh.jmusicbot.audio.QueuedTrack
import com.jagrosh.jmusicbot.playlist.PlaylistLoader
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist
import com.sedmelluq.discord.lavaplayer.track.AudioTrack
import java.util.concurrent.CompletableFuture
import java.util.function.Predicate

/**
 * Track intake: turns a request into Tracks placed in a guild's Queue.
 * Owns the search fallback, playlist selection, the maximum-length rule,
 * Requester tagging and Placement. Knows nothing about Discord.
 */
class TrackIntake(private val source: TrackSource, private val isTooLong: Predicate<AudioTrack>) {

    enum class Placement { BACK, FRONT }

    enum class Mode(internal val placement: Placement, internal val searchFallback: Boolean) {
        /** URL or query; whole playlists are queued; a selected Track offers its playlist. */
        PLAY(Placement.BACK, true),
        /** Exactly one Track, placed at the front of the Queue. */
        PLAY_NEXT(Placement.FRONT, true),
        /** A search: a single hit is queued, several hits come back as [IntakeOutcome.Choices]. */
        SEARCH(Placement.BACK, false),
    }

    fun load(target: QueueTarget, identifier: String, requester: Requester, mode: Mode): CompletableFuture<IntakeOutcome> =
        load(target, identifier, requester, mode, mode.searchFallback)

    private fun load(
        target: QueueTarget,
        identifier: String,
        requester: Requester,
        mode: Mode,
        fallbackAllowed: Boolean,
    ): CompletableFuture<IntakeOutcome> =
        source.load(target, identifier).thenCompose { result: LoadResult ->
            when (result) {
                is LoadResult.TrackFound -> done(add(target, result.track, requester, mode.placement))
                is LoadResult.PlaylistFound -> done(onPlaylist(target, result.playlist, requester, mode))
                is LoadResult.Failed -> done(IntakeOutcome.Failed(result.message, result.common))
                LoadResult.NoMatches ->
                    if (fallbackAllowed) load(target, SEARCH_PREFIX + identifier, requester, mode, false)
                    else done(IntakeOutcome.NoMatches)
            }
        }

    private fun onPlaylist(target: QueueTarget, playlist: AudioPlaylist, requester: Requester, mode: Mode): IntakeOutcome {
        val tracks = playlist.tracks
        val selected: AudioTrack? = playlist.selectedTrack
        return when (mode) {
            Mode.SEARCH -> IntakeOutcome.Choices(tracks.toList())
            Mode.PLAY_NEXT -> add(target, selected ?: tracks.first(), requester, mode.placement)
            Mode.PLAY -> when {
                tracks.size == 1 || playlist.isSearchResult -> add(target, selected ?: tracks.first(), requester, mode.placement)
                selected != null -> when (val outcome = add(target, selected, requester, mode.placement)) {
                    is IntakeOutcome.Added -> outcome.copy(attachedPlaylist = playlist)
                    else -> outcome
                }
                else -> IntakeOutcome.PlaylistAdded(playlist.name, tracks.size, addAll(target, tracks, null, requester))
            }
        }
    }

    /** Queues one Track the user already picked. Returns [IntakeOutcome.Added] or [IntakeOutcome.TooLong]. */
    fun add(target: QueueTarget, track: AudioTrack, requester: Requester, placement: Placement): IntakeOutcome {
        if (isTooLong.test(track))
            return IntakeOutcome.TooLong(track)
        val qtrack = QueuedTrack(track, requester.metadataFor(track))
        val index = when (placement) {
            Placement.BACK -> target.addTrack(qtrack)
            Placement.FRONT -> target.addTrackToFront(qtrack)
        }
        return IntakeOutcome.Added(track, index + 1)
    }

    /** Queues the rest of [playlist], skipping [exclude] and Tracks that are too long. Returns how many were added. */
    fun addRest(target: QueueTarget, playlist: AudioPlaylist, exclude: AudioTrack?, requester: Requester): Int =
        addAll(target, playlist.tracks, exclude, requester)

    private fun addAll(target: QueueTarget, tracks: List<AudioTrack>, exclude: AudioTrack?, requester: Requester): Int =
        tracks.count { track ->
            track != exclude && add(target, track, requester, Placement.BACK) is IntakeOutcome.Added
        }

    /**
     * Queues every line of a Playlist file, in file order, as each line finishes loading.
     * Lines that fail, match nothing, or are too long are reported in [IntakeOutcome.PlaylistFileLoaded.errors].
     */
    fun loadPlaylistFile(
        target: QueueTarget,
        playlist: PlaylistLoader.Playlist,
        requester: Requester,
    ): CompletableFuture<IntakeOutcome.PlaylistFileLoaded> {
        val errors = mutableListOf<IntakeOutcome.ItemError>()
        var added = 0
        var chain: CompletableFuture<Unit> = CompletableFuture.completedFuture(Unit)

        playlist.items.forEachIndexed { index, item ->
            val pending = source.load(target, item)
            chain = chain.thenCombine(pending) { _, result: LoadResult ->
                fun addOne(track: AudioTrack) {
                    if (add(target, track, requester, Placement.BACK) is IntakeOutcome.Added) added++
                    else errors += IntakeOutcome.ItemError(index, item, "This track is longer than the allowed maximum")
                }
                when (result) {
                    is LoadResult.TrackFound -> addOne(result.track)
                    is LoadResult.PlaylistFound -> {
                        val found = result.playlist
                        val selected: AudioTrack? = found.selectedTrack
                        when {
                            found.isSearchResult -> addOne(found.tracks.first())
                            selected != null -> addOne(selected)
                            else -> {
                                val tracks = if (playlist.isShuffle) found.tracks.shuffled() else found.tracks
                                added += addAll(target, tracks, null, requester)
                            }
                        }
                    }
                    LoadResult.NoMatches -> errors += IntakeOutcome.ItemError(index, item, "No matches found.")
                    is LoadResult.Failed -> errors += IntakeOutcome.ItemError(index, item, "Failed to load track: " + result.message)
                }
            }
        }
        return chain.thenApply { IntakeOutcome.PlaylistFileLoaded(playlist.name, added, errors.toList()) }
    }

    private fun done(outcome: IntakeOutcome): CompletableFuture<IntakeOutcome> = CompletableFuture.completedFuture(outcome)

    companion object {
        const val SEARCH_PREFIX = "ytsearch:"
    }
}
