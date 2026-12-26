package io.github.kolivero.httppoolmetrics;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

final class PoolTestCalls {

  private PoolTestCalls() {}

  /** Starts a request that stays open until the server releases it. */
  static void holdOneConnection(PoolingHttpClientConnectionManager pool, SlowServer server) {
    Thread.ofVirtual()
        .start(() -> {
          try (var client =
              HttpClients.custom()
                  .setConnectionManager(pool)
                  .setConnectionManagerShared(true)
                  .build()) {
            client.execute(
                new HttpGet("http://localhost:" + server.port() + "/"),
                response -> response.getCode());
          } catch (IOException ex) {
            // The test is over.
          }
        });
    await().until(() -> pool.getTotalStats().getLeased() == 1);
  }
}
