package io.smallrye.mutiny.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.Callable;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.smallrye.mutiny.Multi;

/**
 * Mutiny can outlive the applications that use it, for example when it is loaded by the parent class loader of an
 * application that gets restarted.
 */
class StaticExceptionsClassLoaderTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "io.smallrye.mutiny.helpers.Subscriptions",
            "io.smallrye.mutiny.helpers.HalfSerializer",
            "io.smallrye.mutiny.operators.multi.multicast.MultiPublishOp$PublishSubscriber"
    })
    void callerClassLoaderIsCollectedAfterInitializingAClass(String className) throws Exception {
        try (URLClassLoader mutiny = new URLClassLoader(new URL[] { locationOf(Multi.class) }, dependencies())) {
            WeakReference<ClassLoader> application = initializeFromApplication(className, mutiny);

            await().untilAsserted(() -> {
                System.gc();
                assertThat(application.get()).isNull();
            });
        }
    }

    private static WeakReference<ClassLoader> initializeFromApplication(String className, ClassLoader mutiny)
            throws Exception {
        try (URLClassLoader application = new URLClassLoader(new URL[] { locationOf(Application.class) }, mutiny)) {
            Class<?> caller = application.loadClass(Application.class.getName());
            assertThat(caller.getClassLoader()).isSameAs(application);
            Object instance = caller.getConstructor(String.class).newInstance(className);
            Class<?> initialized = (Class<?>) ((Callable<?>) instance).call();
            assertThat(initialized.getClassLoader()).isSameAs(mutiny);
            return new WeakReference<>(application);
        }
    }

    private static URL locationOf(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /**
     * The classes Mutiny depends on, without Mutiny itself.
     */
    private static ClassLoader dependencies() {
        ClassLoader tests = StaticExceptionsClassLoaderTest.class.getClassLoader();
        return new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if (name.startsWith("io.smallrye.mutiny.")) {
                    throw new ClassNotFoundException(name);
                }
                return tests.loadClass(name);
            }
        };
    }

    public static class Application implements Callable<Class<?>> {

        private final String className;

        public Application(String className) {
            this.className = className;
        }

        @Override
        public Class<?> call() throws Exception {
            return Class.forName(className, true, getClass().getClassLoader());
        }
    }
}
