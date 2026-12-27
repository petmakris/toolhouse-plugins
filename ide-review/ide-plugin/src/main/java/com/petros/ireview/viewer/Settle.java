package com.petros.ireview.viewer;

import com.intellij.util.concurrency.AppExecutorUtil;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Runs a task once a burst of events has settled: each new event moves the run {@code ms} later. Off the UI thread. */
final class Settle {
    private final Runnable task;
    private final int ms;
    private ScheduledFuture<?> next;
    private boolean closed;

    Settle(Runnable task, int ms) {
        this.task = task;
        this.ms = ms;
    }

    synchronized void poke() {
        if (closed) return;
        if (next != null) next.cancel(false);
        next = AppExecutorUtil.getAppScheduledExecutorService().schedule(task, ms, TimeUnit.MILLISECONDS);
    }

    synchronized void close() {
        closed = true;
        if (next != null) next.cancel(false);
    }
}
