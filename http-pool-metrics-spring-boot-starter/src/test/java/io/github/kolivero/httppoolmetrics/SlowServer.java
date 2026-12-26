package io.github.kolivero.httppoolmetrics;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A local server that answers nothing until {@link #release()}, so connections stay in use. */
class SlowServer implements AutoCloseable {

  private final CountDownLatch released = new CountDownLatch(1);

  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  private final HttpServer server;

  SlowServer() {
    try {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 100);
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
    server.setExecutor(executor);
    server.createContext(
        "/",
        exchange -> {
          try (exchange) {
            released.await();
            exchange.sendResponseHeaders(204, -1);
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
        });
    server.start();
  }

  int port() {
    return server.getAddress().getPort();
  }

  void release() {
    released.countDown();
  }

  @Override
  public void close() {
    release();
    server.stop(0);
    executor.close();
  }
}
