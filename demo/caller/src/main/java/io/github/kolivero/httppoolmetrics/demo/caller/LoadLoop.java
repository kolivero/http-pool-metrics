package io.github.kolivero.httppoolmetrics.demo.caller;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Callers that each ask for the same URL again as soon as they have an answer. It uses the JDK
 * client, so it adds no connection pool of its own to the metrics.
 */
class LoadLoop implements AutoCloseable {

  private final HttpClient client = HttpClient.newHttpClient();

  private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

  LoadLoop(URI url, int callers) {
    var request = HttpRequest.newBuilder(url).build();
    for (int i = 0; i < callers; i++) {
      threads.submit(() -> call(request));
    }
  }

  private void call(HttpRequest request) {
    try {
      while (!Thread.currentThread().isInterrupted()) {
        if (!succeeds(request)) {
          // Without a pause, a downstream that is down would make every caller spin.
          Thread.sleep(Duration.ofSeconds(1));
        }
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private boolean succeeds(HttpRequest request) throws InterruptedException {
    try {
      return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() < 400;
    } catch (IOException ex) {
      return false;
    }
  }

  @Override
  public void close() {
    threads.shutdownNow();
    client.shutdownNow();
  }
}
