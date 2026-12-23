package com.worldline.acquiring.sdk.java.communication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.util.TestFutures;

class CancellableFuturesTest {

    private static Throwable failureOf(CompletableFuture<?> future) throws Exception {
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        return exception.getCause();
    }

    @Test
    void testWithoutTheHelperCancellingADerivedFutureDoesNotCancelTheSource() {
        // this is why the class exists
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<String> derived = source.thenApply(value -> value + "!");

        derived.cancel(true);

        assertFalse(source.isDone());
    }

    @Nested
    class Map {

        @Test
        void testResultIsMapped() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            inner.complete("abc");

            assertEquals(3, outer.get(5, TimeUnit.SECONDS));
        }

        @Test
        void testFailureIsPassedOnWithoutWrapper() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);
            IllegalStateException error = new IllegalStateException("failed");

            inner.completeExceptionally(error);

            assertSame(error, failureOf(outer));
        }

        @Test
        void testFailureOfADependentStageIsUnwrapped() throws Exception {
            CompletableFuture<String> source = new CompletableFuture<>();
            // a dependent stage reports the failure of its source wrapped in a CompletionException
            CompletableFuture<String> inner = source.thenApply(value -> value);
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);
            IllegalStateException error = new IllegalStateException("failed");

            source.completeExceptionally(error);

            assertSame(error, failureOf(outer));
        }

        @Test
        void testMapperExceptionFailsTheFuture() throws Exception {
            CompletableFuture<String> inner = CompletableFuture.completedFuture("abc");
            IllegalStateException error = new IllegalStateException("mapper");

            CompletableFuture<Integer> outer = CancellableFutures.map(inner, value -> {
                throw error;
            });

            assertSame(error, failureOf(outer));
        }

        @Test
        void testCancellingTheOuterFutureCancelsTheInnerFuture() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            outer.cancel(true);

            assertTrue(outer.isCancelled());
            assertTrue(inner.isCancelled());
        }

        @Test
        void testCancellingTheInnerFutureCancelsTheOuterFuture() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            inner.cancel(true);

            assertTrue(outer.isCancelled());
            assertThrows(CancellationException.class, () -> outer.get(5, TimeUnit.SECONDS));
        }
    }

    @Nested
    class Compose {

        @Test
        void testSecondFutureProvidesTheResult() throws Exception {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<Integer> second = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> second);

            first.complete("abc");
            assertFalse(outer.isDone());
            second.complete(42);

            assertEquals(42, outer.get(5, TimeUnit.SECONDS));
        }

        @Test
        void testFailureOfTheFirstFutureSkipsTheFunction() throws Exception {
            CompletableFuture<String> first = new CompletableFuture<>();
            boolean[] called = new boolean[1];
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> {
                called[0] = true;
                return CompletableFuture.completedFuture(1);
            });
            IllegalStateException error = new IllegalStateException("first");

            first.completeExceptionally(error);

            assertSame(error, failureOf(outer));
            assertFalse(called[0]);
        }

        @Test
        void testFailureOfTheSecondFuture() throws Exception {
            CompletableFuture<String> first = CompletableFuture.completedFuture("abc");
            IllegalStateException error = new IllegalStateException("second");

            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> {
                CompletableFuture<Integer> second = new CompletableFuture<>();
                second.completeExceptionally(error);
                return second;
            });

            assertSame(error, failureOf(outer));
        }

        @Test
        void testFunctionExceptionFailsTheFuture() throws Exception {
            IllegalStateException error = new IllegalStateException("function");

            CompletableFuture<Integer> outer = CancellableFutures.compose(CompletableFuture.completedFuture("abc"), value -> {
                throw error;
            });

            assertSame(error, failureOf(outer));
        }

        @Test
        void testCancellingWhileTheFirstFutureRunsCancelsIt() {
            CompletableFuture<String> first = new CompletableFuture<>();
            boolean[] called = new boolean[1];
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> {
                called[0] = true;
                return CompletableFuture.completedFuture(1);
            });

            outer.cancel(true);

            assertTrue(first.isCancelled());
            assertFalse(called[0]);
        }

        @Test
        void testCancellingWhileTheSecondFutureRunsCancelsIt() {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<Integer> second = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> second);
            first.complete("abc");

            outer.cancel(true);

            assertTrue(second.isCancelled());
            assertTrue(outer.isCancelled());
        }

        @Test
        void testCancellingTheSecondFutureCancelsTheOuterFuture() {
            CompletableFuture<String> first = CompletableFuture.completedFuture("abc");
            CompletableFuture<Integer> second = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> second);

            second.cancel(true);

            assertTrue(outer.isCancelled());
        }
    }

    @Nested
    class MapFailure {

        @Test
        void testResultIsPassedOn() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> new IllegalStateException("mapped"));

            inner.complete("abc");

            assertEquals("abc", outer.get(5, TimeUnit.SECONDS));
        }

        @Test
        void testFailureIsMapped() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            IllegalArgumentException original = new IllegalArgumentException("original");
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> {
                assertSame(original, error);
                return new IllegalStateException("mapped");
            });

            inner.completeExceptionally(original);

            Throwable failure = failureOf(outer);
            assertInstanceOf(IllegalStateException.class, failure);
            assertEquals("mapped", failure.getMessage());
        }

        @Test
        void testMapperGetsTheExceptionWithoutWrapper() throws Exception {
            CompletableFuture<String> source = new CompletableFuture<>();
            CompletableFuture<String> inner = source.thenApply(value -> value);
            IllegalArgumentException original = new IllegalArgumentException("original");
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> error);

            source.completeExceptionally(original);

            assertSame(original, failureOf(outer));
        }

        @Test
        void testCancellationIsNotMapped() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> new IllegalStateException("mapped"));

            inner.cancel(true);

            assertTrue(outer.isCancelled());
        }

        @Test
        void testCancellingTheOuterFutureCancelsTheInnerFuture() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> error);

            outer.cancel(true);

            assertTrue(inner.isCancelled());
        }
    }

    @Nested
    class Fail {

        @Test
        void testWrapperIsRemoved() throws Exception {
            CompletableFuture<String> future = new CompletableFuture<>();
            IllegalStateException error = new IllegalStateException("failed");

            CancellableFutures.fail(future, new CompletionException(new CompletionException(error)));

            assertSame(error, failureOf(future));
        }

        @Test
        void testCancellationStaysACancellation() {
            CompletableFuture<String> future = new CompletableFuture<>();

            CancellableFutures.fail(future, new CompletionException(new CancellationException()));

            assertTrue(future.isCancelled());
        }
    }

    /**
     * The caller can complete a returned future in another way than by cancelling it: {@code orTimeout} fails it with a {@link TimeoutException}.
     * The future that is running is cancelled then too, or the request that it stands for would go on and keep its connection.
     */
    @Nested
    class CompletedByTheCaller {

        @Test
        void testMapCancelsTheInnerFutureWhenTheOuterFutureTimesOut() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            TestFutures.orTimeout(outer, 50, TimeUnit.MILLISECONDS);

            assertInstanceOf(TimeoutException.class, failureOf(outer));
            assertTrue(inner.isCancelled());
        }

        @Test
        void testComposeCancelsTheFirstFutureWhenTheOuterFutureTimesOut() throws Exception {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> CompletableFuture.completedFuture(value.length()));

            TestFutures.orTimeout(outer, 50, TimeUnit.MILLISECONDS);

            assertInstanceOf(TimeoutException.class, failureOf(outer));
            assertTrue(first.isCancelled());
        }

        @Test
        void testComposeCancelsTheSecondFutureWhenTheOuterFutureTimesOut() throws Exception {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<Integer> second = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> second);
            first.complete("abc");

            TestFutures.orTimeout(outer, 50, TimeUnit.MILLISECONDS);

            assertInstanceOf(TimeoutException.class, failureOf(outer));
            assertTrue(second.isCancelled());
            assertFalse(first.isCancelled());
        }

        @Test
        void testComposeCancelsTheSecondFutureWhenTheOuterFutureWasCompletedWhileTheFunctionRan() {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<Integer> second = new CompletableFuture<>();
            AtomicReference<CompletableFuture<Integer>> outerReference = new AtomicReference<>();
            CompletableFuture<Integer> outer = CancellableFutures.compose(first, value -> {
                // the caller completes the future while the second future is being created
                outerReference.get().completeExceptionally(new TimeoutException());
                return second;
            });
            outerReference.set(outer);

            first.complete("abc");

            assertTrue(second.isCancelled());
        }

        @Test
        void testMapFailureCancelsTheInnerFutureWhenTheOuterFutureIsFailed() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<String> outer = CancellableFutures.mapFailure(inner, error -> error);

            outer.completeExceptionally(new IllegalStateException("failed by the caller"));

            assertTrue(inner.isCancelled());
        }

        @Test
        void testCompleteOnCancelsTheInnerFutureWhenTheOuterFutureTimesOut() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<String> outer = CancellableFutures.completeOn(inner, Runnable::run);

            TestFutures.orTimeout(outer, 50, TimeUnit.MILLISECONDS);

            assertInstanceOf(TimeoutException.class, failureOf(outer));
            assertTrue(inner.isCancelled());
        }

        @Test
        void testCompletingTheOuterFutureWithAValueCancelsTheInnerFuture() {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            outer.complete(42);

            assertTrue(inner.isCancelled());
        }

        @Test
        void testTheInnerFutureIsNotCancelledWhenItHasCompleted() throws Exception {
            CompletableFuture<String> inner = new CompletableFuture<>();
            CompletableFuture<Integer> outer = CancellableFutures.map(inner, String::length);

            inner.complete("abc");

            assertEquals(3, outer.get(5, TimeUnit.SECONDS));
            assertFalse(inner.isCancelled());
            assertEquals("abc", inner.get());
        }
    }
}
