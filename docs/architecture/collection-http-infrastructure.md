# Collection HTTP infrastructure

## 1. Purpose

HinnaRadar provides shared HTTP infrastructure for future retailer
collectors.

The infrastructure centralizes request execution, rate limiting,
retry handling, response limits and networking configuration.

No real retailer integrations are introduced by this component.

## 2. Architecture

Production components reside in:

`ee.hinnaradar.backend.collection.http`

| Component | Responsibility |
|---|---|
| CollectionHttpProperties | Validated configuration |
| CollectionHttpConfiguration | Shared Java HTTP transport |
| CollectionHttpRequest | Immutable GET request |
| CollectionHttpResponse | Immutable response data |
| CollectionHttpException | Structured failure information |
| CollectionHttpClient | HTTP execution orchestration |
| RetailerRateLimiter | Per-retailer spacing and cooldowns |
| HttpRetryPolicy | Retry classification and backoff |
| RetryAfterParser | Server-directed retry delay parsing |
| BoundedBodySubscriber | Response size enforcement |

The implementation uses the Java 21 HTTP client without additional
networking dependencies.

## 3. Configuration

All settings use the prefix:

`hinnaradar.collection.http`

| Property | Default |
|---|---|
| connect-timeout | 10s |
| request-timeout | 30s |
| overall-timeout | 5m |
| max-attempts | 3 |
| min-request-interval | 2s |
| initial-backoff | 1s |
| max-backoff | 30s |
| max-retry-after | 120s |
| max-redirects | 3 |
| max-response-bytes | 10485760 |
| user-agent | HinnaRadar/0.1 |

Configuration is validated during application startup.

Retailer-specific request spacing can be configured independently:

```properties
hinnaradar.collection.http.retailer-intervals.rimi=5s
```

The example is illustrative and does not establish an approved
request rate for Rimi.

All defaults are provisional. Retailer-specific feasibility
assessments must establish appropriate access conditions and
request limits before enabling collection.

## 4. Collector usage

Inject CollectionHttpClient into a retailer collector.

```java
CollectionHttpResponse response = httpClient.get(
        CollectionHttpRequest.get(context, catalogueUri));

String content = response.bodyAsString();
```

The collector must select an authorized endpoint.

The HTTP infrastructure does not parse retailer-specific data.

The client supports GET requests only.

## 5. Transaction boundaries

Network requests must execute outside active database transactions.

CollectionHttpClient rejects calls made inside active transactions.

Collection ownership renewal continues through the independent
collection heartbeat infrastructure.

Data ingestion remains a separate transactional operation.

## 6. Rate limiting

Each retailer code has independent in-memory rate-limiting state.

The rate limiter uses monotonic time and thread-safe locking.

Every explicit HTTP exchange, including retries and redirects,
must obtain a rate-limiting permit.

A retailer-wide cooldown can delay subsequent requests.

Existing cooldowns are not shortened by shorter cooldown requests.

Rate limiting controls permit issuance rather than exact
on-the-wire packet transmission timing.

## 7. Retry policy

Retryable HTTP statuses:

- 408
- 429
- 500
- 502
- 503
- 504

Selected transient connection, socket and timeout failures
are also retryable.

Permanent HTTP failures and TLS failures are not retried.

Maximum attempts include the initial attempt.

Exponential backoff uses equal jitter between 50 and 100 percent
of the capped exponential delay.

Every retry remains subject to rate limiting and the overall
request deadline.

## 8. Retry-After handling

Retry-After supports numeric seconds and RFC 1123 HTTP dates.

Past dates are interpreted as zero delay.

Invalid values fall back to normal retry handling.

HTTP 429 and 503 responses publish retailer-wide cooldowns.

Cooldowns are published even when the current request has no
remaining retry attempts.

If a valid Retry-After exceeds the configured accepted delay,
the request fails instead of retrying prematurely.

Extremely large values are saturated at the implementation's
supported maximum cooldown of 3650 days.

## 9. Redirect handling

Automatic transport redirects are disabled.

The collection client follows supported redirect responses
explicitly, within the configured redirect limit.

Redirect destinations must retain the original scheme,
hostname and effective port.

Cross-origin redirects are rejected.

Future integrations requiring additional origins must introduce
an explicitly reviewed destination policy.

## 10. Response protection

Response bodies are limited during consumption.

Both declared Content-Length and streamed body size are checked.

Oversized responses are rejected without application-level retries.

The request timeout covers the awaited response body as well
as response headers.

The overall deadline includes explicit HTTP exchanges, redirects,
rate limiting and retry delays.

The response body is defensively copied.

UTF-8 is the default string conversion charset. Collectors must
explicitly select another charset when necessary.

## 11. Failure handling

CollectionHttpException provides a structured failure reason,
optional HTTP status and application-level attempt count.

Interrupted requests and waits propagate InterruptedException
and preserve the thread interruption flag.

Pending transport operations are cancelled on timeout or
interruption where possible.

Operational logs identify retailer codes, attempts and HTTP
statuses without deliberately logging response bodies or full URLs.

## 12. Responsible data collection

Retailer feasibility assessment must precede real collection.

Review applicable terms, access restrictions, robots directives,
available official interfaces and appropriate request frequency.

Do not bypass authentication, access restrictions, CAPTCHA,
rate limits or other protective measures.

Retailer catalogue inclusion does not establish permission
to collect data.

## 13. Testing

Unit tests validate configuration, request models, retry policy,
Retry-After parsing and rate-limiting behavior.

Local HTTP integration tests use an ephemeral loopback HTTP
server and do not contact external retailer websites.

Spring configuration tests validate property binding and
startup rejection of invalid configuration.

## 14. Current limitations

- Rate limiting is local to one application instance.
- Cooldowns are not persisted across application restarts.
- Permit timing is not a guarantee of exact wire-level spacing.
- Internal Java HTTP transport retries may not be individually
  visible to the application rate limiter.
- Initial URLs must be selected by trusted collectors.
- URI syntax and same-origin redirect checks do not constitute
  comprehensive SSRF protection.
- This client must not be exposed as an arbitrary URL proxy.
- Transport cancellation is best-effort.
- Heartbeat failures do not proactively cancel pending requests.
- Response size limits do not bound total JVM memory consumption.
- No production-scale throughput or outage validation exists.
- Real retailer integrations and scheduling remain future work.

## 15. Final validation scope

Additional integration tests cover interruption during retry
backoff, rate limiting of redirect exchanges and overall
deadline exhaustion during response-body consumption.

The individual request deadline is checked again after the
complete response becomes available.

The HTTP infrastructure introduces no database migrations,
persistence entity changes or additional external dependencies.

Real retailer access conditions and production networking
behavior remain subject to future feasibility assessment.
