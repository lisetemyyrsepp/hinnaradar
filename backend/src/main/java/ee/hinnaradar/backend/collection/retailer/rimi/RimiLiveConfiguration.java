package ee.hinnaradar.backend.collection.retailer.rimi;

import ee.hinnaradar.backend.collection.http.CollectionHttpClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.net.URI;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "hinnaradar.collection.rimi", name = "enabled", havingValue = "true")
public class RimiLiveConfiguration {
    @Bean
    RimiLiveCollector rimiLiveCollector(CollectionHttpClient http) {
        return new RimiLiveCollector(new RimiHttpCatalogueSource(http,
                new RimiHtmlCatalogueParser(), 1, 20), URI.create(
                "https://www.rimi.ee/epood/ee/tooted/piimatooted-munad-juust/piimad/piim/c/SH-11-8-37"));
    }
}
