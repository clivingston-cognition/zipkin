/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import zipkin2.Call;
import zipkin2.CheckResult;
import zipkin2.storage.AutocompleteTags;
import zipkin2.storage.ServiceAndSpanNames;
import zipkin2.storage.SpanConsumer;
import zipkin2.storage.SpanStore;
import zipkin2.storage.StorageComponent;
import zipkin2.storage.Traces;

/**
 * A {@link StorageComponent} that persists spans in <a href="https://redis.io">Redis</a>.
 *
 * <p>Spans are JSON-encoded and stored in per-trace lists, with sorted-set and set indexes
 * maintained for time-ranged search, service and span names, and autocomplete tags. See {@link
 * RedisSchema} for the key layout.
 *
 * <p>This component does not own the lifecycle of an externally supplied {@link JedisPool}. When
 * configured via {@link Builder#host(String)}/{@link Builder#port(int)}, the pool it creates is
 * closed by {@link #close()}.
 */
public final class RedisStorage extends StorageComponent {
  public static Builder newBuilder() {
    return new Builder();
  }

  public static final class Builder extends StorageComponent.Builder {
    boolean strictTraceId = true, searchEnabled = true;
    List<String> autocompleteKeys = new ArrayList<>();
    String host = "localhost";
    int port = 6379;
    int dataTtl = 0;
    JedisPool pool;

    @Override public Builder strictTraceId(boolean strictTraceId) {
      this.strictTraceId = strictTraceId;
      return this;
    }

    @Override public Builder searchEnabled(boolean searchEnabled) {
      this.searchEnabled = searchEnabled;
      return this;
    }

    @Override public Builder autocompleteKeys(List<String> keys) {
      if (keys == null) throw new NullPointerException("keys == null");
      this.autocompleteKeys = keys;
      return this;
    }

    /** The Redis host to connect to. Defaults to {@code localhost}. Ignored when {@link
     * #pool(JedisPool)} is set. */
    public Builder host(String host) {
      if (host == null) throw new NullPointerException("host == null");
      this.host = host;
      return this;
    }

    /** The Redis port to connect to. Defaults to {@code 6379}. Ignored when {@link
     * #pool(JedisPool)} is set. */
    public Builder port(int port) {
      this.port = port;
      return this;
    }

    /**
     * Time-to-live in seconds applied to stored spans and indexes. When {@code 0} (the default),
     * data is retained until explicitly removed.
     */
    public Builder dataTtl(int dataTtl) {
      if (dataTtl < 0) throw new IllegalArgumentException("dataTtl < 0");
      this.dataTtl = dataTtl;
      return this;
    }

    /** An externally-managed connection pool. When set, its lifecycle is not owned by storage. */
    public Builder pool(JedisPool pool) {
      if (pool == null) throw new NullPointerException("pool == null");
      this.pool = pool;
      return this;
    }

    @Override public RedisStorage build() {
      return new RedisStorage(this);
    }

    Builder() {
    }
  }

  final boolean strictTraceId, searchEnabled;
  final List<String> autocompleteKeys;
  final int dataTtl;
  final JedisPool pool;
  final boolean closePool;
  final String description;

  RedisStorage(Builder builder) {
    this.strictTraceId = builder.strictTraceId;
    this.searchEnabled = builder.searchEnabled;
    this.autocompleteKeys = Collections.unmodifiableList(new ArrayList<>(builder.autocompleteKeys));
    this.dataTtl = builder.dataTtl;
    if (builder.pool != null) {
      this.pool = builder.pool;
      this.closePool = false;
      this.description = "pool=" + builder.pool;
    } else {
      this.pool = new JedisPool(builder.host, builder.port);
      this.closePool = true;
      this.description = builder.host + ":" + builder.port;
    }
  }

  JedisPool pool() {
    return pool;
  }

  @Override public SpanStore spanStore() {
    return new RedisSpanStore(this);
  }

  @Override public Traces traces() {
    return new RedisSpanStore(this);
  }

  @Override public ServiceAndSpanNames serviceAndSpanNames() {
    return new RedisSpanStore(this);
  }

  @Override public AutocompleteTags autocompleteTags() {
    return new RedisAutocompleteTags(this);
  }

  @Override public SpanConsumer spanConsumer() {
    return new RedisSpanConsumer(this);
  }

  @Override public CheckResult check() {
    try (Jedis jedis = pool.getResource()) {
      jedis.ping();
    } catch (Throwable e) {
      Call.propagateIfFatal(e);
      return CheckResult.failed(e);
    }
    return CheckResult.OK;
  }

  @Override public void close() {
    if (closePool) pool.close();
  }

  @Override public String toString() {
    return "RedisStorage{" + description + "}";
  }
}
