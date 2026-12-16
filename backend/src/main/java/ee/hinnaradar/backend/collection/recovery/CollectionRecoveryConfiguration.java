package ee.hinnaradar.backend.collection.recovery;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "hinnaradar.collection.recovery", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CollectionRecoveryConfiguration {
    private static final Logger log = LoggerFactory.getLogger(CollectionRecoveryConfiguration.class);
    private final CollectionRecoveryService recovery;

    public CollectionRecoveryConfiguration(CollectionRecoveryService recovery) {
        this.recovery = recovery;
    }

    @Scheduled(fixedDelayString = "${hinnaradar.collection.recovery.interval-ms:60000}",
               initialDelayString = "${hinnaradar.collection.recovery.initial-delay-ms:30000}",
               scheduler = "collectionRecoveryScheduler")
    public void recover() {
        try {
            var result = recovery.recoverExpiredRuns();
            if (result.attempted() > 0) log.info("Recovery cycle: {}", result);
        } catch (RuntimeException e) {
            log.warn("Recovery cycle failed: errorType={}", e.getClass().getSimpleName());
        }
    }

    @org.springframework.context.annotation.Bean(defaultCandidate = false)
    public org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler collectionRecoveryScheduler() {
        var scheduler = new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("collection-recovery-");
        return scheduler;
    }
}