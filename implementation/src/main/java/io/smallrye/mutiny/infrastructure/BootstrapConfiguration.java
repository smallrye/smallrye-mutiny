package io.smallrye.mutiny.infrastructure;

import static io.smallrye.mutiny.helpers.ParameterValidation.nonNull;
import static io.smallrye.mutiny.helpers.ParameterValidation.positive;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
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
 */
public class BootstrapConfiguration {

    private final ScheduledExecutorService defaultExecutor;
    private final Consumer<Throwable> droppedExceptionHandler;
    private final BooleanSupplier canCallerThreadBeBlockedSupplier;
    private final Infrastructure.OperatorLogger operatorLogger;

    private List<UniInterceptor> uniInterceptors = List.of();
    private List<MultiInterceptor> multiInterceptors = List.of();
    private List<CallbackDecorator> callbackDecorators = List.of();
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

    public List<UniInterceptor> uniInterceptors() {
        return uniInterceptors;
    }

    public List<MultiInterceptor> multiInterceptors() {
        return multiInterceptors;
    }

    public List<CallbackDecorator> callbackDecorators() {
        return callbackDecorators;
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
     * Sets the {@link UniInterceptor} instances; must not be {@code null}.
     *
     * @param uniInterceptors the interceptors to install
     * @return this configuration
     */
    public BootstrapConfiguration setUniInterceptors(List<UniInterceptor> uniInterceptors) {
        this.uniInterceptors = nonNull(uniInterceptors, "uniInterceptors");
        return this;
    }

    /**
     * Sets the {@link MultiInterceptor} instances; must not be {@code null}.
     *
     * @param multiInterceptors the interceptors to install
     * @return this configuration
     */
    public BootstrapConfiguration setMultiInterceptors(List<MultiInterceptor> multiInterceptors) {
        this.multiInterceptors = nonNull(multiInterceptors, "multiInterceptors");
        return this;
    }

    /**
     * Sets the {@link CallbackDecorator} instances; must not be {@code null}.
     *
     * @param callbackDecorators the decorators to install
     * @return this configuration
     */
    public BootstrapConfiguration setCallbackDecorators(List<CallbackDecorator> callbackDecorators) {
        this.callbackDecorators = nonNull(callbackDecorators, "callbackDecorators");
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
