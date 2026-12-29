/*
 * Copyright 2018 John Grosh <john.a.grosh@gmail.com>.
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

import com.jagrosh.jmusicbot.Bot;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerRegistry;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManagers;
import com.sedmelluq.discord.lavaplayer.source.bandcamp.BandcampAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.beam.BeamAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.getyarn.GetyarnAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.nico.NicoAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.soundcloud.SoundCloudAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.vimeo.VimeoAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.track.playback.NonAllocatingAudioFrameBuffer;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.YoutubeSourceOptions;
import dev.lavalink.youtube.clients.*;
import dev.lavalink.youtube.oauth.OauthClient;
import net.dv8tion.jda.api.entities.Guild;

/**
 *
 * @author John Grosh (john.a.grosh@gmail.com)
 */
public final class PlayerManager extends DefaultAudioPlayerManager
{
    private final Bot bot;
    
    public PlayerManager(Bot bot)
    {
        this.bot = bot;
    }
    
    public void init()
    {
        // Reuse one fixed buffer per track instead of allocating a new byte[] for every 20ms audio frame.
        getConfiguration().setFrameBufferFactory(NonAllocatingAudioFrameBuffer::new);

        TransformativeAudioSourceManager.createTransforms(bot.getConfig().getTransforms()).forEach(this::registerSourceManager);

        var ytSrcOptions = new YoutubeSourceOptions();
        ytSrcOptions.setAllowSearch(true);
        ytSrcOptions.setRemoteCipher(bot.getConfig().getYtcUrl(), null, null);

        var sharedOptions = new ClientOptions();
        sharedOptions.setSearching(true);
        sharedOptions.setVideoLoading(true);
        sharedOptions.setPlayback(true);

        var androidMusicOptions = new ClientOptions();
        androidMusicOptions.setPlayback(false);
        androidMusicOptions.setPlaylistLoading(false);
        androidMusicOptions.setSearching(false);
        androidMusicOptions.setVideoLoading(true);

        var musicOptions = new ClientOptions();
        musicOptions.setPlayback(false);
        musicOptions.setPlaylistLoading(false);
        musicOptions.setSearching(true);
        musicOptions.setVideoLoading(true);

        var webOptions = new ClientOptions();
        webOptions.setPlayback(false);
        webOptions.setPlaylistLoading(true);
        webOptions.setSearching(true);
        webOptions.setVideoLoading(true);

        var webEmbedOptions = new ClientOptions();
        webEmbedOptions.setPlayback(false);
        webEmbedOptions.setPlaylistLoading(false);
        webEmbedOptions.setSearching(false);
        webEmbedOptions.setVideoLoading(true);

        var androidVr = new ClientOptions();
        androidVr.setPlayback(true);
        androidVr.setPlaylistLoading(true);
        androidVr.setSearching(false);
        androidVr.setVideoLoading(true);

        var tvOptions = new ClientOptions();
        tvOptions.setPlayback(true);
        tvOptions.setPlaylistLoading(true);
        tvOptions.setSearching(false);
        tvOptions.setVideoLoading(true);

        var yt = new YoutubeAudioSourceManager(ytSrcOptions, new Tv(sharedOptions), new TvHtml5Simply(sharedOptions), new AndroidVr(sharedOptions), new Music(musicOptions), new Web(sharedOptions));
        yt.setPlaylistPageCount(bot.getConfig().getMaxYTPlaylistPages());
        var oauth2Token = bot.getConfig().getOauth2Token();
        if (oauth2Token != null && !oauth2Token.isBlank())
        {
            yt.useOauth2(OauthClient.TV, oauth2Token);
        }

        this.registerSourceManager(yt);

        this.registerSourceManager(SoundCloudAudioSourceManager.createDefault());
        this.registerSourceManager(new BandcampAudioSourceManager());
        this.registerSourceManager(new VimeoAudioSourceManager());
        this.registerSourceManager(new TwitchStreamAudioSourceManager());
        this.registerSourceManager(new BeamAudioSourceManager());
        this.registerSourceManager(new GetyarnAudioSourceManager());
        this.registerSourceManager(new NicoAudioSourceManager());
        this.registerSourceManager(new HttpAudioSourceManager(MediaContainerRegistry.DEFAULT_REGISTRY));

        AudioSourceManagers.registerLocalSource(this);
    }
    
    public Bot getBot()
    {
        return bot;
    }
    
    public static boolean hasHandler(Guild guild)
    {
        return guild.getAudioManager().getSendingHandler()!=null;
    }
    
    public AudioHandler setUpHandler(Guild guild)
    {
        AudioHandler handler;
        if(guild.getAudioManager().getSendingHandler()==null)
        {
            var player = this.createPlayer();
            player.setVolume(bot.getSettingsManager().getSettings(guild).getVolume());
            handler = new AudioHandler(this, guild, player);
            player.addListener(handler);
            guild.getAudioManager().setSendingHandler(handler);
        }
        else
            handler = (AudioHandler) guild.getAudioManager().getSendingHandler();
        return handler;
    }
}
