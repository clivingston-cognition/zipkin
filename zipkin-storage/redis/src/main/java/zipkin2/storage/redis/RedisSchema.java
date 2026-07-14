/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

/**
 * Centralizes the Redis key layout used by {@link RedisStorage}.
 *
 * <p>Keys are namespaced under {@code zipkin:} so a Zipkin instance can share a Redis database with
 * other applications without colliding.
 *
 * <ul>
 *   <li>{@code zipkin:trace:<lowTraceId>} &rarr; a list of JSON-encoded spans belonging to a trace,
 *       keyed by the lower 64-bits of the trace ID (matching Zipkin's grouping semantics).</li>
 *   <li>{@code zipkin:traces_by_ts} &rarr; a sorted set of {@code lowTraceId} scored by span
 *       timestamp (epoch millis), used for time-ranged queries.</li>
 *   <li>{@code zipkin:service_traces:<service>} &rarr; a sorted set of {@code lowTraceId} scored by
 *       timestamp, used when a query constrains by service name.</li>
 *   <li>{@code zipkin:service_names} &rarr; a set of local service names.</li>
 *   <li>{@code zipkin:span_names:<service>} &rarr; a set of span names seen for a service.</li>
 *   <li>{@code zipkin:remote_service_names:<service>} &rarr; a set of remote service names.</li>
 *   <li>{@code zipkin:autocomplete:<key>} &rarr; a set of values seen for an autocomplete tag.</li>
 * </ul>
 */
final class RedisSchema {
  static final String PREFIX = "zipkin:";
  static final String TRACES_BY_TIMESTAMP = PREFIX + "traces_by_ts";
  static final String SERVICE_NAMES = PREFIX + "service_names";

  static String traceKey(String lowTraceId) {
    return PREFIX + "trace:" + lowTraceId;
  }

  static String serviceTracesKey(String service) {
    return PREFIX + "service_traces:" + service;
  }

  static String spanNamesKey(String service) {
    return PREFIX + "span_names:" + service;
  }

  static String remoteServiceNamesKey(String service) {
    return PREFIX + "remote_service_names:" + service;
  }

  static String autocompleteKey(String key) {
    return PREFIX + "autocomplete:" + key;
  }

  /** Zipkin indexes traces by the lower 64-bits of the trace ID. */
  static String lowTraceId(String traceId) {
    return traceId.length() == 32 ? traceId.substring(16) : traceId;
  }

  RedisSchema() {
  }
}
