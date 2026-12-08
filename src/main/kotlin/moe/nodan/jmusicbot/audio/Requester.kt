package moe.nodan.jmusicbot.audio

import com.jagrosh.jdautilities.command.CommandEvent
import com.jagrosh.jmusicbot.audio.RequestMetadata
import com.sedmelluq.discord.lavaplayer.track.AudioTrack

/** The user who asked for a Track, plus the query they typed. */
class Requester private constructor(private val user: RequestMetadata.UserInfo?, private val query: String) {

    fun metadataFor(track: AudioTrack): RequestMetadata =
        if (user == null) RequestMetadata.EMPTY
        else RequestMetadata(user, RequestMetadata.RequestInfo(query, track.info.uri))

    companion object {
        /** Tracks nobody asked for, such as the autoplaylist. */
        @JvmField
        val NONE = Requester(null, "")

        @JvmStatic
        fun of(event: CommandEvent): Requester = Requester(RequestMetadata.UserInfo.of(event.author), event.args)

        @JvmStatic
        fun of(user: RequestMetadata.UserInfo, query: String): Requester = Requester(user, query)
    }
}
