/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import redis.clients.jedis.Jedis;
import zipkin2.Call;
import zipkin2.Span;
import zipkin2.codec.SpanBytesEncoder;
import zipkin2.storage.SpanConsumer;

import static zipkin2.storage.redis.RedisSchema.SERVICE_NAMES;
import static zipkin2.storage.redis.RedisSchema.TRACES_BY_TIMESTAMP;
import static zipkin2.storage.redis.RedisSchema.autocompleteKey;
import static zipkin2.storage.redis.RedisSchema.lowTraceId;
import static zipkin2.storage.redis.RedisSchema.remoteServiceNamesKey;
import static zipkin2.storage.redis.RedisSchema.serviceTracesKey;
import static zipkin2.storage.redis.RedisSchema.spanNamesKey;
import static zipkin2.storage.redis.RedisSchema.traceKey;

final class RedisSpanConsumer implements SpanConsumer {
  final RedisStorage storage;

  RedisSpanConsumer(RedisStorage storage) {
    this.storage = storage;
  }

  @Override public Call<Void> accept(List<Span> spans) {
    if (spans.isEmpty()) return Call.create(null);
    return new RedisCall<>(storage.pool, jedis -> {
      store(jedis, spans);
      return null;
    });
  }

  void store(Jedis jedis, List<Span> spans) {
    boolean searchEnabled = storage.searchEnabled;
    int ttl = storage.dataTtl;
    for (Span span : spans) {
      String lowTraceId = lowTraceId(span.traceId());
      String traceKey = traceKey(lowTraceId);
      jedis.rpush(traceKey, new String(SpanBytesEncoder.JSON_V2.encode(span), StandardCharsets.UTF_8));
      expire(jedis, ttl, traceKey);

      long timestampMillis = span.timestampAsLong() / 1000L;
      jedis.zadd(TRACES_BY_TIMESTAMP, timestampMillis, lowTraceId);

      if (!searchEnabled) continue;
      String serviceName = span.localServiceName();
      if (serviceName != null) {
        jedis.sadd(SERVICE_NAMES, serviceName);
        String serviceTracesKey = serviceTracesKey(serviceName);
        jedis.zadd(serviceTracesKey, timestampMillis, lowTraceId);
        expire(jedis, ttl, serviceTracesKey);

        String spanName = span.name();
        if (spanName != null) jedis.sadd(spanNamesKey(serviceName), spanName);
        String remoteServiceName = span.remoteServiceName();
        if (remoteServiceName != null) {
          jedis.sadd(remoteServiceNamesKey(serviceName), remoteServiceName);
        }
      }
      for (Map.Entry<String, String> tag : span.tags().entrySet()) {
        if (storage.autocompleteKeys.contains(tag.getKey())) {
          jedis.sadd(autocompleteKey(tag.getKey()), tag.getValue());
        }
      }
    }
  }

  static void expire(Jedis jedis, int ttl, String key) {
    if (ttl > 0) jedis.expire(key, ttl);
  }
}
