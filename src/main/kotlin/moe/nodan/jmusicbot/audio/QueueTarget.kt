package moe.nodan.jmusicbot.audio

import com.jagrosh.jmusicbot.audio.QueuedTrack

/**
 * Where Track intake places Tracks for one guild.
 * Both methods return -1 when the Track started playing immediately,
 * otherwise its 0-based index in the Queue.
 */
interface QueueTarget {
    fun addTrack(qtrack: QueuedTrack): Int
    fun addTrackToFront(qtrack: QueuedTrack): Int
}
