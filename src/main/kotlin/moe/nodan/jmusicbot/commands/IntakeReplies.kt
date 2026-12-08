package moe.nodan.jmusicbot.commands

import com.jagrosh.jdautilities.command.CommandEvent
import com.jagrosh.jmusicbot.BotConfig
import com.jagrosh.jmusicbot.utils.FormatUtil
import com.jagrosh.jmusicbot.utils.TimeUtil
import moe.nodan.jmusicbot.audio.IntakeOutcome
import org.slf4j.LoggerFactory

/** The single place where Track intake outcomes become chat replies. */
object IntakeReplies {
    private val log = LoggerFactory.getLogger(IntakeReplies::class.java)

    @JvmStatic
    fun render(outcome: IntakeOutcome, event: CommandEvent, config: BotConfig): String {
        val client = event.client
        return when (outcome) {
            is IntakeOutcome.Added -> FormatUtil.filter(
                client.success + " Added **" + outcome.track.info.title + "** (`" + TimeUtil.formatTime(outcome.track.duration) + "`) " +
                    (if (outcome.startedPlaying) "to begin playing" else " to the queue at position " + outcome.position)
            )

            is IntakeOutcome.TooLong -> FormatUtil.filter(
                client.warning + " This track (**" + outcome.track.info.title + "**) is longer than the allowed maximum: `" +
                    TimeUtil.formatTime(outcome.track.duration) + "` > `" + config.maxTime + "`"
            )

            is IntakeOutcome.PlaylistAdded -> {
                val named = if (outcome.name == null) "" else "(**" + outcome.name + "**) "
                FormatUtil.filter(
                    when {
                        outcome.total == 0 -> client.warning + " The playlist " + named + " could not be loaded or contained 0 entries"
                        outcome.added == 0 -> client.warning + " All entries in this playlist " + named +
                            "were longer than the allowed maximum (`" + config.maxTime + "`)"
                        else -> client.success + " Found " +
                            (if (outcome.name == null) "a playlist" else "playlist **" + outcome.name + "**") + " with `" +
                            outcome.total + "` entries; added to the queue!" +
                            (if (outcome.added < outcome.total) "\n" + client.warning + " Tracks longer than the allowed maximum (`" +
                                config.maxTime + "`) have been omitted." else "")
                    }
                )
            }

            is IntakeOutcome.PlaylistFileLoaded -> {
                val builder = StringBuilder(
                    if (outcome.added == 0) client.warning + " No tracks were loaded!"
                    else client.success + " Loaded **" + outcome.added + "** tracks!"
                )
                if (outcome.errors.isNotEmpty())
                    builder.append("\nThe following tracks failed to load:")
                outcome.errors.forEach { err ->
                    builder.append("\n`[").append(err.index + 1).append("]` **").append(err.item).append("**: ").append(err.reason)
                }
                var str = builder.toString()
                if (str.length > 2000)
                    str = str.substring(0, 1994) + " (...)"
                FormatUtil.filter(str)
            }

            IntakeOutcome.NoMatches -> FormatUtil.filter(client.warning + " No results found for `" + event.args + "`.")

            is IntakeOutcome.Failed ->
                if (outcome.common) client.error + " Error loading: " + outcome.message
                else client.error + " Error loading track."

            is IntakeOutcome.Choices -> throw IllegalArgumentException("Choices are shown as a menu, not rendered as text")
        }
    }

    /** For `CompletableFuture.exceptionally`: logs a failure that would otherwise vanish inside the future. */
    @JvmStatic
    fun logFailure(error: Throwable): Void? {
        log.error("Track intake failed", error)
        return null
    }
}
