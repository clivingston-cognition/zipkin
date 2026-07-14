/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.util.List;
import org.junit.jupiter.api.Test;
import zipkin2.CheckResult;
import zipkin2.Component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisStorageTest {

  /** An unreachable port so {@link RedisStorage#check()} exercises the failure path. */
  static final int UNREACHABLE_PORT = 63999;

  @Test void check_failsInsteadOfThrowing() {
    try (RedisStorage storage = RedisStorage.newBuilder().port(UNREACHABLE_PORT).build()) {
      CheckResult result = storage.check();

      assertThat(result.ok()).isFalse();
      assertThat(result.error()).isNotNull();
    }
  }

  @Test void returnsConfiguredAutocompleteKeys() throws Exception {
    try (RedisStorage storage = RedisStorage.newBuilder()
      .port(UNREACHABLE_PORT)
      .autocompleteKeys(List.of("http.method"))
      .build()) {
      assertThat(storage.autocompleteTags().getKeys().execute())
        .containsExactly("http.method");
    }
  }

  @Test void searchDisabled_returnsNoAutocompleteKeys() throws Exception {
    try (RedisStorage storage = RedisStorage.newBuilder()
      .port(UNREACHABLE_PORT)
      .searchEnabled(false)
      .autocompleteKeys(List.of("http.method"))
      .build()) {
      assertThat(storage.autocompleteTags().getKeys().execute()).isEmpty();
    }
  }

  @Test void getValues_rejectsNullOrEmptyKey() {
    try (RedisStorage storage = RedisStorage.newBuilder().port(UNREACHABLE_PORT).build()) {
      assertThatThrownBy(() -> storage.autocompleteTags().getValues(null))
        .isInstanceOf(NullPointerException.class);
      assertThatThrownBy(() -> storage.autocompleteTags().getValues(""))
        .isInstanceOf(IllegalArgumentException.class);
    }
  }

  /**
   * The {@code toString()} of {@link Component} implementations appear in health check endpoints, so
   * they must be a reasonable length and free of sensitive information.
   */
  @Test void toStringContainsOnlySummaryInformation() {
    try (RedisStorage storage = RedisStorage.newBuilder().host("myhost").port(6379).build()) {
      assertThat(storage).hasToString("RedisStorage{myhost:6379}");
    }
  }

  @Test void builder_rejectsInvalidArguments() {
    RedisStorage.Builder builder = RedisStorage.newBuilder();
    assertThatThrownBy(() -> builder.host(null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> builder.autocompleteKeys(null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> builder.pool(null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> builder.dataTtl(-1)).isInstanceOf(IllegalArgumentException.class);
  }
}
