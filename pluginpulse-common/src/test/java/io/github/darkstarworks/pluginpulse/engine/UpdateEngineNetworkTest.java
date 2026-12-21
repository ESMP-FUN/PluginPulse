package io.github.darkstarworks.pluginpulse.engine;

import io.github.darkstarworks.pluginpulse.UpdateCheckResult;
import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.UpdateMode;
import io.github.darkstarworks.pluginpulse.source.SourceContext;
import io.github.darkstarworks.pluginpulse.source.UpdateSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How often the engine asks a source, across ticks, restarts and failures. */
class UpdateEngineNetworkTest {

    @TempDir
    Path dir;

    @Test
    void oneRequestPerIntervalAndNoneAfterARestart() {
        CountingSource source = new CountingSource("myplugin", "2.0");
        FakeEngine first = new FakeEngine(dir, source);
        first.start();
        for (int i = 0; i < 30; i++) first.tick();
        assertEquals(1, source.calls.get());
        assertEquals(1, first.consoleNotices.size());
        first.stop();

        // A restart or reload within the interval reuses the answer.
        FakeEngine second = new FakeEngine(dir, source);
        second.start();
        second.tick();
        assertEquals(1, source.calls.get());
        assertEquals(UpdateCheckResult.Status.UPDATE_AVAILABLE, second.lastResult().status());
        assertEquals("2.0", second.pendingUpdate().version());
    }

    @Test
    void anotherSourceSettingAsksAgain() {
        CountingSource a = new CountingSource("one", "2.0");
        FakeEngine first = new FakeEngine(dir, a);
        first.start();
        first.tick();
        first.stop();

        CountingSource b = new CountingSource("two", "2.0");
        FakeEngine second = new FakeEngine(dir, b);
        second.start();
        second.tick();
        assertEquals(1, b.calls.get());
    }

    @Test
    void aFailingSiteWarnsOnceAndWaits() {
        CountingSource down = new CountingSource("down", null);
        FakeEngine engine = new FakeEngine(dir, down);
        engine.start();
        for (int i = 0; i < 30; i++) engine.tick();
        assertEquals(1, down.calls.get());
        assertEquals(1, engine.warnings.size());
        assertTrue(engine.warnings.get(0).contains("Trying again by itself in about 6 hours"));
        assertNull(engine.pendingUpdate());
    }

    @Test
    void ignoreAndUnignoreUpdateStatusImmediately() {
        CountingSource source = new CountingSource("ign", "2.0");
        FakeEngine engine = new FakeEngine(dir, source);
        engine.start();
        engine.tick();
        assertEquals("2.0", engine.pendingUpdate().version());

        engine.ignoreVersion("2.0");
        assertNull(engine.pendingUpdate());
        assertTrue(engine.statusLine().contains("ignore list"), engine.statusLine());

        engine.unignoreVersion("2.0");
        assertEquals("2.0", engine.pendingUpdate().version());
        assertTrue(engine.statusLine().contains("update available: 2.0"), engine.statusLine());
    }

    @Test
    void sameJvmReloadDoesNotIncrementStagedAttempts() {
        io.github.darkstarworks.pluginpulse.state.PendingUpdateStore store =
                new io.github.darkstarworks.pluginpulse.state.PendingUpdateStore(
                        dir.resolve("pluginpulse/pending-update.json"), Logger.getAnonymousLogger());
        store.save(new io.github.darkstarworks.pluginpulse.state.PendingUpdateStore.Pending(
                "2.0", null, 0, io.github.darkstarworks.pluginpulse.state.PendingUpdateStore.currentBootId()));

        CountingSource source = new CountingSource("reload", "2.0");
        FakeEngine engine = new FakeEngine(dir, source);
        engine.start();
        assertEquals("2.0", engine.stagedVersion());
        assertEquals(0, store.load().attempts());
        assertTrue(engine.statusLine().contains("downloaded and ready"), engine.statusLine());
    }

    @Test
    void hugeRetryAfterIsCappedToMaxBackoff() {
        UpdateSource limited = new UpdateSource() {
            @Override
            public UpdateInfo fetchLatest(SourceContext ctx) throws Exception {
                throw new io.github.darkstarworks.pluginpulse.source.HttpSupport.RateLimitedException(
                        "rate limited", Long.MAX_VALUE / 2);
            }

            @Override
            public String name() {
                return "limited";
            }

            @Override
            public String cacheKey() {
                return "test:limited";
            }
        };
        FakeEngine engine = new FakeEngine(dir, limited);
        engine.start();
        engine.tick();
        assertEquals(1, engine.warnings.size());
        assertTrue(engine.warnings.get(0).contains("24 hours"), engine.warnings.get(0));
    }

    @Test
    void unknownErrorNotDoubleEscapedWhileRawExceptionIsEscaped() {
        io.github.darkstarworks.pluginpulse.i18n.MessageResolver resolver =
                new StubResolver(Map.of(
                        "engine.unknown-error", "<red>unbekannter Fehler</red>",
                        "engine.check-failed", "{plugin}: fail: {error}"
                ));
        UpdateSource blankErr = new UpdateSource() {
            @Override
            public UpdateInfo fetchLatest(SourceContext ctx) throws Exception {
                throw new java.io.IOException("");
            }

            @Override
            public String name() {
                return "blank";
            }

            @Override
            public String cacheKey() {
                return "test:blank";
            }
        };
        FakeEngine e1 = new FakeEngine(dir.resolve("e1"), blankErr, UpdateMode.NOTIFY, resolver, true, false);
        e1.start();
        e1.checkNow("player");
        assertEquals(List.of("ESC(TestPlugin): fail: <red>unbekannter Fehler</red>"), e1.sent);

        UpdateSource rawErr = new UpdateSource() {
            @Override
            public UpdateInfo fetchLatest(SourceContext ctx) throws Exception {
                throw new java.io.IOException("<red>boom</red>");
            }

            @Override
            public String name() {
                return "raw";
            }

            @Override
            public String cacheKey() {
                return "test:raw";
            }
        };
        FakeEngine e2 = new FakeEngine(dir.resolve("e2"), rawErr, UpdateMode.NOTIFY, resolver, true, false);
        e2.start();
        e2.checkNow("player");
        assertEquals(List.of("ESC(TestPlugin): fail: ESC(<red>boom</red>)"), e2.sent);
    }

    @Test
    void autoStageAutomaticApplyStaysEnglishOnConsole() throws Exception {
        io.github.darkstarworks.pluginpulse.i18n.MessageResolver resolver =
                new StubResolver(Map.of(
                        "engine.apply-starting", "LOCALE:{plugin}:{version}",
                        "engine.apply-failed", "LOCALE_FAIL:{error}"
                ));
        Path stageDir = dir.resolve("auto");
        java.nio.file.Files.createDirectories(stageDir.resolve("update"));
        java.nio.file.Path jar = stageDir.resolve("TestPlugin.jar");
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("plugin.yml"));
            zip.write("name: TestPlugin\nversion: '2.0'\nmain: test.Main\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry("data.bin"));
            byte[] pad = new byte[2048];
            new java.util.Random(7).nextBytes(pad);
            zip.write(pad);
            zip.closeEntry();
        }
        String sha256 = io.github.darkstarworks.pluginpulse.download.HashVerifier.digest(jar, "sha256");
        com.sun.net.httpserver.HttpServer srv =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] jarBytes = java.nio.file.Files.readAllBytes(jar);
        srv.createContext("/v2.jar", ex -> {
            ex.sendResponseHeaders(200, jarBytes.length);
            ex.getResponseBody().write(jarBytes);
            ex.close();
        });
        srv.start();
        try {
            String url = "http://127.0.0.1:" + srv.getAddress().getPort() + "/v2.jar";
            UpdateSource src = new UpdateSource() {
                @Override
                public UpdateInfo fetchLatest(SourceContext ctx) {
                    return new UpdateInfo("2.0", "", url, "TestPlugin.jar",
                            Map.of("sha256", sha256), jarBytes.length, true, null, 1L);
                }

                @Override
                public String name() {
                    return "auto";
                }

                @Override
                public String cacheKey() {
                    return "test:auto";
                }
            };
            FakeEngine engine = new FakeEngine(stageDir, src, UpdateMode.AUTO_STAGE, resolver, true, true);
            engine.start();
            engine.tick();
            assertEquals(1, engine.sent.size(), engine.sent.toString());
            assertTrue(engine.sent.get(0).contains("hot-reloading to 2.0"), engine.sent.get(0));
            org.junit.jupiter.api.Assertions.assertFalse(engine.sent.get(0).startsWith("LOCALE:"), engine.sent.get(0));
        } finally {
            srv.stop(0);
        }
    }

    private static final class StubResolver implements io.github.darkstarworks.pluginpulse.i18n.MessageResolver {
        private final Map<String, String> map;

        StubResolver(Map<String, String> map) {
            this.map = map;
        }

        @Override public String rawOrNull(String key, String rawLocale) { return map.get(key); }
        @Override public List<String> rawList(String key, String rawLocale) { return List.of(); }
        @Override public String resolveLocale(String rawLocale) { return "de"; }
        @Override public boolean isPerPlayer() { return false; }
        @Override public String defaultLanguage() { return "de"; }
    }

    private static final class CountingSource implements UpdateSource {
        final AtomicInteger calls = new AtomicInteger();
        final String key;
        final String version;

        CountingSource(String key, String version) {
            this.key = key;
            this.version = version;
        }

        @Override
        public UpdateInfo fetchLatest(SourceContext ctx) throws Exception {
            calls.incrementAndGet();
            if (version == null) throw new java.io.IOException("HTTP 500 from test");
            return new UpdateInfo(version, "", null, null, Map.of(), -1, true, null, 1L);
        }

        @Override
        public String name() {
            return "test";
        }

        @Override
        public String cacheKey() {
            return "test:" + key;
        }
    }

    private static final class FakeEngine extends UpdateEngine<String> {
        final List<String> consoleNotices = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        final List<String> sent = new ArrayList<>();
        private final Logger log;
        private final Path dir;
        private final boolean rich;
        private final boolean reloadable;
        private Runnable periodic;

        FakeEngine(Path dir, UpdateSource source) {
            this(dir, source, UpdateMode.NOTIFY, null, false, false);
        }

        FakeEngine(Path dir, UpdateSource source, UpdateMode mode,
                   io.github.darkstarworks.pluginpulse.i18n.MessageResolver messages,
                   boolean rich, boolean reloadable) {
            super(new EngineSettings("TestPlugin", "1.0", List.of(source), mode, Duration.ofHours(6),
                    Duration.ZERO, "test.update", null, null, null, null, true, 3, "26.4", null, messages),
                    dir, logger(dir));
            this.dir = dir;
            this.rich = rich;
            this.reloadable = reloadable;
            this.log = logger(dir);
            log.setUseParentHandlers(false);
            for (Handler h : log.getHandlers()) log.removeHandler(h);
            log.addHandler(new Handler() {
                @Override
                public void publish(LogRecord r) {
                    if (r.getLevel() == Level.WARNING) warnings.add(r.getMessage());
                }

                @Override
                public void flush() {
                }

                @Override
                public void close() {
                }
            });
        }

        private static Logger logger(Path dir) {
            return Logger.getLogger("pulse-test-" + dir.toString().hashCode());
        }

        void tick() {
            periodic.run();
        }

        @Override protected Logger logger() { return log; }
        @Override protected boolean pluginEnabled() { return true; }
        @Override protected Path currentJar() { return dir.resolve("TestPlugin.jar"); }
        @Override protected Path stagingFolder() { return dir.resolve("update"); }
        @Override protected void runAsync(Runnable task) { task.run(); }
        @Override protected Runnable runAsyncRepeating(Runnable task, Duration delay, Duration period) {
            periodic = task;
            return () -> periodic = () -> { };
        }
        @Override protected void runGlobal(Runnable task) { task.run(); }
        @Override protected boolean hasPermission(String sender, String permission) { return true; }
        @Override protected void sendPlain(String sender, String message) { sent.add(message); }
        @Override protected boolean useRichFormatting() { return rich; }
        @Override protected String escapeRichArg(String value) { return "ESC(" + value + ")"; }
        @Override protected void sendFormatted(String sender, String key, String fallback,
                                               Map<String, String> rawArgs, Map<String, String> trustedArgs) {
            if (messages != null && rich) {
                sendPlain(sender, messages.formatEscaped(key, fallback, senderLocale(sender),
                        rawArgs, trustedArgs, this::escapeRichArg));
                return;
            }
            super.sendFormatted(sender, key, fallback, rawArgs, trustedArgs);
        }
        @Override protected boolean hasReloadEngine() { return reloadable; }
        @Override protected String reloadRefusal() { return reloadable ? null : super.reloadRefusal(); }
        @Override protected void reload(Path stagedJar, Path backupJar) { }
        @Override protected String console() { return "console"; }
        @Override protected void forEachAdmin(Consumer<String> action) { }
        @Override protected void noticeAvailable(String sender, UpdateInfo info) { }
        @Override protected void noticeAvailableConsole(UpdateInfo info) { consoleNotices.add(info.version()); }
        @Override protected void noticeStaged(String sender, UpdateInfo info, boolean canReload) { }
        @Override protected void noticeStagedConsole(UpdateInfo info, boolean canReload) { }
        @Override protected SourceConfig.Platform platform() { return SourceConfig.Platform.BUKKIT; }
        @Override protected String restartPhrase() { return "restart the server"; }
        @Override protected String stagedNotAppliedHint() { return ""; }
    }
}
