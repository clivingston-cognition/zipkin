/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import redis.clients.jedis.Jedis;
import zipkin2.Call;
import zipkin2.DependencyLink;
import zipkin2.Span;
import zipkin2.codec.SpanBytesDecoder;
import zipkin2.internal.DependencyLinker;
import zipkin2.storage.QueryRequest;
import zipkin2.storage.ServiceAndSpanNames;
import zipkin2.storage.SpanStore;
import zipkin2.storage.Traces;

import static zipkin2.storage.redis.RedisSchema.SERVICE_NAMES;
import static zipkin2.storage.redis.RedisSchema.TRACES_BY_TIMESTAMP;
import static zipkin2.storage.redis.RedisSchema.lowTraceId;
import static zipkin2.storage.redis.RedisSchema.remoteServiceNamesKey;
import static zipkin2.storage.redis.RedisSchema.serviceTracesKey;
import static zipkin2.storage.redis.RedisSchema.spanNamesKey;
import static zipkin2.storage.redis.RedisSchema.traceKey;

final class RedisSpanStore implements SpanStore, Traces, ServiceAndSpanNames {
  final RedisStorage storage;
  final boolean strictTraceId, searchEnabled;

  RedisSpanStore(RedisStorage storage) {
    this.storage = storage;
    this.strictTraceId = storage.strictTraceId;
    this.searchEnabled = storage.searchEnabled;
  }

  @Override public Call<List<List<Span>>> getTraces(QueryRequest request) {
    if (!searchEnabled) return Call.emptyList();
    return new RedisCall<>(storage.pool, jedis -> {
      String source =
        request.serviceName() != null ? serviceTracesKey(request.serviceName()) : TRACES_BY_TIMESTAMP;
      double max = request.endTs();
      double min = request.endTs() - request.lookback();
      List<String> lowTraceIds = jedis.zrevrangeByScore(source, max, min);

      List<List<Span>> result = new ArrayList<>();
      Set<String> seen = new LinkedHashSet<>();
      for (String lowTraceId : lowTraceIds) {
        if (result.size() >= request.limit()) break;
        if (!seen.add(lowTraceId)) continue;
        List<Span> next = spansByTraceId(jedis, lowTraceId);
        if (next.isEmpty() || !request.test(next)) continue;
        if (!strictTraceId) {
          result.add(next);
          continue;
        }
        for (List<Span> strictTrace : strictByTraceId(next)) {
          if (result.size() >= request.limit()) break;
          if (request.test(strictTrace)) result.add(strictTrace);
        }
      }
      return result;
    });
  }

  @Override public Call<List<Span>> getTrace(String traceId) {
    String normalized = Span.normalizeTraceId(traceId);
    return new RedisCall<>(storage.pool, jedis -> {
      List<Span> spans = spansByTraceId(jedis, lowTraceId(normalized));
      if (spans.isEmpty()) return Collections.<Span>emptyList();
      if (!strictTraceId) return spans;
      List<Span> filtered = new ArrayList<>();
      for (Span span : spans) {
        if (span.traceId().equals(normalized)) filtered.add(span);
      }
      return filtered;
    });
  }

  @Override public Call<List<List<Span>>> getTraces(Iterable<String> traceIds) {
    Set<String> normalized = new LinkedHashSet<>();
    for (String traceId : traceIds) {
      normalized.add(Span.normalizeTraceId(traceId));
    }
    Set<String> lower64Bit = new LinkedHashSet<>();
    for (String traceId : normalized) {
      lower64Bit.add(lowTraceId(traceId));
    }
    return new RedisCall<>(storage.pool, jedis -> {
      List<List<Span>> result = new ArrayList<>();
      for (String lowTraceId : lower64Bit) {
        List<Span> sameTraceId = spansByTraceId(jedis, lowTraceId);
        if (sameTraceId.isEmpty()) continue;
        if (!strictTraceId) {
          result.add(sameTraceId);
          continue;
        }
        for (List<Span> trace : strictByTraceId(sameTraceId)) {
          if (normalized.contains(trace.get(0).traceId())) result.add(trace);
        }
      }
      return result;
    });
  }

  @Override public Call<List<String>> getServiceNames() {
    if (!searchEnabled) return Call.emptyList();
    return new RedisCall<>(storage.pool, jedis -> sortedList(jedis.smembers(SERVICE_NAMES)));
  }

  @Override public Call<List<String>> getRemoteServiceNames(String serviceName) {
    if (serviceName.isEmpty() || !searchEnabled) return Call.emptyList();
    String service = serviceName.toLowerCase(Locale.ROOT);
    return new RedisCall<>(storage.pool,
      jedis -> sortedList(jedis.smembers(remoteServiceNamesKey(service))));
  }

  @Override public Call<List<String>> getSpanNames(String serviceName) {
    if (serviceName.isEmpty() || !searchEnabled) return Call.emptyList();
    String service = serviceName.toLowerCase(Locale.ROOT);
    return new RedisCall<>(storage.pool,
      jedis -> sortedList(jedis.smembers(spanNamesKey(service))));
  }

  @Override public Call<List<DependencyLink>> getDependencies(long endTs, long lookback) {
    if (endTs <= 0) throw new IllegalArgumentException("endTs <= 0");
    if (lookback <= 0) throw new IllegalArgumentException("lookback <= 0");
    return new RedisCall<>(storage.pool, jedis -> {
      List<String> lowTraceIds =
        jedis.zrevrangeByScore(TRACES_BY_TIMESTAMP, (double) endTs, (double) (endTs - lookback));
      if (lowTraceIds.isEmpty()) return Collections.<DependencyLink>emptyList();
      DependencyLinker linker = new DependencyLinker();
      Set<String> seen = new LinkedHashSet<>();
      for (String lowTraceId : lowTraceIds) {
        if (!seen.add(lowTraceId)) continue;
        linker.putTrace(spansByTraceId(jedis, lowTraceId));
      }
      return linker.link();
    });
  }

  List<Span> spansByTraceId(Jedis jedis, String lowTraceId) {
    List<String> encoded = jedis.lrange(traceKey(lowTraceId), 0, -1);
    if (encoded.isEmpty()) return Collections.emptyList();
    List<Span> result = new ArrayList<>(encoded.size());
    for (String span : encoded) {
      Span decoded = SpanBytesDecoder.JSON_V2.decodeOne(span.getBytes(StandardCharsets.UTF_8));
      if (decoded != null) result.add(decoded);
    }
    return result;
  }

  static List<List<Span>> strictByTraceId(List<Span> spans) {
    Map<String, List<Span>> groupedByTraceId = new LinkedHashMap<>();
    for (Span span : spans) {
      groupedByTraceId.computeIfAbsent(span.traceId(), k -> new ArrayList<>()).add(span);
    }
    return new ArrayList<>(groupedByTraceId.values());
  }

  static List<String> sortedList(Set<String> input) {
    List<String> result = new ArrayList<>(input);
    Collections.sort(result);
    return result;
  }
}
