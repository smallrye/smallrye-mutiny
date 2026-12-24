package io.smallrye.mutiny.helpers.test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A scheduled executor that records the delay it is asked for in milliseconds, and runs the task immediately.
 * It lets tests check the back-off delays without waiting for them.
 */
public class DelayRecordingExecutor extends ScheduledThreadPoolExecutor implements AutoCloseable {

    private final List<Long> delays = new CopyOnWriteArrayList<>();

    public DelayRecordingExecutor() {
        super(2);
    }

    public List<Long> delays() {
        return delays;
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        delays.add(unit.toMillis(delay));
        return super.schedule(command, 0, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        shutdownNow();
    }
}
