package io.smallrye.mutiny.infrastructure;

import static io.smallrye.mutiny.helpers.ParameterValidation.nonNull;
import static io.smallrye.mutiny.helpers.ParameterValidation.positive;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Configuration for embedding Mutiny in frameworks and bypassing {@link java.util.ServiceLoader}.
 * <p>
 * This is an advanced API, to be used by framework makers.
 * <p>
 * The four required settings — executor, dropped-exception handler, blocking-thread supplier, and operator logger —
 * must be provided at construction time. Optional settings (interceptors, decorators, buffer sizes) can be
 * configured via setters before the object is passed to {@link Infrastructure#bootstrap(BootstrapConfiguration)}.
 * Changes made after that call are ignored.
 * <p>
 * Interceptors and decorators are provided as suppliers of arrays, resolved lazily on first access.
 * The arrays must be sorted by ordinal in ascending order. The supplier is called at most once.
 */
public class BootstrapConfiguration {

    private final ScheduledExecutorService defaultExecutor;
    private final Consumer<Throwable> droppedExceptionHandler;
    private final BooleanSupplier canCallerThreadBeBlockedSupplier;
    private final Infrastructure.OperatorLogger operatorLogger;

    private Supplier<UniInterceptor[]> uniInterceptorSupplier = new Supplier<UniInterceptor[]>() {
        @Override
        public UniInterceptor[] get() {
            return new UniInterceptor[0];
        }
    };
    private Supplier<MultiInterceptor[]> multiInterceptorSupplier = new Supplier<MultiInterceptor[]>() {
        @Override
        public MultiInterceptor[] get() {
            return new MultiInterceptor[0];
        }
    };
    private Supplier<CallbackDecorator[]> callbackDecoratorSupplier = new Supplier<CallbackDecorator[]>() {
        @Override
        public CallbackDecorator[] get() {
            return new CallbackDecorator[0];
        }
    };

    private UnaryOperator<CompletableFuture<?>> completableFutureWrapper;
    private int multiOverflowDefaultBufferSize = Infrastructure.MULTI_OVERFLOW_DEFAULT_BUFFER_SIZE;
    private int bufferSizeXs = Infrastructure.BUFFER_SIZE_XS_DEFAULT;
    private int bufferSizeS = Infrastructure.BUFFER_SIZE_S_DEFAULT;

    /**
     * Creates a new configuration with the four mandatory settings.
     *
     * @param defaultExecutor the default executor for async operations; must not be {@code null}
     * @param droppedExceptionHandler handler for exceptions that cannot be propagated downstream; must not be {@code null}
     * @param canCallerThreadBeBlockedSupplier supplier indicating whether the calling thread may block; must not be
     *        {@code null}
     * @param operatorLogger logger for {@link io.smallrye.mutiny.Multi#log} and {@link io.smallrye.mutiny.Uni#log}
     *        events; must not be {@code null}
     */
    public BootstrapConfiguration(
            ScheduledExecutorService defaultExecutor,
            Consumer<Throwable> droppedExceptionHandler,
            BooleanSupplier canCallerThreadBeBlockedSupplier,
            Infrastructure.OperatorLogger operatorLogger) {
        this.defaultExecutor = nonNull(defaultExecutor, "defaultExecutor");
        this.droppedExceptionHandler = nonNull(droppedExceptionHandler, "droppedExceptionHandler");
        this.canCallerThreadBeBlockedSupplier = nonNull(canCallerThreadBeBlockedSupplier, "canCallerThreadBeBlockedSupplier");
        this.operatorLogger = nonNull(operatorLogger, "operatorLogger");
    }

    public ScheduledExecutorService defaultExecutor() {
        return defaultExecutor;
    }

    public Supplier<UniInterceptor[]> uniInterceptorSupplier() {
        return uniInterceptorSupplier;
    }

    public Supplier<MultiInterceptor[]> multiInterceptorSupplier() {
        return multiInterceptorSupplier;
    }

    public Supplier<CallbackDecorator[]> callbackDecoratorSupplier() {
        return callbackDecoratorSupplier;
    }

    public UnaryOperator<CompletableFuture<?>> completableFutureWrapper() {
        return completableFutureWrapper;
    }

    public Consumer<Throwable> droppedExceptionHandler() {
        return droppedExceptionHandler;
    }

    public BooleanSupplier canCallerThreadBeBlockedSupplier() {
        return canCallerThreadBeBlockedSupplier;
    }

    public Infrastructure.OperatorLogger operatorLogger() {
        return operatorLogger;
    }

    public int multiOverflowDefaultBufferSize() {
        return multiOverflowDefaultBufferSize;
    }

    public int bufferSizeXs() {
        return bufferSizeXs;
    }

    public int bufferSizeS() {
        return bufferSizeS;
    }

    /**
     * Sets a supplier for {@link UniInterceptor} instances, resolved lazily on first access.
     * The returned array must be sorted by {@link UniInterceptor#ordinal()} in ascending order
     * and is used directly (not copied). The supplier is called at most once.
     *
     * @param uniInterceptorSupplier the supplier; must not be {@code null}
     * @return this configuration
     */
    public BootstrapConfiguration setUniInterceptorSupplier(Supplier<UniInterceptor[]> uniInterceptorSupplier) {
        this.uniInterceptorSupplier = nonNull(uniInterceptorSupplier, "uniInterceptorSupplier");
        return this;
    }

    /**
     * Sets a supplier for {@link MultiInterceptor} instances, resolved lazily on first access.
     * The returned array must be sorted by {@link MultiInterceptor#ordinal()} in ascending order
     * and is used directly (not copied). The supplier is called at most once.
     *
     * @param multiInterceptorSupplier the supplier; must not be {@code null}
     * @return this configuration
     */
    public BootstrapConfiguration setMultiInterceptorSupplier(Supplier<MultiInterceptor[]> multiInterceptorSupplier) {
        this.multiInterceptorSupplier = nonNull(multiInterceptorSupplier, "multiInterceptorSupplier");
        return this;
    }

    /**
     * Sets a supplier for {@link CallbackDecorator} instances, resolved lazily on first access.
     * The returned array must be sorted by {@link CallbackDecorator#ordinal()} in ascending order
     * and is used directly (not copied). The supplier is called at most once.
     *
     * @param callbackDecoratorSupplier the supplier; must not be {@code null}
     * @return this configuration
     */
    public BootstrapConfiguration setCallbackDecoratorSupplier(Supplier<CallbackDecorator[]> callbackDecoratorSupplier) {
        this.callbackDecoratorSupplier = nonNull(callbackDecoratorSupplier, "callbackDecoratorSupplier");
        return this;
    }

    /**
     * Sets the optional wrapper applied to every {@link java.util.concurrent.CompletableFuture}.
     * Pass {@code null} to disable wrapping.
     *
     * @param completableFutureWrapper the wrapper, or {@code null}
     * @return this configuration
     */
    public BootstrapConfiguration setCompletableFutureWrapper(
            UnaryOperator<CompletableFuture<?>> completableFutureWrapper) {
        this.completableFutureWrapper = completableFutureWrapper;
        return this;
    }

    /**
     * Overrides the default buffer size for {@link io.smallrye.mutiny.groups.MultiOverflowStrategy#buffer()};
     * must be strictly positive.
     *
     * @param multiOverflowDefaultBufferSize the buffer size
     * @return this configuration
     */
    public BootstrapConfiguration setMultiOverflowDefaultBufferSize(int multiOverflowDefaultBufferSize) {
        this.multiOverflowDefaultBufferSize = positive(multiOverflowDefaultBufferSize, "multiOverflowDefaultBufferSize");
        return this;
    }

    /**
     * Overrides the small internal buffer size; must be strictly positive.
     *
     * @param bufferSizeXs the buffer size
     * @return this configuration
     */
    public BootstrapConfiguration setBufferSizeXs(int bufferSizeXs) {
        this.bufferSizeXs = positive(bufferSizeXs, "bufferSizeXs");
        return this;
    }

    /**
     * Overrides the larger internal buffer size; must be strictly positive.
     *
     * @param bufferSizeS the buffer size
     * @return this configuration
     */
    public BootstrapConfiguration setBufferSizeS(int bufferSizeS) {
        this.bufferSizeS = positive(bufferSizeS, "bufferSizeS");
        return this;
    }
}
