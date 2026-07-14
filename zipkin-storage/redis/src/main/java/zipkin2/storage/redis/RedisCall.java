/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import zipkin2.Call;
import zipkin2.Callback;

/**
 * A {@link Call} that borrows a {@link Jedis} connection from the pool, runs work on it, and returns
 * the connection when finished. Execution happens on the calling thread, mirroring the synchronous
 * nature of the Jedis client.
 */
final class RedisCall<V> extends Call.Base<V> {
  interface WithJedis<V> {
    V apply(Jedis jedis);
  }

  final JedisPool pool;
  final WithJedis<V> work;

  RedisCall(JedisPool pool, WithJedis<V> work) {
    this.pool = pool;
    this.work = work;
  }

  @Override protected V doExecute() {
    try (Jedis jedis = pool.getResource()) {
      return work.apply(jedis);
    }
  }

  @Override protected void doEnqueue(Callback<V> callback) {
    try {
      callback.onSuccess(doExecute());
    } catch (Throwable t) {
      propagateIfFatal(t);
      callback.onError(t);
    }
  }

  @Override public Call<V> clone() {
    return new RedisCall<>(pool, work);
  }

  @Override public String toString() {
    return "RedisCall{" + work + "}";
  }
}
