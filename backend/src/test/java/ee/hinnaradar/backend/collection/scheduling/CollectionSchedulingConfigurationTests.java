package ee.hinnaradar.backend.collection.scheduling;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CollectionSchedulingConfigurationTests {
    private final CollectionSchedulingService service = mock(CollectionSchedulingService.class);
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withBean(CollectionSchedulingService.class, () -> service)
        .withUserConfiguration(CollectionSchedulingConfiguration.class);

    @Test void disabledByDefault() {
        runner.run(ctx -> {
            assertThat(ctx).doesNotHaveBean(CollectionSchedulingConfiguration.CollectionSchedulingJob.class);
            verifyNoInteractions(service);
        });
    }
    @Test void explicitlyDisabled() {
        runner.withPropertyValues("hinnaradar.collection.scheduling.enabled=false").run(ctx ->
            assertThat(ctx).doesNotHaveBean(CollectionSchedulingConfiguration.CollectionSchedulingJob.class));
    }
    @Test void enabledJobDelegates() {
        runner.withPropertyValues("hinnaradar.collection.scheduling.enabled=true",
            "hinnaradar.collection.scheduling.initial-delay-ms=3600000").run(ctx -> {
            assertThat(ctx).hasSingleBean(CollectionSchedulingConfiguration.CollectionSchedulingJob.class);
            ctx.getBean(CollectionSchedulingConfiguration.CollectionSchedulingJob.class).tick();
            verify(service).runDueCollections();
        });
    }
}
