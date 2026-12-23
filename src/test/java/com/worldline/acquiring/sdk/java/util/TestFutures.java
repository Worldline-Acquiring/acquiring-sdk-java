package com.worldline.acquiring.sdk.java.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Helpers for the tests of futures.
 */
public final class TestFutures {

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "test-futures-timer");
        thread.setDaemon(true);
        return thread;
    });

    private TestFutures() {
    }

    /**
     * Does what {@code CompletableFuture.orTimeout} does: when the future is not done after the timeout, it is completed exceptionally with a
     * {@link TimeoutException}, which is not a cancellation. It is not part of Java 8, which the SDK may still support.
     *
     * @return The given future.
     */
    public static <T> CompletableFuture<T> orTimeout(CompletableFuture<T> future, long timeout, TimeUnit unit) {
        if (!future.isDone()) {
            ScheduledFuture<?> timer = TIMER.schedule(() -> future.completeExceptionally(new TimeoutException()), timeout, unit);
            future.whenComplete((value, failure) -> timer.cancel(false));
        }
        return future;
    }
}
