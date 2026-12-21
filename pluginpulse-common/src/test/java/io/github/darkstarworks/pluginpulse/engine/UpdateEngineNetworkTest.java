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
        private final Logger log;
        private final Path dir;
        private Runnable periodic;

        FakeEngine(Path dir, UpdateSource source) {
            super(new EngineSettings("TestPlugin", "1.0", List.of(source), UpdateMode.NOTIFY, Duration.ofHours(6),
                    Duration.ZERO, "test.update", null, null, null, null, true, 3, "26.4"), dir, logger(dir));
            this.dir = dir;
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
        @Override protected void sendPlain(String sender, String message) { }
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
