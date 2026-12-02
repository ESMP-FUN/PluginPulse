package io.github.darkstarworks.ppcompanion.setup;

import io.github.darkstarworks.pluginpulse.platform.SchedulerAdapter;

import java.util.concurrent.atomic.AtomicReference;

/** Runs a task once after a delay, on any server (the library's scheduler has no one-shot delay). */
public final class Delay {

    private Delay() {
    }

    /** Runs {@code task} once after {@code ticks}; the returned handle cancels it before then. */
    public static SchedulerAdapter.TaskHandle run(SchedulerAdapter scheduler, long ticks, Runnable task) {
        AtomicReference<SchedulerAdapter.TaskHandle> ref = new AtomicReference<>();
        // The repeat is a day apart and cancelled on the first run, so it only fires once.
        SchedulerAdapter.TaskHandle handle = scheduler.runAsyncRepeating(() -> {
            SchedulerAdapter.TaskHandle self = ref.get();
            if (self != null) self.cancel();
            task.run();
        }, ticks, 20L * 60 * 60 * 24);
        ref.set(handle);
        return handle;
    }
}
