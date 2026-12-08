---
tags:
- guide
- advanced
---

# How can I integrate Mutiny with my framework?

Sometimes, Mutiny needs to execute tasks on other threads, such as monitoring time or delaying actions.
Most operators relying on such capacity let you pass either a `ScheduledExecutorService` or an `ExecutorService`.

By default, Mutiny uses the a _cached_ thread pool as default executor, that creates new threads as needed, but reuse previously constructed threads when they are available.
A `ScheduledExecutorService` is also created but delegates the execution of the delayed/scheduled tasks to the default executor.

In the case you want to integrate Mutiny with a thread pool managed by a platform, you can configure it using `Infrastructure.setDefaultExecutor()` method:

```java linenums="1"
{{ insert('java/guides/infrastructure/InfrastructureTest.java', 'infra') }}
```

You can configure the default executor using the `Infrastructure.setDefaultExecutor` method:

```java linenums="1"
{{ insert('java/guides/infrastructure/InfrastructureTest.java', 'set-infra') }}
```

!!! tip
    
    If you are using Quarkus, the default executor is already configured to use the Quarkus worker thread pool.
    Logging is also configured correctly.

## Bootstrapping the full infrastructure (ServiceLoader bypass)

Frameworks that control application startup and want to avoid `ServiceLoader` entirely can configure all Mutiny infrastructure settings in one atomic call using `Infrastructure.bootstrap()`.

This is an **advanced API** intended for framework makers. It replaces all individual `setX()` calls and skips any `ServiceLoader`-based discovery of interceptors and decorators.

```java linenums="1"
{{ insert('java/guides/infrastructure/InfrastructureTest.java', 'bootstrap') }}
```

The `BootstrapConfiguration` constructor requires the four mandatory settings:

- **`defaultExecutor`** — the `ScheduledExecutorService` for all async operations
- **`droppedExceptionHandler`** — handler for exceptions that cannot propagate downstream
- **`canCallerThreadBeBlockedSupplier`** — whether the calling thread may block, used by operators that await
- **`operatorLogger`** — logger for `Uni#log` and `Multi#log` events

Optional settings are configured via setters:

- **`setUniInterceptorSupplier` / `setMultiInterceptorSupplier` / `setCallbackDecoratorSupplier`** — suppliers of interceptor and decorator arrays, resolved lazily on first access instead of using `ServiceLoader`. The returned arrays must be sorted by ordinal in ascending order. Each supplier is called at most once.
- **`setCompletableFutureWrapper`** — optional wrapper applied to every `CompletableFuture`
- **`setMultiOverflowDefaultBufferSize` / `setBufferSizeXs` / `setBufferSizeS`** — internal buffer tuning

!!! warning

    `Infrastructure.bootstrap()` must be called once, early in the application lifecycle, before any Mutiny pipeline is constructed.
    Calling it after pipelines are in use leads to undefined behavior.
