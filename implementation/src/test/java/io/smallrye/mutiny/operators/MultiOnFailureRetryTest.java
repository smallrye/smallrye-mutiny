package io.smallrye.mutiny.operators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.smallrye.mutiny.CompositeException;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.groups.MultiRetry;
import io.smallrye.mutiny.helpers.test.AssertSubscriber;
import io.smallrye.mutiny.helpers.test.DelayRecordingExecutor;
import io.smallrye.mutiny.unchecked.Unchecked;
import junit5.support.InfrastructureResource;

@ResourceLock(value = InfrastructureResource.NAME, mode = ResourceAccessMode.READ)
public class MultiOnFailureRetryTest {

    private AtomicInteger numberOfSubscriptions;
    private Multi<Integer> failing;

    @BeforeEach
    public void init() {
        numberOfSubscriptions = new AtomicInteger();
        failing = Multi.createFrom()
                .<Integer> emitter(emitter -> emitter.emit(1).emit(2).emit(3).fail(new IOException("boom")))
                .onSubscription().invoke(s -> numberOfSubscriptions.incrementAndGet());
    }

    @Test
    public void testThatUpstreamCannotBeNull() {
        assertThrows(IllegalArgumentException.class, () -> new MultiRetry<>(null, null));
    }

    @Test
    public void testThatTheNumberOfAttemptMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> Multi.createFrom().nothing()
                .onFailure().retry().atMost(-1));
    }

    @Test
    public void testThatTheNumberOfAttemptMustBePositive2() {
        assertThrows(IllegalArgumentException.class, () -> Multi.createFrom().nothing()
                .onFailure().retry().atMost(0));
    }

    @Test
    public void testNoRetryOnNoFailure() {
        AssertSubscriber<Integer> subscriber = AssertSubscriber.create(5);

        Multi.createFrom().range(1, 4)
                .onFailure().retry().atMost(5)
                .subscribe().withSubscriber(subscriber);

        subscriber
                .assertItems(1, 2, 3)
                .assertCompleted();
    }

    @Test
    public void testWithASingleRetry() {
        AssertSubscriber<Integer> subscriber = AssertSubscriber.create(10);

        failing
                .onFailure().retry().atMost(1)
                .subscribe().withSubscriber(subscriber);

        subscriber
                .assertSubscribed()
                .assertFailedWith(IOException.class, "boom")
                .assertItems(1, 2, 3, 1, 2, 3);

        assertThat(numberOfSubscriptions).hasValue(2);
    }

    @Test
    public void testWithASingleRetryAndRequests() {
        AssertSubscriber<Integer> subscriber = AssertSubscriber.create(0);

        failing
                .onFailure().retry().atMost(1)
                .subscribe().withSubscriber(subscriber);

        subscriber
                .assertSubscribed()
                .assertHasNotReceivedAnyItem()
                .request(4)
                .assertItems(1, 2, 3, 1)
                .request(2)
                .assertFailedWith(IOException.class, "boom")
                .assertItems(1, 2, 3, 1, 2, 3);

        assertThat(numberOfSubscriptions).hasValue(2);
    }

    @Test
    public void testRetryIndefinitely() {
        AssertSubscriber<Integer> subscriber = AssertSubscriber.create(20);

        failing.onFailure().retry().indefinitely()
                .subscribe().withSubscriber(subscriber);

        await().until(() -> subscriber.getItems().size() > 10);
        subscriber.cancel();

        subscriber.assertNotTerminated();
    }

    @Test
    public void testWithRetryingGoingBackToSuccess() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new RuntimeException("boom");
                    }
                })
                .onFailure().retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);
    }

    @Test
    public void testWithRetryWithBackoffWithPredicate() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    int counter = count.getAndIncrement();
                    if (counter == 3 || counter == 4) {
                        throw new IllegalArgumentException("must-retry");
                    }
                    if (counter == 5) {
                        throw new RuntimeException("boom");
                    }
                })
                .onFailure(IllegalArgumentException.class)
                .retry()
                .withBackOff(Duration.ofMillis(10)).atMost(3)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitFailure()
                .assertFailedWith(RuntimeException.class, "boom")
                .assertItems(1, 2, 3);
    }

    @Test
    public void testThatYouCannotUseWhenIfBackoffIsConfigured() {
        assertThrows(IllegalArgumentException.class, () -> Multi.createFrom().item("hello")
                .onFailure().retry().withBackOff(Duration.ofSeconds(1)).when(t -> Multi.createFrom().item(t)));
    }

    @Test
    public void testJitterValidation() {
        assertThrows(IllegalArgumentException.class, () -> Multi.createFrom().item("hello")
                .onFailure().retry().withJitter(2));
    }

    @Test
    public void checkThatItDoesOnlyRetryOnMatchingExceptionWithRetryAtMost() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyRuntimeException("boom");
                    }
                })
                .onFailure(MyRuntimeException.class).retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().contains("boom")).retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(ArithmeticException.class).retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().equalsIgnoreCase("wrong")).retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> {
                    throw new RuntimeException("expected");
                }).retry().atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(CompositeException.class, "expected");
    }

    @Test
    public void checkThatItDoesOnlyRetryOnMatchingExceptionWithRetryAtMostAndBackOff() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyRuntimeException("boom");
                    }
                })
                .onFailure(MyRuntimeException.class).retry().withBackOff(Duration.ofMillis(2)).atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitCompletion()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().contains("boom")).retry().withBackOff(Duration.ofMillis(2)).atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitCompletion()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(ArithmeticException.class).retry().withBackOff(Duration.ofMillis(2)).atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitFailure()
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().equalsIgnoreCase("wrong")).retry()
                .withBackOff(Duration.ofMillis(2)).atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitFailure()
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> {
                    throw new RuntimeException("expected");
                }).retry().withBackOff(Duration.ofMillis(2)).atMost(2)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .awaitFailure()
                .assertFailedWith(CompositeException.class, "expected");
    }

    @Test
    public void checkThatItDoesOnlyRetryOnMatchingExceptionWithRetryWhen() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyRuntimeException("boom");
                    }
                })
                .onFailure(MyRuntimeException.class).retry().when(t -> Multi.createFrom().items(1, 1, 1, 1))
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().contains("boom")).retry().when(t -> Multi.createFrom().items(1, 1, 1, 1))
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(ArithmeticException.class).retry().when(t -> Multi.createFrom().items(1, 1, 1, 1))
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().equalsIgnoreCase("wrong"))
                .retry().when(t -> Multi.createFrom().items(1, 1, 1, 1))
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> {
                    throw new RuntimeException("expected");
                }).retry().when(t -> Multi.createFrom().items(1, 1, 1, 1))
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(CompositeException.class, "expected");
    }

    @Test
    public void checkThatItDoesOnlyRetryOnMatchingExceptionWithRetryUntil() {
        AtomicInteger count = new AtomicInteger();

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyRuntimeException("boom");
                    }
                })
                .onFailure(MyRuntimeException.class).retry().until(t -> true)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().contains("boom")).retry().until(t -> true)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertCompleted()
                .assertItems(1, 2, 3, 4);

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(ArithmeticException.class).retry().until(t -> true)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> t.getMessage().equalsIgnoreCase("wrong"))
                .retry().until(t -> true)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(RuntimeException.class, "boom");

        count.set(0);

        Multi.createFrom().items(1, 2, 3, 4)
                .onItem().invoke(Unchecked.consumer(i -> {
                    if (count.getAndIncrement() < 2) {
                        throw new MyException("boom");
                    }
                }))
                .onFailure(t -> {
                    throw new RuntimeException("expected");
                }).retry().until(t -> true)
                .subscribe().withSubscriber(AssertSubscriber.create(10))
                .assertFailedWith(CompositeException.class, "expected");
    }

    @Test
    public void rejectNullExecutors() {
        assertThatThrownBy(() -> Multi.createFrom().items(1, 2, 3)
                .onFailure().retry().withExecutor(null).withBackOff(Duration.ofMillis(100)).atMost(5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("`executor` must not be `null`");
    }

    private static Multi<Integer> alwaysFailing(AtomicInteger attempts) {
        return Multi.createFrom().deferred(() -> {
            attempts.incrementAndGet();
            return Multi.createFrom().failure(new IOException("boom"));
        });
    }

    private static void awaitFailure(Multi<Integer> multi) {
        multi.subscribe().withSubscriber(AssertSubscriber.create(1))
                .awaitFailure(Duration.ofSeconds(10))
                .assertFailedWith(IOException.class, "boom");
    }

    @Test
    public void testRetryWithBackOffAtMostIsCountedPerSubscription() {
        AtomicInteger attempts = new AtomicInteger();
        try (DelayRecordingExecutor executor = new DelayRecordingExecutor()) {
            Multi<Integer> multi = alwaysFailing(attempts).onFailure().retry().withExecutor(executor)
                    .withBackOff(Duration.ofMillis(10), Duration.ofSeconds(1)).withJitter(0).atMost(3);
            for (int i = 0; i < 3; i++) {
                attempts.set(0);
                executor.delays().clear();
                awaitFailure(multi);
                assertThat(attempts).hasValue(4);
                assertThat(executor.delays()).containsExactly(10L, 20L, 40L);
            }
        }
    }

    @Test
    public void testRetryWithBackOffAtMostWithConcurrentSubscriptions() throws Exception {
        int subscriptions = 4;
        AtomicInteger attempts = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(subscriptions);
        try (DelayRecordingExecutor executor = new DelayRecordingExecutor()) {
            Multi<Integer> multi = alwaysFailing(attempts).onFailure().retry().withExecutor(executor)
                    .withBackOff(Duration.ofMillis(10), Duration.ofSeconds(1)).withJitter(0).atMost(3);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < subscriptions; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    awaitFailure(multi);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
            assertThat(attempts).hasValue(4 * subscriptions);
            assertThat(executor.delays()).hasSize(3 * subscriptions);
            assertThat(executor.delays().stream().filter(d -> d == 10L).count()).isEqualTo(subscriptions);
            assertThat(executor.delays().stream().filter(d -> d == 20L).count()).isEqualTo(subscriptions);
            assertThat(executor.delays().stream().filter(d -> d == 40L).count()).isEqualTo(subscriptions);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void testRetryWithBackOffExpireInIsCountedFromSubscription() throws InterruptedException {
        AtomicInteger attempts = new AtomicInteger();
        try (DelayRecordingExecutor executor = new DelayRecordingExecutor()) {
            Multi<Integer> multi = alwaysFailing(attempts).onFailure().retry().withExecutor(executor)
                    .withBackOff(Duration.ofMillis(10), Duration.ofSeconds(1)).withJitter(0).expireIn(200);
            // The window of the first subscription would be over if it was counted from the assembly
            Thread.sleep(400);
            for (int i = 0; i < 2; i++) {
                attempts.set(0);
                awaitFailure(multi);
                assertThat(attempts.get()).isGreaterThan(1);
            }
        }
    }

    @Test
    public void testRetryWithBackOffExpireAtIsAbsolute() throws InterruptedException {
        AtomicInteger attempts = new AtomicInteger();
        try (DelayRecordingExecutor executor = new DelayRecordingExecutor()) {
            Multi<Integer> multi = alwaysFailing(attempts).onFailure().retry().withExecutor(executor)
                    .withBackOff(Duration.ofMillis(10), Duration.ofSeconds(1)).withJitter(0)
                    .expireAt(System.currentTimeMillis() + 200);
            Thread.sleep(400);
            for (int i = 0; i < 2; i++) {
                attempts.set(0);
                awaitFailure(multi);
                assertThat(attempts).hasValue(1);
            }
        }
    }

    @Test
    public void testNestedRetryWithBackOffGetsAllInnerRetries() {
        AtomicInteger withBackOff = new AtomicInteger();
        AtomicInteger withoutBackOff = new AtomicInteger();
        try (DelayRecordingExecutor executor = new DelayRecordingExecutor()) {
            awaitFailure(alwaysFailing(withBackOff).onFailure().retry().withExecutor(executor)
                    .withBackOff(Duration.ofMillis(10)).atMost(2)
                    .onFailure().retry().atMost(2));
        }
        awaitFailure(alwaysFailing(withoutBackOff).onFailure().retry().atMost(2)
                .onFailure().retry().atMost(2));
        assertThat(withoutBackOff).hasValue(9);
        assertThat(withBackOff).hasValue(9);
    }

    public static class MyException extends Exception {

        public MyException(String m) {
            super(m);
        }
    }

    public static class MyRuntimeException extends RuntimeException {

        public MyRuntimeException(String m) {
            super(m);
        }
    }

}
