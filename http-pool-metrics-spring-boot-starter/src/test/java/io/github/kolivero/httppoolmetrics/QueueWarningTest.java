package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class QueueWarningTest {

  private static final String WARNING = "Requests are waiting for a connection to ";

  private final MutableClock clock = new MutableClock();

  private final QueueWarning warning = new QueueWarning(clock);

  private final PoolSampler sampler = new PoolSampler();

  private final SlowServer server = new SlowServer();

  private final ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor();

  private final List<CloseableHttpClient> clients = new ArrayList<>();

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
  @DisplayName(
      "Given a route at its limit, when requests wait, then the warning names the per-route limit")
  void namesThePerRouteLimit(CapturedOutput output) {
    var pool = pool(2, 10);
    call(pool, "localhost", 5);
    awaitSample(pool, "localhost", new PoolSample(2, 3, 2));

    warning.check(sampler.read(List.of(pool)));

    assertThat(output)
        .contains(WARNING + target("localhost"))
        .contains("per-route limit of 2 is reached (2 in use, 3 waiting)");
  }

  @Test
  @DisplayName(
      "Given a full pool, when a route below its own limit waits, "
          + "then the warning names the total limit")
  void namesTheTotalLimit(CapturedOutput output) {
    var pool = pool(5, 3);
    var other = InetAddress.getLoopbackAddress().getHostAddress();
    call(pool, "localhost", 3);
    awaitSample(pool, "localhost", new PoolSample(3, 0, 5));
    call(pool, other, 2);
    awaitSample(pool, other, new PoolSample(0, 2, 5));

    warning.check(sampler.read(List.of(pool)));

    assertThat(output)
        .contains(WARNING + target(other))
        .contains("total limit of 3 is reached")
        .doesNotContain(WARNING + target("localhost"));
  }

  @Test
  @DisplayName(
      "Given two pools to one host with one full, when the sum is below the limit, "
          + "then it still warns")
  void warnsForOneFullPoolAmongSeveral(CapturedOutput output) {
    var full = pool(1, 10);
    var idle = pool(10, 10);
    call(full, "localhost", 2);
    call(idle, "localhost", 1);
    awaitSample(full, "localhost", new PoolSample(1, 1, 1));
    awaitSample(idle, "localhost", new PoolSample(1, 0, 10));

    warning.check(sampler.read(List.of(idle, full)));

    assertThat(output).contains("per-route limit of 1 is reached (1 in use, 1 waiting)");
  }

  @Test
  @DisplayName("Given a full route, when no request waits, then nothing is logged")
  void isSilentWithoutQueuing(CapturedOutput output) {
    warning.check(reading(new PoolSample(5, 0, 5)));

    assertThat(output).doesNotContain(WARNING);
  }

  @Test
  @DisplayName(
      "Given a host already warned about, when it queues again, then it is not logged again")
  void warnsOncePerHost(CapturedOutput output) {
    warning.check(reading(new PoolSample(5, 1, 5)));
    clock.advance(Duration.ofMinutes(20));
    warning.check(reading(new PoolSample(5, 2, 5)));

    assertThat(output).containsOnlyOnce(WARNING);
  }

  @Test
  @DisplayName(
      "Given a warned host absent for ten minutes, when it returns and queues, "
          + "then it is logged again")
  void warnsAgainForAHostThatWasRemoved(CapturedOutput output) {
    warning.check(reading(new PoolSample(5, 1, 5)));
    clock.advance(Duration.ofMinutes(10));
    warning.check(List.of());

    warning.check(reading(new PoolSample(5, 1, 5)));

    assertThat(output.getOut().split(WARNING, -1)).hasSize(3);
  }

  private static List<PoolReading> reading(PoolSample sample) {
    return List.of(new PoolReading(Map.of("a:80", sample), sample.leased(), 25));
  }

  private void awaitSample(
      PoolingHttpClientConnectionManager pool, String host, PoolSample expected) {
    await()
        .untilAsserted(() ->
            assertThat(PoolSampler.sum(sampler.read(List.of(pool))))
                .containsEntry(target(host), expected));
  }

  private String target(String host) {
    return host + ":" + server.port();
  }

  private PoolingHttpClientConnectionManager pool(int maxPerRoute, int maxTotal) {
    return PoolingHttpClientConnectionManagerBuilder.create()
        .setMaxConnPerRoute(maxPerRoute)
        .setMaxConnTotal(maxTotal)
        .build();
  }

  private void call(PoolingHttpClientConnectionManager pool, String host, int times) {
    var client = HttpClients.custom().setConnectionManager(pool).build();
    clients.add(client);
    var url = "http://" + target(host) + "/";
    for (int i = 0; i < times; i++) {
      callers.submit(() -> client.execute(new HttpGet(url), response -> response.getCode()));
    }
  }
}
