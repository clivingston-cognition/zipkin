/*
 * Copyright The OpenZipkin Authors
 * SPDX-License-Identifier: Apache-2.0
 */
package zipkin2.storage.redis;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.RegisterExtension;
import redis.clients.jedis.Jedis;
import zipkin2.DependencyLink;
import zipkin2.Span;
import zipkin2.storage.QueryRequest;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static zipkin2.TestObjects.BACKEND;
import static zipkin2.TestObjects.DAY;
import static zipkin2.TestObjects.DB;
import static zipkin2.TestObjects.FRONTEND;
import static zipkin2.TestObjects.TODAY;
import static zipkin2.TestObjects.newTrace;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("docker")
class ITRedisStorage {

  @RegisterExtension static RedisExtension redis = new RedisExtension();

  RedisStorage storage;

  @BeforeEach void setUp() {
    storage = redis.computeStorageBuilder().autocompleteKeys(List.of("http.path")).build();
    try (Jedis jedis = storage.pool().getResource()) {
      jedis.flushAll();
    }
  }

  QueryRequest.Builder requestBuilder() {
    return QueryRequest.newBuilder().endTs(TODAY + DAY).lookback(DAY).limit(10);
  }

  @Test void getTrace_returnsStoredSpans() throws IOException {
    List<Span> trace = newTrace("");
    storage.spanConsumer().accept(trace).execute();

    List<Span> result = storage.traces().getTrace(trace.get(0).traceId()).execute();
    assertThat(result).containsExactlyInAnyOrderElementsOf(trace);
  }

  @Test void getTraces_byServiceName() throws IOException {
    List<Span> trace = newTrace("");
    storage.spanConsumer().accept(trace).execute();

    List<List<Span>> traces =
      storage.spanStore().getTraces(requestBuilder().serviceName("frontend").build()).execute();
    assertThat(traces).hasSize(1);
    assertThat(traces.get(0)).containsExactlyInAnyOrderElementsOf(trace);
  }

  @Test void getTraces_byUnknownServiceName_isEmpty() throws IOException {
    storage.spanConsumer().accept(newTrace("")).execute();

    assertThat(storage.spanStore()
      .getTraces(requestBuilder().serviceName("absent").build()).execute()).isEmpty();
  }

  @Test void getServiceAndSpanNames() throws IOException {
    storage.spanConsumer().accept(newTrace("")).execute();

    assertThat(storage.serviceAndSpanNames().getServiceNames().execute())
      .contains(FRONTEND.serviceName(), BACKEND.serviceName());
    assertThat(storage.serviceAndSpanNames().getSpanNames(FRONTEND.serviceName()).execute())
      .contains("get");
    assertThat(storage.serviceAndSpanNames().getSpanNames(BACKEND.serviceName()).execute())
      .contains("get", "query");
    assertThat(storage.serviceAndSpanNames().getRemoteServiceNames(FRONTEND.serviceName()).execute())
      .contains(BACKEND.serviceName());
    assertThat(storage.serviceAndSpanNames().getRemoteServiceNames(BACKEND.serviceName()).execute())
      .contains(DB.serviceName());
  }

  @Test void getDependencies() throws IOException {
    storage.spanConsumer().accept(newTrace("")).execute();

    List<DependencyLink> links = storage.spanStore().getDependencies(TODAY + DAY, DAY).execute();
    assertThat(links).containsExactlyInAnyOrder(
      DependencyLink.newBuilder().parent("frontend").child("backend").callCount(1).build(),
      DependencyLink.newBuilder().parent("backend").child("db").callCount(1).errorCount(1).build()
    );
  }

  @Test void autocompleteTags_getValues() throws IOException {
    storage.spanConsumer().accept(newTrace("")).execute();

    assertThat(storage.autocompleteTags().getValues("http.path").execute()).contains("/api");
  }

  @Test void searchDisabled_getTraces_isEmpty_butGetTraceWorks() throws IOException {
    try (RedisStorage searchDisabled = redis.computeStorageBuilder().searchEnabled(false).build()) {
      List<Span> trace = newTrace("");
      searchDisabled.spanConsumer().accept(trace).execute();

      assertThat(searchDisabled.spanStore().getServiceNames().execute()).isEmpty();
      assertThat(searchDisabled.spanStore()
        .getTraces(requestBuilder().build()).execute()).isEmpty();
      assertThat(searchDisabled.traces().getTrace(trace.get(0).traceId()).execute())
        .containsExactlyInAnyOrderElementsOf(trace);
    }
  }

  @Test void getTraces_byTraceIds() throws IOException {
    List<Span> trace1 = newTrace("");
    List<Span> trace2 = newTrace("");
    storage.spanConsumer().accept(trace1).execute();
    storage.spanConsumer().accept(trace2).execute();

    List<List<Span>> traces = storage.traces()
      .getTraces(asList(trace1.get(0).traceId(), trace2.get(0).traceId())).execute();
    assertThat(traces).hasSize(2);
  }
}
