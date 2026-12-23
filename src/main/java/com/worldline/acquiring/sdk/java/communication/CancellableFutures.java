package com.worldline.acquiring.sdk.java.communication;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Support for the asynchronous classes of the SDK.
 */
public final class CancellableFutures {

    private CancellableFutures() {
    }

    /**
     * Returns a future that completes with the result of the mapper applied to the result of the given future.
     * If the given future fails, so does the returned one. If the returned future is completed first, for instance cancelled or timed out, the given future is cancelled.
     */
    public static <I, O> CompletableFuture<O> map(CompletableFuture<I> inner, Function<? super I, ? extends O> mapper) {
        CompletableFuture<O> outer = new CompletableFuture<>();
        inner.whenComplete((value, error) -> {
            if (error != null) {
                fail(outer, error);
                return;
            }
            try {
                outer.complete(mapper.apply(value));
            } catch (RuntimeException | Error e) {
                outer.completeExceptionally(e);
            }
        });
        outer.whenComplete((value, error) -> inner.cancel(true));
        return outer;
    }

    /**
     * Returns a future that completes with the result of the future that the function returns for the result of the given future.
     * If either future fails, so does the returned one. If the returned future is completed first, for instance cancelled or timed out, the future that is running at that time is cancelled.
     */
    public static <I, O> CompletableFuture<O> compose(CompletableFuture<I> inner, Function<? super I, ? extends CompletableFuture<O>> next) {
        CompletableFuture<O> outer = new CompletableFuture<>();
        AtomicReference<CompletableFuture<?>> running = new AtomicReference<>(inner);
        inner.whenComplete((value, error) -> {
            if (error != null) {
                fail(outer, error);
                return;
            }
            if (outer.isDone()) {
                return;
            }
            CompletableFuture<O> second;
            try {
                second = next.apply(value);
            } catch (RuntimeException | Error e) {
                outer.completeExceptionally(e);
                return;
            }
            running.set(second);
            if (outer.isDone()) {
                // completed (cancelled, timed out) after the check above and before the second future was known
                second.cancel(true);
            }
            second.whenComplete((secondValue, secondError) -> {
                if (secondError != null) {
                    fail(outer, secondError);
                } else {
                    outer.complete(secondValue);
                }
            });
        });
        outer.whenComplete((value, error) -> running.get().cancel(true));
        return outer;
    }

    /**
     * Returns a future that completes with the result of the given future. If the given future fails, the returned one fails with the exception that
     * the mapper returns for the failure (without the wrapper that a dependent stage adds). A cancellation is not mapped.
     * If the returned future is completed first, for instance cancelled or timed out, the given future is cancelled.
     */
    public static <T> CompletableFuture<T> mapFailure(CompletableFuture<T> inner, Function<Throwable, ? extends Throwable> mapper) {
        CompletableFuture<T> outer = new CompletableFuture<>();
        inner.whenComplete((value, error) -> {
            if (error == null) {
                outer.complete(value);
                return;
            }
            Throwable cause = unwrap(error);
            if (cause instanceof CancellationException) {
                outer.cancel(false);
                return;
            }
            try {
                outer.completeExceptionally(mapper.apply(cause));
            } catch (RuntimeException | Error e) {
                outer.completeExceptionally(e);
            }
        });
        outer.whenComplete((value, error) -> inner.cancel(true));
        return outer;
    }

    /**
     * Returns a future that completes with the result of the given future, on the given executor: the code that depends on the returned future does not
     * run on the thread that completed the given future. If the given future is already done, or there is no executor, the given future is returned.
     * If the executor refuses the task, because it was stopped, the returned future is completed on the thread that completed the given future.
     * If the returned future is completed first, for instance cancelled or timed out, the given future is cancelled.
     */
    public static <T> CompletableFuture<T> completeOn(CompletableFuture<T> inner, Executor executor) {
        if (executor == null || inner.isDone()) {
            return inner;
        }
        CompletableFuture<T> outer = new CompletableFuture<>();
        inner.whenComplete((value, error) -> {
            try {
                executor.execute(() -> complete(outer, value, error));
            } catch (RuntimeException e) {
                complete(outer, value, error);
            }
        });
        outer.whenComplete((value, error) -> inner.cancel(true));
        return outer;
    }

    private static <T> void complete(CompletableFuture<T> future, T value, Throwable error) {
        if (error != null) {
            fail(future, error);
        } else {
            future.complete(value);
        }
    }

    /**
     * Completes the given future with the given error, without the wrapper that a dependent stage adds. A cancellation stays a cancellation.
     */
    public static void fail(CompletableFuture<?> future, Throwable error) {
        Throwable cause = unwrap(error);
        if (cause instanceof CancellationException) {
            future.cancel(false);
        } else {
            future.completeExceptionally(cause);
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
