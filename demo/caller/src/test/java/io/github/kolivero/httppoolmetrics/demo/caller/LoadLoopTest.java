package io.github.kolivero.httppoolmetrics.demo.caller;

import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LoadLoopTest {

  @Test
  @DisplayName("Given two callers, when the loop runs, then each calls again after every answer")
  void keepsCalling() throws IOException {
    var requests = new AtomicInteger();
    var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/orders",
        exchange -> {
          try (exchange) {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
          }
        });
    server.start();
    var url = URI.create("http://localhost:" + server.getAddress().getPort() + "/orders");

    var loop = new LoadLoop(url, 2);
    try {
      await().until(() -> requests.get() > 10);
    } finally {
      loop.close();
      server.stop(0);
    }
  }
}
