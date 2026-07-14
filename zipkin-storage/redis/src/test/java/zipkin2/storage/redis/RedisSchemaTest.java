/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisSchemaTest {

  @Test void lowTraceId_truncates128BitIds() {
    assertThat(RedisSchema.lowTraceId("463ac35c9f6413ad48485a3953bb6124"))
      .isEqualTo("48485a3953bb6124");
  }

  @Test void lowTraceId_leaves64BitIdsUnchanged() {
    assertThat(RedisSchema.lowTraceId("48485a3953bb6124")).isEqualTo("48485a3953bb6124");
  }

  @Test void keysAreNamespaced() {
    assertThat(RedisSchema.traceKey("abc")).isEqualTo("zipkin:trace:abc");
    assertThat(RedisSchema.serviceTracesKey("foo")).isEqualTo("zipkin:service_traces:foo");
    assertThat(RedisSchema.spanNamesKey("foo")).isEqualTo("zipkin:span_names:foo");
    assertThat(RedisSchema.remoteServiceNamesKey("foo")).isEqualTo("zipkin:remote_service_names:foo");
    assertThat(RedisSchema.autocompleteKey("http.method")).isEqualTo("zipkin:autocomplete:http.method");
  }
}
