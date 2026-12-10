# Retailer configuration

## 1. Purpose

HinnaRadar maintains a persistent retailer catalogue in PostgreSQL.

Retailer configuration determines retailer identity, visibility,
collection eligibility and the intended collection interval.

The initial catalogue is introduced by Flyway migration
`V6__seed_initial_retailers.sql`.

## 2. Initial retailer catalogue

| Retailer | Stable code | Website |
|---|---|---|
| Rimi | `rimi` | https://www.rimi.ee |
| Selver | `selver` | https://www.selver.ee |
| Prisma | `prisma` | https://www.prismamarket.ee |
| Maxima | `maxima` | https://www.maxima.ee |
| Coop | `coop` | https://www.coop.ee |
| Lidl | `lidl` | https://www.lidl.ee |

These retailers are integration candidates.

Catalogue inclusion does not imply that automated collection is
implemented, permitted or technically feasible.

Website URLs identify retailer websites rather than validated
collection endpoints.

The relationship between Maxima and Barbora must be evaluated
during retailer-specific feasibility assessment.

## 3. Configuration fields

| Field | Purpose | Initial value |
|---|---|---|
| `name` | Display name | Retailer-specific |
| `code` | Stable internal identifier | Retailer-specific |
| `website_url` | Retailer website | Retailer-specific |
| `active` | Retailer participation flag | `true` |
| `collection_enabled` | Collection eligibility | `false` |
| `collection_interval_minutes` | Intended collection interval | `60` |

Retailer codes are lowercase and case-sensitive.

A collector must register the exact corresponding retailer code.

Existing retailer codes should not be renamed or reused because
they represent stable integration identities.

## 4. Configuration ownership

PostgreSQL is the source of truth for retailer configuration.

Flyway creates the initial records once.

No application startup initializer resets retailer configuration.

Existing records are preserved when the initial migration encounters
a matching retailer code.

Subsequent catalogue additions should use new versioned migrations.

Applied Flyway migrations must not be modified.

## 5. Collection eligibility

A retailer is eligible for collection ownership only when:

- The retailer exists.
- The retailer is active.
- Collection is enabled.

Execution additionally requires a registered collector for the
retailer's exact code.

The collection interval does not independently trigger execution.
Automatic scheduling is implemented separately.

## 6. Inspecting configuration

From the repository root:

```powershell
docker compose exec -T postgres psql -U hinnaradar -d hinnaradar
```

Inspect retailer configuration:

```sql
SELECT
    id,
    name,
    code,
    website_url,
    active,
    collection_enabled,
    collection_interval_minutes
FROM retailers
ORDER BY code;
```

## 7. Enabling collection

Before enabling a retailer:

1. Complete retailer feasibility assessment.
2. Validate permitted data access and applicable restrictions.
3. Implement and register the retailer collector.
4. Validate product extraction and price interpretation.
5. Configure appropriate request limits and timeouts.
6. Pass automated integration tests.
7. Validate controlled collection execution.

After these prerequisites are satisfied, an authorized operator
may enable collection using the following example:

```sql
UPDATE retailers
SET collection_enabled = TRUE,
    updated_at = clock_timestamp()
WHERE code = 'rimi'
  AND active = TRUE;
```

This example must not be executed before the retailer integration
has been validated.

Enabling collection does not itself start a collection run.

## 8. Disabling collection

```sql
UPDATE retailers
SET collection_enabled = FALSE,
    updated_at = clock_timestamp()
WHERE code = 'rimi';
```

Disabling collection prevents subsequent ownership acquisition.

It does not guarantee immediate cancellation of an existing
collection run or blocked network request.

## 9. Changing collection intervals

```sql
UPDATE retailers
SET collection_interval_minutes = 120,
    updated_at = clock_timestamp()
WHERE code = 'rimi';
```

Intervals must be positive integers.

Actual collection frequency depends on the future scheduler,
retailer-specific restrictions and operational configuration.

## 10. Deactivating retailers

```sql
UPDATE retailers
SET active = FALSE,
    collection_enabled = FALSE,
    updated_at = clock_timestamp()
WHERE code = 'rimi';
```

Deactivation preserves retailer identity and historical records.

Retailers with historical collection data should not be deleted.

## 11. Current limitations

- No real retailer collectors are introduced by this migration.
- Automated collection remains disabled for all initial retailers.
- Retailer websites are not validated collection endpoints.
- Automatic scheduling is not implemented.
- Retailer administration APIs and interfaces are future work.
- Immediate cancellation of active collection runs is not guaranteed.
