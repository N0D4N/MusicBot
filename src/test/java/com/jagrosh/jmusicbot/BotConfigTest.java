package com.jagrosh.jmusicbot;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.typesafe.config.ConfigFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;

import static org.junit.Assert.*;

public class BotConfigTest
{
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private String prevConfigFile;
    private String prevConfig;
    private Logger configLogger;
    private ListAppender<ILoggingEvent> logAppender;

    @Before
    public void setUp()
    {
        prevConfigFile = System.getProperty("config.file");
        prevConfig = System.getProperty("config");
        System.clearProperty("config.file");
        System.clearProperty("config");
        ConfigFactory.invalidateCaches();

        configLogger = (Logger) LoggerFactory.getLogger("Config");
        logAppender = new ListAppender<>();
        logAppender.start();
        configLogger.addAppender(logAppender);
    }

    @After
    public void tearDown()
    {
        configLogger.detachAppender(logAppender);
        logAppender.stop();

        restoreProperty("config.file", prevConfigFile);
        restoreProperty("config", prevConfig);
        ConfigFactory.invalidateCaches();
    }

    private static void restoreProperty(String key, String value)
    {
        if (value == null)
            System.clearProperty(key);
        else
            System.setProperty(key, value);
    }

    @Test
    public void jsonConfigTakesPrecedenceOverTxtWithoutWarning() throws Exception
    {
        var dir = tempFolder.getRoot().toPath();
        Files.writeString(dir.resolve("config.json"), """
                {
                  "token": "json-token",
                  "owner": 123456789,
                  "prefix": "!",
                  "oauth2token": "json-oauth",
                  "ytcUrl": "https://example.invalid/json"
                }
                """);
        Files.writeString(dir.resolve("config.txt"), """
                token = txt-token
                owner = 987654321
                prefix = "?"
                oauth2token = txt-oauth
                ytcUrl = "https://example.invalid/txt"
                """);

        var config = new BotConfig(dir);
        config.load();

        assertTrue(config.isValid());
        assertEquals("json-token", config.getToken());
        assertEquals(123456789L, config.getOwnerId());
        assertEquals("!", config.getPrefix());
        assertTrue(config.getConfigLocation().endsWith("config.json"));
        assertTrue("Expected info log acknowledging JSON config", hasJsonInfoLog());
        assertFalse("Expected no warning when loading config.json", hasWarningLog());
    }

    @Test
    public void fallsBackToTxtWithoutWarningWhenJsonMissing() throws Exception
    {
        var dir = tempFolder.getRoot().toPath();
        Files.writeString(dir.resolve("config.txt"), """
                token = txt-token
                owner = 987654321
                prefix = "?"
                oauth2token = txt-oauth
                ytcUrl = "https://example.invalid/txt"
                """);

        var config = new BotConfig(dir);
        config.load();

        assertTrue(config.isValid());
        assertEquals("txt-token", config.getToken());
        assertEquals(987654321L, config.getOwnerId());
        assertEquals("?", config.getPrefix());
        assertTrue(config.getConfigLocation().endsWith("config.txt"));
        assertFalse("Expected no JSON info log when loading config.txt", hasJsonInfoLog());
        assertFalse("Expected no warning when loading config.txt", hasWarningLog());
    }

    @Test
    public void explicitNonJsonConfigDoesNotWarn() throws Exception
    {
        var customConf = tempFolder.getRoot().toPath().resolve("custom.conf");
        Files.writeString(customConf, """
                token = conf-token
                owner = 111222333
                oauth2token = conf-oauth
                ytcUrl = "https://example.invalid/conf"
                """);
        System.setProperty("config", customConf.toAbsolutePath().toString());

        var config = new BotConfig(tempFolder.getRoot().toPath());
        config.load();

        assertTrue(config.isValid());
        assertEquals("conf-token", config.getToken());
        assertFalse("Expected no JSON info log when loading custom.conf", hasJsonInfoLog());
        assertFalse("Expected no warning when loading custom.conf", hasWarningLog());
    }

    @Test
    public void explicitJsonConfigLogsInfo() throws Exception
    {
        var customJson = tempFolder.getRoot().toPath().resolve("custom.json");
        Files.writeString(customJson, """
                {
                  "token": "custom-json-token",
                  "owner": 444555666,
                  "oauth2token": "custom-json-oauth",
                  "ytcUrl": "https://example.invalid/custom"
                }
                """);
        System.setProperty("config", customJson.toAbsolutePath().toString());

        var config = new BotConfig(tempFolder.getRoot().toPath());
        config.load();

        assertTrue(config.isValid());
        assertEquals("custom-json-token", config.getToken());
        assertTrue("Expected info log acknowledging JSON config", hasJsonInfoLog());
        assertFalse("Expected no warning when loading custom.json", hasWarningLog());
    }

    @Test
    public void jsonConfigAllowsLineComments() throws Exception
    {
        var dir = tempFolder.getRoot().toPath();
        Files.writeString(dir.resolve("config.json"), """
                {
                  // Discord bot token
                  "token": "commented-json-token",
                  # Bot owner ID
                  "owner": 555666777,
                  "prefix": "!", // inline comment
                  "oauth2token": "commented-oauth",
                  "ytcUrl": "https://example.invalid/commented"
                }
                """);

        var config = new BotConfig(dir);
        config.load();

        assertTrue(config.isValid());
        assertEquals("commented-json-token", config.getToken());
        assertEquals(555666777L, config.getOwnerId());
        assertEquals("!", config.getPrefix());
        assertTrue("Expected info log acknowledging JSON config", hasJsonInfoLog());
        assertFalse("Expected no warning when loading commented config.json", hasWarningLog());
    }

    @Test
    public void explicitDirectoryPrefersJsonAndFallsBackToTxt() throws Exception
    {
        var configDir = tempFolder.newFolder("app-config").toPath();
        Files.writeString(configDir.resolve("config.txt"), """
                token = dir-txt-token
                owner = 111
                oauth2token = dir-txt-oauth
                ytcUrl = "https://example.invalid/dir-txt"
                """);
        System.setProperty("config", configDir.toAbsolutePath().toString());

        var txtConfig = new BotConfig();
        txtConfig.load();
        assertTrue(txtConfig.isValid());
        assertEquals("dir-txt-token", txtConfig.getToken());
        assertFalse(hasJsonInfoLog());
        assertFalse(hasWarningLog());

        logAppender.list.clear();
        System.clearProperty("config.file");
        Files.writeString(configDir.resolve("config.json"), """
                {
                  "token": "dir-json-token",
                  "owner": 222,
                  "oauth2token": "dir-json-oauth",
                  "ytcUrl": "https://example.invalid/dir-json"
                }
                """);

        var jsonConfig = new BotConfig();
        jsonConfig.load();
        assertTrue(jsonConfig.isValid());
        assertEquals("dir-json-token", jsonConfig.getToken());
        assertTrue(hasJsonInfoLog());
        assertFalse(hasWarningLog());
    }

    private boolean hasJsonInfoLog()
    {
        return logAppender.list.stream()
                .anyMatch(e -> e.getLevel() == Level.INFO && e.getFormattedMessage().contains("JSON config"));
    }

    private boolean hasWarningLog()
    {
        return logAppender.list.stream()
                .anyMatch(e -> e.getLevel() == Level.WARN);
    }
}
