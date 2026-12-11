package ee.hinnaradar.backend.collection.http;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CollectionHttpProperties.class)
public class CollectionHttpConfiguration {

    @Bean(destroyMethod = "close")
    public HttpClient collectionJavaHttpClient(
            CollectionHttpProperties properties) {

        return HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }
}
