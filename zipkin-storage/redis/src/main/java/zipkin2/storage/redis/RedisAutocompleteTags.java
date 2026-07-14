/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.util.ArrayList;
import java.util.List;
import zipkin2.Call;
import zipkin2.storage.AutocompleteTags;

import static zipkin2.storage.redis.RedisSchema.autocompleteKey;

final class RedisAutocompleteTags implements AutocompleteTags {
  final RedisStorage storage;

  RedisAutocompleteTags(RedisStorage storage) {
    this.storage = storage;
  }

  @Override public Call<List<String>> getKeys() {
    if (!storage.searchEnabled) return Call.emptyList();
    return Call.create(new ArrayList<>(storage.autocompleteKeys));
  }

  @Override public Call<List<String>> getValues(String key) {
    if (key == null) throw new NullPointerException("key == null");
    if (key.isEmpty()) throw new IllegalArgumentException("key was empty");
    if (!storage.searchEnabled) return Call.emptyList();
    return new RedisCall<>(storage.pool,
      jedis -> RedisSpanStore.sortedList(jedis.smembers(autocompleteKey(key))));
  }
}
