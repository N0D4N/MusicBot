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
package com.jagrosh.jmusicbot.audio;

import com.jagrosh.jmusicbot.queue.AbstractQueue;
import com.jagrosh.jmusicbot.settings.QueueType;
import com.jagrosh.jmusicbot.settings.RepeatMode;
import com.jagrosh.jmusicbot.utils.FormatUtil;
import com.jagrosh.jmusicbot.utils.TimeUtil;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.source.youtube.YoutubeAudioTrack;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats;
import com.sedmelluq.discord.lavaplayer.track.playback.MutableAudioFrame;
import moe.nodan.jmusicbot.audio.AnisonUpdateTask;
import moe.nodan.jmusicbot.audio.QueueTarget;
import moe.nodan.jmusicbot.audio.Requester;
import moe.nodan.jmusicbot.commands.IntakeReplies;
import moe.nodan.jmusicbot.utils.Util;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.audio.AudioSendHandler;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.*;

/**
 *
 * @author John Grosh <john.a.grosh@gmail.com>
 */
public final class AudioHandler extends AudioEventAdapter implements AudioSendHandler, QueueTarget
{
    private final static String PLAY_EMOJI = "\u25B6"; // ▶
    private final static String PAUSE_EMOJI = "\u23F8"; // ⏸
    private final static String STOP_EMOJI  = "\u23F9"; // ⏹

    private final List<AudioTrack> defaultQueue = new LinkedList<>();
    private final Set<String> votes = new HashSet<>();
    
    private final PlayerManager manager;
    private final AudioPlayer audioPlayer;
    private final long guildId;
    private Timer timer;

    // Reused for every 20ms frame instead of allocating a new buffer each time.
    private final ByteBuffer frameBuffer = ByteBuffer.allocate(StandardAudioDataFormats.DISCORD_OPUS.maximumChunkSize());
    private final MutableAudioFrame frame = new MutableAudioFrame();
    {
        frame.setBuffer(frameBuffer);
    }
    private AbstractQueue<QueuedTrack> queue;

    protected AudioHandler(PlayerManager manager, Guild guild, AudioPlayer player)
    {
        this.manager = manager;
        this.audioPlayer = player;
        this.guildId = guild.getIdLong();

        this.setQueueType(manager.getBot().getSettingsManager().getSettings(guildId).getQueueType());
    }

    public void setQueueType(QueueType type)
    {
        queue = type.createInstance(queue);
    }

    @Override
    public int addTrackToFront(QueuedTrack qtrack)
    {
        if(audioPlayer.getPlayingTrack()==null)
        {
            audioPlayer.playTrack(qtrack.getTrack());
            return -1;
        }
        else
        {
            queue.addAt(0, qtrack);
            return 0;
        }
    }
    
    @Override
    public int addTrack(QueuedTrack qtrack)
    {
        if(audioPlayer.getPlayingTrack()==null)
        {
            audioPlayer.playTrack(qtrack.getTrack());
            return -1;
        }
        else
            return queue.add(qtrack);
    }
    
    public AbstractQueue<QueuedTrack> getQueue()
    {
        return queue;
    }
    
    public void stopAndClear()
    {
        queue.clear();
        defaultQueue.clear();
        audioPlayer.stopTrack();
        //current = null;
    }
    
    public boolean isMusicPlaying(JDA jda)
    {
        final var voiceState = this.guild(jda).getSelfMember().getVoiceState();
        return voiceState != null && voiceState.inAudioChannel() && audioPlayer.getPlayingTrack() != null;
    }
    
    public Set<String> getVotes()
    {
        return votes;
    }
    
    public AudioPlayer getPlayer()
    {
        return audioPlayer;
    }
    
    public RequestMetadata getRequestMetadata()
    {
        if(audioPlayer.getPlayingTrack() == null)
            return RequestMetadata.EMPTY;
        var rm = audioPlayer.getPlayingTrack().getUserData(RequestMetadata.class);
        return rm == null ? RequestMetadata.EMPTY : rm;
    }
    
    public boolean playFromDefault()
    {
        if(!defaultQueue.isEmpty())
        {
            audioPlayer.playTrack(defaultQueue.remove(0));
            return true;
        }
        var settings = manager.getBot().getSettingsManager().getSettings(guildId);
        if(settings==null || settings.getDefaultPlaylist()==null)
            return false;

        var pl = manager.getBot().getPlaylistLoader().getPlaylist(settings.getDefaultPlaylist());
        if(pl==null || pl.getItems().isEmpty())
            return false;
        manager.getBot().getTrackIntake().loadPlaylistFile(autoplaylistTarget, pl, Requester.NONE).thenAccept(loaded ->
        {
            if(loaded.getAdded() == 0 && !manager.getBot().getConfig().getStay())
                manager.getBot().closeAudioConnection(guildId);
        }).exceptionally(IntakeReplies::logFailure);
        return true;
    }

    /** Autoplaylist Tracks play immediately if idle, otherwise wait in the default queue, not the guild Queue. */
    private final QueueTarget autoplaylistTarget = new QueueTarget()
    {
        @Override
        public int addTrack(QueuedTrack qtrack)
        {
            if(audioPlayer.getPlayingTrack()==null)
            {
                audioPlayer.playTrack(qtrack.getTrack());
                return -1;
            }
            defaultQueue.add(qtrack.getTrack());
            return defaultQueue.size()-1;
        }

        @Override
        public int addTrackToFront(QueuedTrack qtrack)
        {
            if(audioPlayer.getPlayingTrack()==null)
            {
                audioPlayer.playTrack(qtrack.getTrack());
                return -1;
            }
            defaultQueue.addFirst(qtrack.getTrack());
            return 0;
        }
    };
    
    // Audio Events
    @Override
    public void onTrackEnd(AudioPlayer player, AudioTrack track, AudioTrackEndReason endReason) 
    {
        var repeatMode = manager.getBot().getSettingsManager().getSettings(guildId).getRepeatMode();
        // if the track ended normally, and we're in repeat mode, re-add it to the queue
        if(endReason==AudioTrackEndReason.FINISHED && repeatMode != RepeatMode.OFF)
        {
            var clone = new QueuedTrack(track.makeClone(), track.getUserData(RequestMetadata.class));
            if(repeatMode == RepeatMode.ALL)
                queue.add(clone);
            else
                queue.addAt(0, clone);
        }
        
        if(queue.isEmpty())
        {
            if(!playFromDefault())
            {
                manager.getBot().getNowplayingHandler().onTrackUpdate(null, this);
                if(timer != null){
                    this.timer.cancel();
                    this.timer = null;
                }
                if(!manager.getBot().getConfig().getStay())
                    manager.getBot().closeAudioConnection(guildId);
                // unpause, in the case when the player was paused and the track has been skipped.
                // this is to prevent the player being paused next time it's being used.
                player.setPaused(false);
            }
        }
        else
        {
            var qt = queue.pull();
            player.playTrack(qt.getTrack());
        }
    }

    @Override
    public void onTrackException(AudioPlayer player, AudioTrack track, FriendlyException exception) {
        LoggerFactory.getLogger("AudioHandler").error("Track " + track.getIdentifier() + " has failed to play", exception);
    }

    @Override
    public void onTrackStart(AudioPlayer player, AudioTrack track) 
    {
        votes.clear();
        if(track.getInfo().uri.contains("anison") && this.timer == null){
            this.timer = new Timer(true);
            this.timer.schedule(new AnisonUpdateTask(this.manager.getBot()), 0, 10000);
        }
        else{
            manager.getBot().getNowplayingHandler().onTrackUpdate(track, this);
        }
    }

    
    // Formatting
    @Nullable
    public MessageCreateData getNowPlaying(JDA jda)
    {
        if(isMusicPlaying(jda))
        {
            var guild = guild(jda);
            var track = audioPlayer.getPlayingTrack();

            var mb = new MessageCreateBuilder();
            mb.addContent(FormatUtil.filter(manager.getBot().getConfig().getSuccess()+" **Now Playing in "+guild.getSelfMember().getVoiceState().getChannel().getAsMention()+"...**"));
            var eb = new EmbedBuilder();
            eb.setColor(guild.getSelfMember().getColors().getPrimary());
            var rm = getRequestMetadata();
            if(rm.getOwner() != 0L)
            {
                var u = guild.getJDA().getUserById(rm.user.id);
                if(u==null)
                    eb.setAuthor(FormatUtil.formatUsername(rm.user), null, rm.user.avatar);
                else
                    eb.setAuthor(FormatUtil.formatUsername(u), null, u.getEffectiveAvatarUrl());
            }

            AudioTrackInfo info = track.getInfo();
            final var audioTitle = Util.getTrackName(info);

            try
            {
                String title;
                if(info.uri.contains("anison.fm")){
                    title = jda.getPresence().getActivity().getName();
                }
                else
                {
                    title = audioTitle;
                }
                eb.setTitle(title, info.uri);
            }
            catch(Exception e) 
            {
                eb.setTitle(audioTitle);
            }

            if(track instanceof YoutubeAudioTrack && manager.getBot().getConfig().useNPImages())
            {
                eb.setThumbnail("https://img.youtube.com/vi/"+track.getIdentifier()+"/mqdefault.jpg");
            }
            
            if(info.author != null && !info.author.isEmpty())
                eb.setFooter("Source: " + info.author, null);

            var progress = (double)audioPlayer.getPlayingTrack().getPosition()/track.getDuration();
            eb.setDescription(getStatusEmoji()
                    + " "+FormatUtil.progressBar(progress)
                    + " `[" + TimeUtil.formatTime(track.getPosition()) + "/" + TimeUtil.formatTime(track.getDuration()) + "]` "
                    + FormatUtil.volumeIcon(audioPlayer.getVolume()));
            
            return mb.setEmbeds(eb.build()).build();
        }
        else return null;
    }
    
    public MessageCreateData getNoMusicPlaying(JDA jda)
    {
        var guild = guild(jda);
        return new MessageCreateBuilder()
                .setContent(FormatUtil.filter(manager.getBot().getConfig().getSuccess()+" **Now Playing...**"))
                .setEmbeds(new EmbedBuilder()
                .setTitle("No music playing")
                .setDescription(STOP_EMOJI+" "+FormatUtil.progressBar(-1)+" "+FormatUtil.volumeIcon(audioPlayer.getVolume()))
                .setColor(guild.getSelfMember().getColors().getPrimary())
                .build()).build();
    }

    public String getStatusEmoji()
    {
        return audioPlayer.isPaused() ? PAUSE_EMOJI : PLAY_EMOJI;
    }

    @Override
    public boolean canProvide() 
    {
        return audioPlayer.provide(frame);
    }

    @Override
    public ByteBuffer provide20MsAudio() 
    {
        return frameBuffer.flip();
    }

    @Override
    public boolean isOpus() 
    {
        return true;
    }

    public Guild guild(JDA jda)
    {
        return jda.getGuildById(guildId);
    }
}
