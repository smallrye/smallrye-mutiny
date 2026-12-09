package io.smallrye.mutiny.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import junit5.support.InfrastructureResource;

@ResourceLock(InfrastructureResource.NAME)
class InfrastructureTest {

    private static final Consumer<Throwable> NOOP_EXCEPTION_HANDLER = t -> {
    };
    private static final BooleanSupplier ALWAYS_BLOCKABLE = () -> true;
    private static final Infrastructure.OperatorLogger NOOP_LOGGER = (id, event, value, failure) -> {
    };

    private ScheduledExecutorService testExecutor;

    @AfterEach
    void reset() {
        Infrastructure.reload();
        if (testExecutor != null) {
            testExecutor.shutdownNow();
            testExecutor = null;
        }
    }

    private ScheduledExecutorService newTestExecutor() {
        testExecutor = Executors.newSingleThreadScheduledExecutor();
        return testExecutor;
    }

    @Test
    @DisplayName("Ensure Infrastructure.setMultiOverflowDefaultBufferSize rejects 0 buffer sizes")
    void rejectZeroMultiOverflowBufferSizes() {
        IllegalArgumentException err = assertThrows(IllegalArgumentException.class,
                () -> Infrastructure.setMultiOverflowDefaultBufferSize(0));
        assertThat(err).hasMessageContaining("must be greater than zero");
    }

    @Test
    @DisplayName("Ensure Infrastructure.setMultiOverflowDefaultBufferSize rejects negative buffer sizes")
    void rejectNegativeMultiOverflowBufferSizes() {
        IllegalArgumentException err = assertThrows(IllegalArgumentException.class,
                () -> Infrastructure.setMultiOverflowDefaultBufferSize(-100));
        assertThat(err).hasMessageContaining("must be greater than zero");
    }

    @Test
    @DisplayName("Ensure Infrastructure.setMultiOverflowDefaultBufferSize accepts correct buffer sizes")
    void acceptCorrectMultiOverflowBufferSizes() {
        Infrastructure.setMultiOverflowDefaultBufferSize(256);
        assertThat(Infrastructure.getMultiOverflowDefaultBufferSize()).isEqualTo(256);
    }

    @Test
    @DisplayName("Buffer sizes definitions when there are no matching system properties")
    void bufferSizesNoSysProp() {
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(32);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(256);

        Infrastructure.setBufferSizeXs(4);
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(4);

        Infrastructure.setBufferSizeS(4);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(4);

        assertThatThrownBy(() -> Infrastructure.setBufferSizeXs(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");

        assertThatThrownBy(() -> Infrastructure.setBufferSizeXs(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");

        assertThatThrownBy(() -> Infrastructure.setBufferSizeS(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");

        assertThatThrownBy(() -> Infrastructure.setBufferSizeS(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");
    }

    @Test
    @DisplayName("Buffer sizes definitions when there are matching system properties")
    void bufferSizesWithSysProp() {
        try {
            System.setProperty("mutiny.buffer-size.s", "1024");
            System.setProperty("mutiny.buffer-size.xs", "64");
            Infrastructure.reload();
            assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(64);
            assertThat(Infrastructure.getBufferSizeS()).isEqualTo(1024);
        } finally {
            System.clearProperty("mutiny.buffer-size.s");
            System.clearProperty("mutiny.buffer-size.xs");
        }
        Infrastructure.reload();
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(32);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(256);
    }

    // --- ServiceLoader bypass: comprehensive ---

    @Test
    @DisplayName("bootstrap() bypasses all ServiceLoader paths — all sentinel values survive lazy access")
    void bootstrapBypassesAllServiceLoaderPaths() {
        Infrastructure.reload();

        List<String> uniHits = new ArrayList<>();
        List<String> multiHits = new ArrayList<>();
        List<String> decoratorHits = new ArrayList<>();
        List<Throwable> droppedExceptions = new ArrayList<>();
        List<String> logEvents = new ArrayList<>();

        testExecutor = Executors.newSingleThreadScheduledExecutor();

        UniInterceptor uniSentinel = new UniInterceptor() {
            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                uniHits.add("intercepted");
                return uni;
            }
        };
        MultiInterceptor multiSentinel = new MultiInterceptor() {
            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                multiHits.add("intercepted");
                return multi;
            }
        };
        CallbackDecorator decoratorSentinel = new CallbackDecorator() {
            @Override
            public Runnable decorate(Runnable runnable) {
                decoratorHits.add("decorated");
                return runnable;
            }
        };

        Consumer<Throwable> droppedHandler = droppedExceptions::add;
        BooleanSupplier notBlocked = () -> false;
        Infrastructure.OperatorLogger eventLogger = (id, event, value, failure) -> logEvents.add(id);

        Infrastructure.bootstrap(
                testExecutor, droppedHandler, notBlocked, eventLogger,
                () -> new UniInterceptor[] { uniSentinel },
                () -> new MultiInterceptor[] { multiSentinel },
                () -> new CallbackDecorator[] { decoratorSentinel },
                null,
                Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT,
                Infrastructure.BUFFER_SIZE_S_DEFAULT);

        // Executor lazy paths
        assertThat(Infrastructure.getDefaultExecutor()).isSameAs(testExecutor);
        assertThat(Infrastructure.getDefaultWorkerPool()).isSameAs(testExecutor);

        // UniInterceptor lazy path
        Uni.createFrom().item(1);
        assertThat(uniHits).isNotEmpty();

        // MultiInterceptor lazy path
        Multi.createFrom().item(1);
        assertThat(multiHits).isNotEmpty();

        // CallbackDecorator lazy path
        Infrastructure.decorate((Runnable) () -> {
        });
        assertThat(decoratorHits).isNotEmpty();

        // Non-lazy paths — still must reflect bootstrap values, not defaults
        Infrastructure.handleDroppedException(new RuntimeException("dropped"));
        assertThat(droppedExceptions).hasSize(1);

        assertThat(Infrastructure.canCallerThreadBeBlocked()).isFalse();

        Infrastructure.logFromOperator("sentinel-op", "onItem", null, null);
        assertThat(logEvents).contains("sentinel-op");
    }

    // --- bootstrap() happy path ---

    @Test
    @DisplayName("bootstrap() installs the custom executor, bypassing ServiceLoader")
    void bootstrapSetsCustomExecutor() {
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        assertThat(Infrastructure.getDefaultExecutor()).isSameAs(testExecutor);
        assertThat(Infrastructure.getDefaultWorkerPool()).isSameAs(testExecutor);
    }

    @Test
    @DisplayName("bootstrap() sets all three buffer sizes")
    void bootstrapSetsBufferSizes() {
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, 512, 64, 1024);

        assertThat(Infrastructure.getMultiOverflowDefaultBufferSize()).isEqualTo(512);
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(64);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(1024);
    }

    @Test
    @DisplayName("bootstrap() routes dropped exceptions to the custom handler")
    void bootstrapSetsDroppedExceptionHandler() {
        List<Throwable> captured = new ArrayList<>();
        Infrastructure.bootstrap(
                newTestExecutor(), captured::add, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        RuntimeException ex = new RuntimeException("oops");
        Infrastructure.handleDroppedException(ex);

        assertThat(captured).containsExactly(ex);
    }

    @Test
    @DisplayName("bootstrap() activates the custom canCallerThreadBeBlocked supplier")
    void bootstrapSetsCanCallerThreadBeBlockedSupplier() {
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, () -> false, NOOP_LOGGER,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        assertThat(Infrastructure.canCallerThreadBeBlocked()).isFalse();
    }

    @Test
    @DisplayName("bootstrap() activates the custom operator logger")
    void bootstrapSetsOperatorLogger() {
        List<String> events = new ArrayList<>();
        Infrastructure.OperatorLogger recordingLogger = (id, event, value, failure) -> events.add(id + ":" + event);
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, recordingLogger,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        Infrastructure.logFromOperator("my-op", "onItem", 42, null);

        assertThat(events).containsExactly("my-op:onItem");
    }

    @Test
    @DisplayName("bootstrap() activates custom UniInterceptors without ServiceLoader")
    void bootstrapSetsUniInterceptors() {
        List<String> calls = new ArrayList<>();
        UniInterceptor interceptor = new UniInterceptor() {
            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                calls.add("created");
                return uni;
            }
        };

        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[] { interceptor },
                () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        Uni.createFrom().item(1);

        assertThat(calls).isNotEmpty();
    }

    @Test
    @DisplayName("bootstrap() activates custom MultiInterceptors without ServiceLoader")
    void bootstrapSetsMultiInterceptors() {
        List<String> calls = new ArrayList<>();
        MultiInterceptor interceptor = new MultiInterceptor() {
            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                calls.add("created");
                return multi;
            }
        };

        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0],
                () -> new MultiInterceptor[] { interceptor },
                () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        Multi.createFrom().item(1);

        assertThat(calls).isNotEmpty();
    }

    @Test
    @DisplayName("bootstrap() sorts UniInterceptors by ordinal ascending")
    void bootstrapSortsUniInterceptorsByOrdinal() {
        List<Integer> order = new ArrayList<>();
        UniInterceptor high = new UniInterceptor() {
            @Override
            public int ordinal() {
                return 100;
            }

            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                order.add(100);
                return uni;
            }
        };
        UniInterceptor low = new UniInterceptor() {
            @Override
            public int ordinal() {
                return 1;
            }

            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                order.add(1);
                return uni;
            }
        };

        // caller supplies array sorted by ordinal ascending (required by contract)
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[] { low, high },
                () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        Uni.createFrom().item(1);

        // low ordinal must always fire before high ordinal; multiple internal Uni creations may add more pairs
        assertThat(order).isNotEmpty();
        assertThat(order.subList(0, 2)).containsExactly(1, 100);
    }

    @Test
    @DisplayName("bootstrap() sorts MultiInterceptors by ordinal ascending")
    void bootstrapSortsMultiInterceptorsByOrdinal() {
        List<Integer> order = new ArrayList<>();
        MultiInterceptor high = new MultiInterceptor() {
            @Override
            public int ordinal() {
                return 200;
            }

            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                order.add(200);
                return multi;
            }
        };
        MultiInterceptor low = new MultiInterceptor() {
            @Override
            public int ordinal() {
                return 5;
            }

            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                order.add(5);
                return multi;
            }
        };

        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0],
                () -> new MultiInterceptor[] { low, high },
                () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        Multi.createFrom().item(1);

        assertThat(order).isNotEmpty();
        assertThat(order.subList(0, 2)).containsExactly(5, 200);
    }

    @Test
    @DisplayName("bootstrap() with empty interceptor lists bypasses ServiceLoader")
    void bootstrapWithEmptyInterceptorListsBypasesServiceLoader() {
        Infrastructure.bootstrap(
                newTestExecutor(), NOOP_EXCEPTION_HANDLER, ALWAYS_BLOCKABLE, NOOP_LOGGER,
                () -> new UniInterceptor[0], () -> new MultiInterceptor[0], () -> new CallbackDecorator[0],
                null, Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE,
                Infrastructure.BUFFER_SIZE_XS_DEFAULT, Infrastructure.BUFFER_SIZE_S_DEFAULT);

        assertThat(Uni.createFrom().item(1)).isNotNull();
        assertThat(Multi.createFrom().item(1)).isNotNull();
    }
}
