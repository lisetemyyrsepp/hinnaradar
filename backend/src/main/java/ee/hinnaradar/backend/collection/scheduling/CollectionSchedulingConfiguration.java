package ee.hinnaradar.backend.collection.scheduling;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "hinnaradar.collection.scheduling", name = "enabled", havingValue = "true")
public class CollectionSchedulingConfiguration {
    @Bean
    CollectionSchedulingJob collectionSchedulingJob(CollectionSchedulingService service) {
        return new CollectionSchedulingJob(service);
    }

    public static final class CollectionSchedulingJob {
        private final CollectionSchedulingService service;
        CollectionSchedulingJob(CollectionSchedulingService service) { this.service = service; }
        @Scheduled(fixedDelayString = "${hinnaradar.collection.scheduling.poll-interval-ms:60000}",
                   initialDelayString = "${hinnaradar.collection.scheduling.initial-delay-ms:30000}")
        public void tick() { service.runDueCollections(); }
    }
}
