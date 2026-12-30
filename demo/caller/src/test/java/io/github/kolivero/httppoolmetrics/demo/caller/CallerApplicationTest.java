package io.github.kolivero.httppoolmetrics.demo.caller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"demo.callers=0", "demo.max-connections-per-route=3"})
class CallerApplicationTest {

  private static final CountDownLatch release = new CountDownLatch(1);

  private static final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

  private static final HttpServer downstream = downstream();

  private final HttpClient client = HttpClient.newHttpClient();

  @Value("${local.server.port}")
  private int port;

  @DynamicPropertySource
  static void downstreamUrl(DynamicPropertyRegistry registry) {
    registry.add(
        "demo.downstream-url", () -> "http://localhost:" + downstream.getAddress().getPort());
  }

  @AfterAll
  static void stop() {
    release.countDown();
    downstream.stop(0);
    threads.close();
  }

  @Test
  @DisplayName(
      "Given a limit of 3, when 10 orders wait on the downstream, then Prometheus shows 7 pending")
  void showsTheQueueAtThePrometheusEndpoint() {
    for (int i = 0; i < 10; i++) {
      client.sendAsync(get("/orders"), HttpResponse.BodyHandlers.discarding());
    }
    var target = "{target=\"localhost:" + downstream.getAddress().getPort() + "\"} ";

    await()
        .untilAsserted(() ->
            assertThat(scrape())
                .contains("http_client_pool_route_leased" + target + "3.0")
                .contains("http_client_pool_route_pending" + target + "7.0")
                .contains("http_client_pool_route_max" + target + "3.0"));
  }

  private String scrape() throws IOException, InterruptedException {
    return client.send(get("/actuator/prometheus"), HttpResponse.BodyHandlers.ofString()).body();
  }

  private HttpRequest get(String path) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
  }

  private static HttpServer downstream() {
    try {
      var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
      server.createContext(
          "/",
          exchange -> {
            try (exchange) {
              release.await();
              exchange.sendResponseHeaders(204, -1);
            } catch (InterruptedException ex) {
              Thread.currentThread().interrupt();
            }
          });
      server.setExecutor(threads);
      server.start();
      return server;
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
}
