package moe.nodan.jmusicbot.audio

import com.jagrosh.jmusicbot.audio.QueuedTrack
import com.jagrosh.jmusicbot.audio.RequestMetadata
import com.jagrosh.jmusicbot.playlist.PlaylistLoader
import com.jagrosh.jmusicbot.queue.FairQueue
import com.sedmelluq.discord.lavaplayer.track.AudioTrack
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo
import com.sedmelluq.discord.lavaplayer.track.BaseAudioTrack
import com.sedmelluq.discord.lavaplayer.track.BasicAudioPlaylist
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture

class TrackIntakeTest {

    private class FakeTrack(title: String, lengthMs: Long = 180_000) :
        BaseAudioTrack(AudioTrackInfo(title, "author", lengthMs, title, false, "https://example.test/$title")) {
        override fun process(executor: LocalAudioTrackExecutor) = Unit
        override fun toString() = info.title
    }

    /** Scripted [TrackSource]: unknown identifiers match nothing. */
    private class FakeSource : TrackSource {
        val results = mutableMapOf<String, CompletableFuture<LoadResult>>()
        val requested = mutableListOf<String>()

        fun script(identifier: String, result: LoadResult) {
            results[identifier] = CompletableFuture.completedFuture(result)
        }

        override fun load(orderingKey: Any, identifier: String): CompletableFuture<LoadResult> {
            requested += identifier
            return results[identifier] ?: CompletableFuture.completedFuture(LoadResult.NoMatches)
        }
    }

    /** A guild Queue: the first Track added while idle starts playing. */
    private class FakeQueue(var nowPlaying: AudioTrack? = null) : QueueTarget {
        val queued = mutableListOf<QueuedTrack>()

        override fun addTrack(qtrack: QueuedTrack): Int = place(qtrack) { queued += it; queued.size - 1 }
        override fun addTrackToFront(qtrack: QueuedTrack): Int = place(qtrack) { queued.add(0, it); 0 }

        private fun place(qtrack: QueuedTrack, enqueue: (QueuedTrack) -> Int): Int {
            if (nowPlaying == null) {
                nowPlaying = qtrack.track
                return -1
            }
            return enqueue(qtrack)
        }

        fun titles() = queued.map { it.track.info.title }
    }

    private val source = FakeSource()
    private val queue = FakeQueue()
    private val intake = TrackIntake(source) { it.duration > MAX_MS }
    private val alice = Requester.of(RequestMetadata.UserInfo(42L, "alice", "0000", null), "the query")

    private fun busyQueue() = FakeQueue(nowPlaying = FakeTrack("current"))

    private fun playlist(name: String, tracks: List<AudioTrack>, selected: AudioTrack? = null, search: Boolean = false) =
        LoadResult.PlaylistFound(BasicAudioPlaylist(name, tracks, selected, search))

    @Test
    fun firstTrackStartsPlayingAndNextIsQueuedWithPosition() {
        val first = FakeTrack("first")
        val second = FakeTrack("second")
        source.script("url1", LoadResult.TrackFound(first))
        source.script("url2", LoadResult.TrackFound(second))

        val a = intake.load(queue, "url1", alice, TrackIntake.Mode.PLAY).join()
        val b = intake.load(queue, "url2", alice, TrackIntake.Mode.PLAY).join()

        assertEquals(IntakeOutcome.Added(first, 0), a)
        assertTrue((a as IntakeOutcome.Added).startedPlaying)
        assertEquals(IntakeOutcome.Added(second, 1), b)
        assertSame(first, queue.nowPlaying)
        assertEquals(listOf("second"), queue.titles())
    }

    @Test
    fun noMatchesFallsBackToYoutubeSearchAndTakesFirstHit() {
        val hit = FakeTrack("hit")
        source.script("ytsearch:some song", playlist("Search results", listOf(hit, FakeTrack("other")), search = true))

        val outcome = intake.load(queue, "some song", alice, TrackIntake.Mode.PLAY).join()

        assertEquals(IntakeOutcome.Added(hit, 0), outcome)
        assertEquals(listOf("some song", "ytsearch:some song"), source.requested)
    }

    @Test
    fun fallbackSearchThatAlsoFindsNothingReportsNoMatches() {
        val outcome = intake.load(queue, "nothing", alice, TrackIntake.Mode.PLAY_NEXT).join()

        assertEquals(IntakeOutcome.NoMatches, outcome)
        assertEquals(listOf("nothing", "ytsearch:nothing"), source.requested)
    }

    @Test
    fun searchModeDoesNotFallBackAndOffersChoices() {
        val hits = listOf(FakeTrack("a"), FakeTrack("b"), FakeTrack("c"))
        source.script("ytsearch:q", playlist("Search results", hits, search = true))

        assertEquals(IntakeOutcome.NoMatches, intake.load(queue, "ytsearch:none", alice, TrackIntake.Mode.SEARCH).join())
        assertEquals(listOf("ytsearch:none"), source.requested)

        val outcome = intake.load(queue, "ytsearch:q", alice, TrackIntake.Mode.SEARCH).join()
        assertEquals(IntakeOutcome.Choices(hits), outcome)
        assertEquals(null, queue.nowPlaying)

        assertEquals(IntakeOutcome.Added(hits[1], 0), intake.add(queue, hits[1], alice, TrackIntake.Placement.BACK))
    }

    @Test
    fun tooLongTrackIsRejectedAndNothingIsQueued() {
        val long = FakeTrack("long", MAX_MS + 1)
        source.script("url", LoadResult.TrackFound(long))

        assertEquals(IntakeOutcome.TooLong(long), intake.load(queue, "url", alice, TrackIntake.Mode.PLAY).join())
        assertEquals(null, queue.nowPlaying)
        assertTrue(queue.queued.isEmpty())
    }

    @Test
    fun wholePlaylistIsQueuedWithoutTooLongTracks() {
        val busy = busyQueue()
        source.script("list", playlist("Mix", listOf(FakeTrack("a"), FakeTrack("long", MAX_MS + 1), FakeTrack("b"))))

        val outcome = intake.load(busy, "list", alice, TrackIntake.Mode.PLAY).join()

        assertEquals(IntakeOutcome.PlaylistAdded("Mix", total = 3, added = 2), outcome)
        assertEquals(listOf("a", "b"), busy.titles())
    }

    @Test
    fun selectedTrackOffersItsPlaylistAndAddRestSkipsItAndTooLongTracks() {
        val selected = FakeTrack("selected")
        val list = playlist("Mix", listOf(FakeTrack("a"), selected, FakeTrack("long", MAX_MS + 1), FakeTrack("b")), selected)
        source.script("url&list", list)

        val outcome = intake.load(queue, "url&list", alice, TrackIntake.Mode.PLAY).join() as IntakeOutcome.Added
        assertSame(selected, outcome.track)
        assertSame(list.playlist, outcome.attachedPlaylist)

        assertEquals(2, intake.addRest(queue, list.playlist, selected, alice))
        assertEquals(listOf("a", "b"), queue.titles())
    }

    @Test
    fun playNextPutsOneTrackAtTheFrontEvenForAPlaylist() {
        val busy = busyQueue()
        source.script("old", LoadResult.TrackFound(FakeTrack("old")))
        intake.load(busy, "old", alice, TrackIntake.Mode.PLAY).join()
        source.script("list", playlist("Mix", listOf(FakeTrack("first"), FakeTrack("second"))))

        val outcome = intake.load(busy, "list", alice, TrackIntake.Mode.PLAY_NEXT).join()

        assertEquals(1, (outcome as IntakeOutcome.Added).position)
        assertEquals(listOf("first", "old"), busy.titles())
    }

    @Test
    fun failuresKeepTheirMessageAndSeverity() {
        source.script("bad", LoadResult.Failed("Video unavailable", common = true))

        assertEquals(IntakeOutcome.Failed("Video unavailable", true), intake.load(queue, "bad", alice, TrackIntake.Mode.PLAY).join())
    }

    @Test
    fun tracksCarryTheirRequesterAndAutoplaylistTracksCarryNone() {
        val busy = busyQueue()
        intake.add(busy, FakeTrack("mine"), alice, TrackIntake.Placement.BACK)
        intake.add(busy, FakeTrack("auto"), Requester.NONE, TrackIntake.Placement.BACK)

        val (mine, auto) = busy.queued
        assertEquals(42L, mine.identifier)
        assertEquals("the query", mine.requestMetadata.requestInfo.query)
        assertEquals(42L, mine.track.getUserData(RequestMetadata::class.java).owner)
        assertSame(RequestMetadata.EMPTY, auto.requestMetadata)
        assertSame(RequestMetadata.EMPTY, auto.track.getUserData(RequestMetadata::class.java))
    }

    @Test
    fun repeatingATrackWithoutRequesterDoesNotBreakTheFairQueue() {
        // AudioHandler.onTrackEnd re-queues with whatever metadata the Track carries, possibly none
        val fair = FairQueue<QueuedTrack>(null)
        fair.add(QueuedTrack(FakeTrack("a"), alice.metadataFor(FakeTrack("a"))))

        fair.add(QueuedTrack(FakeTrack("repeated"), null))

        assertEquals(0L, fair.get(1).identifier)
    }

    @Test
    fun playlistFileQueuesLinesInFileOrderAndReportsBadLines() {
        val busy = busyQueue()
        source.script("one", LoadResult.TrackFound(FakeTrack("one")))
        source.script("too long", LoadResult.TrackFound(FakeTrack("long", MAX_MS + 1)))
        source.script("broken", LoadResult.Failed("boom", common = false))
        source.script("album", playlist("Album", listOf(FakeTrack("a1"), FakeTrack("a2"))))
        val file = PlaylistLoader.Playlist("party", listOf("one", "missing", "too long", "broken", "album"), false)

        val loaded = intake.loadPlaylistFile(busy, file, alice).join()

        assertEquals("party", loaded.name)
        assertEquals(3, loaded.added)
        assertEquals(listOf("one", "a1", "a2"), busy.titles())
        assertEquals(
            listOf(
                IntakeOutcome.ItemError(1, "missing", "No matches found."),
                IntakeOutcome.ItemError(2, "too long", "This track is longer than the allowed maximum"),
                IntakeOutcome.ItemError(3, "broken", "Failed to load track: boom"),
            ),
            loaded.errors,
        )
    }

    @Test
    fun playlistFileKeepsFileOrderWhenLinesFinishLoadingOutOfOrder() {
        val busy = busyQueue()
        val first = CompletableFuture<LoadResult>()
        val second = CompletableFuture<LoadResult>()
        source.results["first"] = first
        source.results["second"] = second

        val loading = intake.loadPlaylistFile(busy, PlaylistLoader.Playlist("p", listOf("first", "second"), false), alice)
        second.complete(LoadResult.TrackFound(FakeTrack("second")))
        assertTrue(busy.queued.isEmpty())
        first.complete(LoadResult.TrackFound(FakeTrack("first")))

        assertEquals(2, loading.join().added)
        assertEquals(listOf("first", "second"), busy.titles())
    }

    @Test
    fun emptyPlaylistFileCompletesWithNothingAdded() {
        val loaded = intake.loadPlaylistFile(queue, PlaylistLoader.Playlist("empty", emptyList(), false), alice).join()

        assertEquals(IntakeOutcome.PlaylistFileLoaded("empty", 0, emptyList()), loaded)
    }

    companion object {
        private const val MAX_MS = 600_000L
    }
}
