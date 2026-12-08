package guides.infrastructure;

import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.BootstrapConfiguration;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import io.smallrye.mutiny.infrastructure.MutinyScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

public class InfrastructureTest {

    @Test
    public void test() {
        // <infra>
        Uni<Integer> uni1 = Uni.createFrom().item(1)
                .emitOn(Infrastructure.getDefaultExecutor());

        Uni<Integer> uni2 = Uni.createFrom().item(2)
                .onItem().delayIt()
                    .onExecutor(Infrastructure.getDefaultWorkerPool())
                    .by(Duration.ofMillis(10));
        // </infra>

        assertThat(uni1.await().indefinitely()).isEqualTo(1);
        assertThat(uni2.await().indefinitely()).isEqualTo(2);


        Executor executor = Runnable::run;
        // <set-infra>
        Infrastructure.setDefaultExecutor(executor);
        // </set-infra>

        assertThat(Infrastructure.getDefaultExecutor()).isEqualTo(executor);
        assertThat(Infrastructure.getDefaultWorkerPool()).isInstanceOf(MutinyScheduler.class);
    }

    @Test
    public void bootstrap() {
        // <bootstrap>
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);
        Logger droppedLogger = LoggerFactory.getLogger("mutiny.dropped");

        Consumer<Throwable> droppedHandler = err -> droppedLogger.error("Dropped exception", err);
        BooleanSupplier notOnEventLoop = () -> !Thread.currentThread().getName().startsWith("vert.x-eventloop-thread-");
        Infrastructure.OperatorLogger operatorLogger = (id, event, value, failure) -> {
            Logger logger = LoggerFactory.getLogger(id);
            if (failure != null) {
                logger.info("{} failure: {}", event, failure.getMessage());
            } else {
                logger.info("{} value: {}", event, value);
            }
        };

        Infrastructure.bootstrap(new BootstrapConfiguration(scheduler, droppedHandler, notOnEventLoop, operatorLogger));
        // </bootstrap>

        assertThat(Infrastructure.getDefaultWorkerPool()).isSameAs(scheduler);
        Infrastructure.reload();
    }
}
