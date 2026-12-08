/*
 * Copyright 2016 John Grosh <john.a.grosh@gmail.com>.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jagrosh.jmusicbot.commands.music;

import com.jagrosh.jdautilities.command.Command;
import com.jagrosh.jdautilities.command.CommandEvent;
import com.jagrosh.jdautilities.menu.ButtonMenu;
import com.jagrosh.jmusicbot.Bot;
import com.jagrosh.jmusicbot.audio.AudioHandler;
import com.jagrosh.jmusicbot.commands.DJCommand;
import moe.nodan.jmusicbot.audio.IntakeOutcome;
import moe.nodan.jmusicbot.audio.Requester;
import moe.nodan.jmusicbot.audio.TrackIntake;
import moe.nodan.jmusicbot.commands.IntakeReplies;
import moe.nodan.jmusicbot.commands.MusicCommand;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.exceptions.PermissionException;

import java.util.concurrent.TimeUnit;

/**
 *
 * @author John Grosh <john.a.grosh@gmail.com>
 */
public class PlayCmd extends MusicCommand
{
    private final static String LOAD = "\uD83D\uDCE5"; // 📥
    private final static String CANCEL = "\uD83D\uDEAB"; // 🚫
    
    private final String loadingEmoji;
    
    public PlayCmd(Bot bot)
    {
        super(bot);
        this.loadingEmoji = bot.getConfig().getLoading();
        this.name = "play";
        this.arguments = "<title|URL|subcommand>";
        this.help = "plays the provided song";
        this.aliases = bot.getConfig().getAliases(this.name);
        this.beListening = true;
        this.bePlaying = false;
        this.children = new Command[]{new PlaylistCmd(bot)};
    }

    @Override
    public void doCommand(CommandEvent event) 
    {
        if(event.getArgs().isEmpty() && event.getMessage().getAttachments().isEmpty())
        {
            var handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
            if(handler.getPlayer().getPlayingTrack()!=null && handler.getPlayer().isPaused())
            {
                if(DJCommand.checkDJPermission(event))
                {
                    handler.getPlayer().setPaused(false);
                    event.replySuccess("Resumed **"+handler.getPlayer().getPlayingTrack().getInfo().title+"**.");
                }
                else
                    event.replyError("Only DJs can unpause the player!");
                return;
            }
            var builder = new StringBuilder(event.getClient().getWarning()+" Play Commands:\n");
            builder.append("\n`").append(event.getClient().getPrefix()).append(name).append(" <song title>` - plays the first result from Youtube");
            builder.append("\n`").append(event.getClient().getPrefix()).append(name).append(" <URL>` - plays the provided song, playlist, or stream");
            for(var cmd: children)
                builder.append("\n`").append(event.getClient().getPrefix()).append(name).append(" ").append(cmd.getName()).append(" ").append(cmd.getArguments()).append("` - ").append(cmd.getHelp());
            event.reply(builder.toString());
            return;
        }
        var args = event.getArgs().startsWith("<") && event.getArgs().endsWith(">")
                ? event.getArgs().substring(1,event.getArgs().length()-1) 
                : event.getArgs().isEmpty() ? event.getMessage().getAttachments().getFirst().getUrl() : event.getArgs();
        var handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
        event.reply(loadingEmoji+" Loading... `["+args+"]`", m -> bot.getTrackIntake()
                .load(handler, args, Requester.of(event), TrackIntake.Mode.PLAY)
                .thenAccept(outcome -> showOutcome(m, event, handler, outcome))
                .exceptionally(IntakeReplies::logFailure));
    }
    
    private void showOutcome(Message m, CommandEvent event, AudioHandler handler, IntakeOutcome outcome)
    {
        var reply = IntakeReplies.render(outcome, event, bot.getConfig());
        if(!(outcome instanceof IntakeOutcome.Added added) || added.getAttachedPlaylist()==null
                || !event.getSelfMember().hasPermission(event.getTextChannel(), Permission.MESSAGE_ADD_REACTION))
        {
            m.editMessage(reply).queue();
            return;
        }
        var playlist = added.getAttachedPlaylist();
        new ButtonMenu.Builder()
                .setText(reply+"\n"+event.getClient().getWarning()+" This track has a playlist of **"+playlist.getTracks().size()+"** tracks attached. Select "+LOAD+" to load playlist.")
                .setChoices(LOAD, CANCEL)
                .setEventWaiter(bot.getWaiter())
                .setTimeout(30, TimeUnit.SECONDS)
                .setAction(re ->
                {
                    if(re.getName().equals(LOAD))
                    {
                        var count = bot.getTrackIntake().addRest(handler, playlist, added.getTrack(), Requester.of(event));
                        m.editMessage(reply+"\n"+event.getClient().getSuccess()+" Loaded **"+count+"** additional tracks!").queue();
                    }
                    else
                        m.editMessage(reply).queue();
                }).setFinalAction(msg ->
                {
                    try{ msg.clearReactions().queue(); }catch(PermissionException ignore) {}
                }).build().display(m);
    }
    
    public class PlaylistCmd extends MusicCommand
    {
        public PlaylistCmd(Bot bot)
        {
            super(bot);
            this.name = "playlist";
            this.aliases = new String[]{"pl"};
            this.arguments = "<name>";
            this.help = "plays the provided playlist";
            this.beListening = true;
            this.bePlaying = false;
        }

        @Override
        public void doCommand(CommandEvent event) 
        {
            if(event.getArgs().isEmpty())
            {
                event.reply(event.getClient().getError()+" Please include a playlist name.");
                return;
            }
            var playlist = bot.getPlaylistLoader().getPlaylist(event.getArgs());
            if(playlist==null)
            {
                event.replyError("I could not find `"+event.getArgs()+".txt` in the Playlists folder.");
                return;
            }
            var handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
            event.getChannel().sendMessage(loadingEmoji+" Loading playlist **"+event.getArgs()+"**... ("+playlist.getItems().size()+" items)").queue(m -> 
                    bot.getTrackIntake().loadPlaylistFile(handler, playlist, Requester.of(event))
                            .thenAccept(loaded -> m.editMessage(IntakeReplies.render(loaded, event, bot.getConfig())).queue())
                            .exceptionally(IntakeReplies::logFailure));
        }
    }
}
