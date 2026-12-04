package io.smallrye.mutiny.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import junit5.support.InfrastructureResource;

@ResourceLock(InfrastructureResource.NAME)
class InfrastructureTest {

    @AfterEach
    void reset() {
        Infrastructure.resetDroppedExceptionHandler();
        Infrastructure.resetCanCallerThreadBeBlockedSupplier();
        Infrastructure.setDefaultExecutor();
        Infrastructure.reload();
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

    @Test
    @DisplayName("configure() sets the default executor")
    void configureSetsExecutor() {
        Executor executor = Runnable::run;
        Infrastructure.configure(new InfrastructureConfiguration()
                .withDefaultExecutor(executor));
        assertThat(Infrastructure.getDefaultExecutor()).isSameAs(executor);
    }

    @Test
    @DisplayName("configure() applies uni interceptors during pipeline assembly")
    void configureAppliesUniInterceptors() {
        AtomicBoolean called = new AtomicBoolean();
        UniInterceptor interceptor = new UniInterceptor() {
            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                called.set(true);
                return uni;
            }
        };
        Infrastructure.configure(new InfrastructureConfiguration()
                .withUniInterceptors(List.of(interceptor)));
        Uni.createFrom().item(1);
        assertThat(called).isTrue();
    }

    @Test
    @DisplayName("configure() applies multi interceptors during pipeline assembly")
    void configureAppliesMultiInterceptors() {
        AtomicBoolean called = new AtomicBoolean();
        MultiInterceptor interceptor = new MultiInterceptor() {
            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                called.set(true);
                return multi;
            }
        };
        Infrastructure.configure(new InfrastructureConfiguration()
                .withMultiInterceptors(List.of(interceptor)));
        Multi.createFrom().item(1);
        assertThat(called).isTrue();
    }

    @Test
    @DisplayName("configure() rejects null config")
    void configureRejectsNull() {
        assertThatThrownBy(() -> Infrastructure.configure(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("InfrastructureConfiguration validates parameters")
    void configurationValidation() {
        assertThatThrownBy(() -> new InfrastructureConfiguration().withDefaultExecutor(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InfrastructureConfiguration().withUniInterceptors(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InfrastructureConfiguration().withBufferSizeXs(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InfrastructureConfiguration().withBufferSizeS(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("configure() does not shut down the previous executor")
    void configureDoesNotShutDownPreviousExecutor() {
        ExecutorService previous = Executors.newCachedThreadPool();
        try {
            Infrastructure.setDefaultExecutor(previous, false);
            Infrastructure.configure(new InfrastructureConfiguration()
                    .withDefaultExecutor(Runnable::run));
            assertThat(previous.isShutdown()).isFalse();
        } finally {
            previous.shutdownNow();
        }
    }

    @Test
    @DisplayName("reload() keeps the default executor and the caller thread blocking check supplier")
    void reloadKeepsExecutorAndBlockingSupplier() {
        ExecutorService executor = Executors.newCachedThreadPool();
        try {
            Infrastructure.setDefaultExecutor(executor, false);
            Infrastructure.setCanCallerThreadBeBlockedSupplier(() -> false);

            Infrastructure.reload();

            assertThat(Infrastructure.getDefaultExecutor()).isSameAs(executor);
            assertThat(executor.isShutdown()).isFalse();
            assertThat(Infrastructure.canCallerThreadBeBlocked()).isFalse();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Malformed buffer size system property throws NumberFormatException")
    void malformedBufferSizePropertyThrows() {
        try {
            System.setProperty("mutiny.buffer-size.xs", "not-a-number");
            assertThatThrownBy(Infrastructure::reload)
                    .isInstanceOf(NumberFormatException.class);
        } finally {
            System.clearProperty("mutiny.buffer-size.xs");
        }
    }

    @Test
    @DisplayName("configure() sets buffer sizes")
    void configureSetsBufferSizes() {
        Infrastructure.configure(new InfrastructureConfiguration()
                .withBufferSizeXs(64)
                .withBufferSizeS(512)
                .withMultiOverflowDefaultBufferSize(1024));
        assertThat(Infrastructure.getBufferSizeXs()).isEqualTo(64);
        assertThat(Infrastructure.getBufferSizeS()).isEqualTo(512);
        assertThat(Infrastructure.getMultiOverflowDefaultBufferSize()).isEqualTo(1024);
    }

    @Test
    @DisplayName("configure() sets dropped exception handler")
    void configureSetsDroppedExceptionHandler() {
        AtomicBoolean called = new AtomicBoolean();
        Infrastructure.configure(new InfrastructureConfiguration()
                .withDroppedExceptionHandler(t -> called.set(true)));
        Infrastructure.handleDroppedException(new RuntimeException("test"));
        assertThat(called).isTrue();
    }

    @Test
    @DisplayName("configure() sets canCallerThreadBeBlocked supplier")
    void configureSetsCanCallerThreadBeBlockedSupplier() {
        Infrastructure.configure(new InfrastructureConfiguration()
                .withCanCallerThreadBeBlockedSupplier(() -> false));
        assertThat(Infrastructure.canCallerThreadBeBlocked()).isFalse();
    }

    @Test
    @DisplayName("configure() replaces previously configured interceptors and callback decorators")
    void configureReplacesInterceptors() {
        List<String> calls = new CopyOnWriteArrayList<>();
        Infrastructure.configure(new InfrastructureConfiguration()
                .withUniInterceptors(List.of(uniInterceptor("uni", 100, calls)))
                .withMultiInterceptors(List.of(multiInterceptor("multi", 100, calls)))
                .withCallbackDecorators(List.of(callbackDecorator("decorator", 100, calls))));
        Infrastructure.configure(new InfrastructureConfiguration());
        Uni.createFrom().item(1);
        Multi.createFrom().item(1);
        Infrastructure.decorate((Runnable) () -> {
        });
        assertThat(calls).isEmpty();
    }

    @Test
    @DisplayName("configure() sorts interceptors and callback decorators by ordinal")
    void configureSortsByOrdinal() {
        List<String> uniCalls = new CopyOnWriteArrayList<>();
        List<String> multiCalls = new CopyOnWriteArrayList<>();
        List<String> decoratorCalls = new CopyOnWriteArrayList<>();
        Infrastructure.configure(new InfrastructureConfiguration()
                .withUniInterceptors(List.of(
                        uniInterceptor("uni-200", 200, uniCalls),
                        uniInterceptor("uni-1", 1, uniCalls)))
                .withMultiInterceptors(List.of(
                        multiInterceptor("multi-200", 200, multiCalls),
                        multiInterceptor("multi-1", 1, multiCalls)))
                .withCallbackDecorators(List.of(
                        callbackDecorator("decorator-200", 200, decoratorCalls),
                        callbackDecorator("decorator-1", 1, decoratorCalls))));
        Uni.createFrom().item(1);
        Multi.createFrom().item(1);
        Infrastructure.decorate((Runnable) () -> {
        });
        assertThat(uniCalls).startsWith("uni-1", "uni-200");
        assertThat(multiCalls).startsWith("multi-1", "multi-200");
        assertThat(decoratorCalls).startsWith("decorator-1", "decorator-200");
    }

    private static UniInterceptor uniInterceptor(String name, int ordinal, List<String> calls) {
        return new UniInterceptor() {
            @Override
            public int ordinal() {
                return ordinal;
            }

            @Override
            public <T> Uni<T> onUniCreation(Uni<T> uni) {
                calls.add(name);
                return uni;
            }
        };
    }

    private static MultiInterceptor multiInterceptor(String name, int ordinal, List<String> calls) {
        return new MultiInterceptor() {
            @Override
            public int ordinal() {
                return ordinal;
            }

            @Override
            public <T> Multi<T> onMultiCreation(Multi<T> multi) {
                calls.add(name);
                return multi;
            }
        };
    }

    private static CallbackDecorator callbackDecorator(String name, int ordinal, List<String> calls) {
        return new CallbackDecorator() {
            @Override
            public int ordinal() {
                return ordinal;
            }

            @Override
            public Runnable decorate(Runnable runnable) {
                calls.add(name);
                return runnable;
            }
        };
    }

    @Test
    @DisplayName("configure() with nothing set bypasses ServiceLoader for every category")
    void configureBypassesServiceLoader() throws Exception {
        IsolatingClassLoader loader = new IsolatingClassLoader(getClass().getClassLoader());
        Thread thread = Thread.currentThread();
        ClassLoader tccl = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try {
            Runnable scenario = (Runnable) loader.loadClass(ConfigureThenUse.class.getName())
                    .getConstructor().newInstance();
            scenario.run();
        } finally {
            thread.setContextClassLoader(tccl);
        }
        assertThat(loader.serviceLookups).isEmpty();
    }

    public static class ConfigureThenUse implements Runnable {
        @Override
        public void run() {
            Infrastructure.configure(new InfrastructureConfiguration());
            Executor executor = Infrastructure.getDefaultExecutor();
            ScheduledExecutorService workerPool = Infrastructure.getDefaultWorkerPool();
            try {
                assertThat(executor).isNotNull();
                assertThat(workerPool).isNotNull();
                assertThat(Uni.createFrom().item(1).onItem().transform(i -> i + 1).await().indefinitely())
                        .isEqualTo(2);
                assertThat(Multi.createFrom().items(1, 2, 3).collect().asList().await().indefinitely())
                        .containsExactly(1, 2, 3);
            } finally {
                ((ExecutorService) executor).shutdownNow();
                workerPool.shutdownNow();
            }
        }
    }

    // Loads io.smallrye.mutiny classes in isolation (fresh Infrastructure static state) and records
    // ServiceLoader lookups for Mutiny SPIs when used as the thread context class loader.
    static class IsolatingClassLoader extends ClassLoader {

        final List<String> serviceLookups = new CopyOnWriteArrayList<>();

        IsolatingClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("io.smallrye.mutiny.")) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                        if (in == null) {
                            throw new ClassNotFoundException(name);
                        }
                        byte[] bytes = in.readAllBytes();
                        loaded = defineClass(name, bytes, 0, bytes.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (name.startsWith("META-INF/services/io.smallrye.mutiny.")) {
                serviceLookups.add(name);
            }
            return super.getResources(name);
        }
    }
}
