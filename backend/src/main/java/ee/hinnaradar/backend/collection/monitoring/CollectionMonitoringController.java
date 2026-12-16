package ee.hinnaradar.backend.collection.monitoring;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/monitoring/retailers")
@ConditionalOnProperty(prefix="hinnaradar.collection.monitoring", name="enabled", havingValue="true")
public class CollectionMonitoringController {
    private final CollectionHealthService health;
    public CollectionMonitoringController(CollectionHealthService health) { this.health = health; }
    @GetMapping
    public List<CollectionHealthService.Health> all() { return health.all(); }
    @GetMapping("/{code}")
    public ResponseEntity<CollectionHealthService.Health> byCode(@PathVariable String code) {
        return ResponseEntity.of(health.byCode(code));
    }
}
