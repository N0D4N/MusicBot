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

import com.jagrosh.jdautilities.command.CommandEvent;
import com.jagrosh.jdautilities.menu.OrderedMenu;
import com.jagrosh.jmusicbot.Bot;
import com.jagrosh.jmusicbot.audio.AudioHandler;
import com.jagrosh.jmusicbot.utils.FormatUtil;
import com.jagrosh.jmusicbot.utils.TimeUtil;
import moe.nodan.jmusicbot.audio.IntakeOutcome;
import moe.nodan.jmusicbot.audio.Requester;
import moe.nodan.jmusicbot.audio.TrackIntake;
import moe.nodan.jmusicbot.commands.IntakeReplies;
import moe.nodan.jmusicbot.commands.MusicCommand;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Message;

import java.util.concurrent.TimeUnit;

/**
 *
 * @author John Grosh <john.a.grosh@gmail.com>
 */
public class SearchCmd extends MusicCommand 
{
    private final OrderedMenu.Builder builder;
    private final String searchingEmoji;
    
    public SearchCmd(Bot bot)
    {
        super(bot);
        this.searchingEmoji = bot.getConfig().getSearching();
        this.name = "search";
        this.aliases = bot.getConfig().getAliases(this.name);
        this.arguments = "<query>";
        this.help = "searches Youtube for a provided query";
        this.beListening = true;
        this.bePlaying = false;
        this.botPermissions = new Permission[]{Permission.MESSAGE_EMBED_LINKS};
        builder = new OrderedMenu.Builder()
                .allowTextInput(true)
                .useNumbers()
                .useCancelButton(true)
                .setEventWaiter(bot.getWaiter())
                .setTimeout(1, TimeUnit.MINUTES);
    }
    @Override
    public void doCommand(CommandEvent event) 
    {
        if(event.getArgs().isEmpty())
        {
            event.replyError("Please include a query.");
            return;
        }
        var handler = (AudioHandler)event.getGuild().getAudioManager().getSendingHandler();
        event.reply(searchingEmoji+" Searching... `["+event.getArgs()+"]`", m -> bot.getTrackIntake()
                .load(handler, TrackIntake.SEARCH_PREFIX + event.getArgs(), Requester.of(event), TrackIntake.Mode.SEARCH)
                .thenAccept(outcome -> 
                {
                    if(outcome instanceof IntakeOutcome.Choices choices)
                        showChoices(m, event, handler, choices);
                    else
                        m.editMessage(IntakeReplies.render(outcome, event, bot.getConfig())).queue();
                })
                .exceptionally(IntakeReplies::logFailure));
    }
    
    private void showChoices(Message m, CommandEvent event, AudioHandler handler, IntakeOutcome.Choices choices)
    {
        var tracks = choices.getTracks();
        builder.setColor(event.getSelfMember().getColors().getPrimary())
                .setText(FormatUtil.filter(event.getClient().getSuccess()+" Search results for `"+event.getArgs()+"`:"))
                .setChoices(new String[0])
                .setSelection((msg,i) -> 
                {
                    var added = bot.getTrackIntake().add(handler, tracks.get(i-1), Requester.of(event), TrackIntake.Placement.BACK);
                    event.reply(IntakeReplies.render(added, event, bot.getConfig()));
                })
                .setCancel((msg) -> {})
                .setUsers(event.getAuthor());
        for(var i = 0; i<4 && i<tracks.size(); i++)
        {
            var track = tracks.get(i);
            builder.addChoices("`["+ TimeUtil.formatTime(track.getDuration())+"]` [**"+track.getInfo().title+"**]("+track.getInfo().uri+")");
        }
        builder.build().display(m);
    }
}
