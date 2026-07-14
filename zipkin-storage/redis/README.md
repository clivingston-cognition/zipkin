# zipkin-storage-redis

This is a `StorageComponent` implementation that persists spans in [Redis](https://redis.io).

Spans are JSON-encoded (Zipkin v2 format) and stored in per-trace lists. Sorted-set and set indexes
are maintained to support time-ranged search, service and span name lookup, dependency-link
aggregation, and autocomplete tags. See `RedisSchema` for the full key layout.

## Usage

```java
StorageComponent storage = RedisStorage.newBuilder()
    .host("localhost")
    .port(6379)
    .build();
```

You can alternatively supply a pre-configured `redis.clients.jedis.JedisPool` via
`RedisStorage.Builder.pool(JedisPool)`, in which case Zipkin does not own the pool's lifecycle.

### Options

* `host` / `port` - the Redis endpoint. Defaults to `localhost:6379`.
* `pool` - an externally managed `JedisPool`. Overrides `host`/`port`.
* `strictTraceId` - when false, trace lookup considers only the lower 64-bits of a trace ID.
* `searchEnabled` - when false, disables indexing so only trace retrieval by ID is supported.
* `autocompleteKeys` - span tag keys whose values are indexed for UI autocomplete.
* `dataTtl` - time-to-live in seconds applied to stored spans and indexes. `0` (default) retains
  data until explicitly removed.

## Testing

Unit tests do not require a running Redis. Integration tests are tagged `docker` and use
[Testcontainers](https://www.testcontainers.org) to start a `redis:7-alpine` container:

```bash
./mvnw -q -pl zipkin-storage/redis -am install
```
