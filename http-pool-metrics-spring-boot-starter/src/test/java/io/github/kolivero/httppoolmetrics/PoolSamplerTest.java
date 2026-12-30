package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.pool.PoolStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PoolSamplerTest {

  // The server listens on the loopback address; these two names are two targets that reach it.
  private final String address = InetAddress.getLoopbackAddress().getHostAddress();

  private final SlowServer server = new SlowServer();

  private final ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor();

  private final List<CloseableHttpClient> clients = new ArrayList<>();

  private final PoolSampler sampler = new PoolSampler();

  @AfterEach
  void stop() throws IOException {
    server.release();
    callers.close();
    for (CloseableHttpClient client : clients) {
      client.close();
    }
    server.close();
  }

  @Test
  @DisplayName("Given a limit of 5, when 20 calls are in flight, then 5 are leased and 15 pending")
  void readsConnectionsInUseRequestsWaitingAndTheLimit() {
    var pool = pool(5);

    call(pool, "localhost", 20);

    await()
        .untilAsserted(() ->
            assertThat(sample(pool)).containsOnly(entry("localhost", new PoolSample(5, 15, 5))));
  }

  @Test
  @DisplayName(
      "Given two pools calling one host, when they are read, then their numbers are summed")
  void sumsTwoPoolsThatCallOneHost() {
    var first = pool(5);
    var second = pool(3);

    call(first, "localhost", 7);
    call(second, "localhost", 4);

    await()
        .untilAsserted(() ->
            assertThat(sample(first, second))
                .containsOnly(entry("localhost", new PoolSample(8, 3, 8))));
  }

  @Test
  @DisplayName(
      "Given calls to two hosts, when the pool is read, then each host has its own numbers")
  void keepsTwoHostsApart() {
    var pool = pool(5);

    call(pool, "localhost", 2);
    call(pool, address, 3);

    await()
        .untilAsserted(() ->
            assertThat(sample(pool))
                .containsOnly(
                    entry("localhost", new PoolSample(2, 0, 5)),
                    entry(address, new PoolSample(3, 0, 5))));
  }

  @Test
  @DisplayName(
      "Given host names that differ only in case, when the pools are read, then they are one target")
  void treatsHostNamesThatDifferOnlyInCaseAsOne() {
    var first = pool(5);
    var second = pool(5);

    call(first, "localhost", 2);
    call(second, "LocalHost", 1);

    await()
        .untilAsserted(() ->
            assertThat(sample(first, second))
                .containsOnly(entry("localhost", new PoolSample(3, 0, 10))));
  }

  @Test
  @DisplayName("Given one pool that throws, when all are read, then the others are still reported")
  void aFailingPoolDoesNotAffectTheOthers() {
    var healthy = pool(5);
    var failing =
        new PoolingHttpClientConnectionManager() {
          @Override
          public PoolStats getStats(HttpRoute route) {
            throw new IllegalStateException("boom");
          }
        };
    call(healthy, "localhost", 2);
    call(failing, "localhost", 1);
    await().until(() -> !failing.getRoutes().isEmpty());

    await()
        .untilAsserted(() ->
            assertThat(sample(failing, healthy))
                .containsOnly(entry("localhost", new PoolSample(2, 0, 5))));
  }

  private Map<String, PoolSample> sample(PoolingHttpClientConnectionManager... pools) {
    return PoolSampler.sum(sampler.read(List.of(pools)));
  }

  private PoolingHttpClientConnectionManager pool(int maxPerRoute) {
    return PoolingHttpClientConnectionManagerBuilder.create()
        .setMaxConnPerRoute(maxPerRoute)
        .build();
  }

  private void call(PoolingHttpClientConnectionManager pool, String host, int times) {
    var client = HttpClients.custom().setConnectionManager(pool).build();
    clients.add(client);
    var url = "http://" + host + ":" + server.port() + "/";
    for (int i = 0; i < times; i++) {
      callers.submit(() -> client.execute(new HttpGet(url), response -> response.getCode()));
    }
  }

  private Map.Entry<String, PoolSample> entry(String host, PoolSample sample) {
    return Map.entry(host + ":" + server.port(), sample);
  }
}
