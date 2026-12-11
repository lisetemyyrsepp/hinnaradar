package ee.hinnaradar.backend.collection.http;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.http.HttpClient;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CollectionHttpConfigurationTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            CollectionHttpConfiguration.class,
                            RetailerRateLimiter.class,
                            HttpRetryPolicy.class,
                            CollectionHttpClient.class);

    @Test
    void defaultConfigurationCreatesInfrastructure() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());

            CollectionHttpProperties properties =
                    context.getBean(CollectionHttpProperties.class);

            assertEquals(3, properties.maxAttempts());

            assertEquals(
                    Duration.ofSeconds(10),
                    properties.connectTimeout());

            assertEquals(
                    Duration.ofSeconds(30),
                    properties.requestTimeout());

            assertEquals(
                    Duration.ofMinutes(5),
                    properties.overallTimeout());

            HttpClient transport = context.getBean(
                    "collectionJavaHttpClient",
                    HttpClient.class);

            assertEquals(
                    HttpClient.Redirect.NEVER,
                    transport.followRedirects());

            assertNotNull(
                    context.getBean(CollectionHttpClient.class));
        });
    }

    @Test
    void configurationOverridesAreBound() {
        runner.withPropertyValues(
                "hinnaradar.collection.http.max-attempts=4",
                "hinnaradar.collection.http.min-request-interval=3s",
                "hinnaradar.collection.http.retailer-intervals.rimi=5s"
        ).run(context -> {
            assertNull(context.getStartupFailure());

            CollectionHttpProperties properties =
                    context.getBean(CollectionHttpProperties.class);

            assertEquals(4, properties.maxAttempts());

            assertEquals(
                    Duration.ofSeconds(5),
                    properties.intervalFor("rimi"));

            assertEquals(
                    Duration.ofSeconds(3),
                    properties.intervalFor("selver"));
        });
    }

    @Test
    void invalidAttemptsPreventStartup() {
        runner.withPropertyValues(
                "hinnaradar.collection.http.max-attempts=0"
        ).run(context ->
                assertNotNull(context.getStartupFailure()));
    }

    @Test
    void invalidTimeoutsPreventStartup() {
        runner.withPropertyValues(
                "hinnaradar.collection.http.connect-timeout=60s",
                "hinnaradar.collection.http.request-timeout=10s"
        ).run(context ->
                assertNotNull(context.getStartupFailure()));
    }

    @Test
    void invalidRetailerIntervalPreventsStartup() {
        runner.withPropertyValues(
                "hinnaradar.collection.http.retailer-intervals.rimi=0s"
        ).run(context ->
                assertNotNull(context.getStartupFailure()));
    }
}
