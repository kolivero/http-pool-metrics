package io.github.kolivero.httppoolmetrics;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.core.Ordered;

/**
 * Hands the connection manager of every client that Boot builds to a registrar. It runs with the
 * lowest precedence, so that it sees the manager an application's own customizers have set.
 */
class PoolRegisteringCustomizer
    implements ClientHttpRequestFactoryBuilderCustomizer<
            HttpComponentsClientHttpRequestFactoryBuilder>,
        Ordered {

  private static final Log logger = LogFactory.getLog(PoolRegisteringCustomizer.class);

  private final Consumer<HttpClientConnectionManager> registrar;

  private final AtomicBoolean failureLogged = new AtomicBoolean();

  PoolRegisteringCustomizer(Consumer<HttpClientConnectionManager> registrar) {
    this.registrar = registrar;
  }

  @Override
  public HttpComponentsClientHttpRequestFactoryBuilder customize(
      HttpComponentsClientHttpRequestFactoryBuilder builder) {
    return builder.withHttpClientCustomizer(this::register);
  }

  @Override
  public int getOrder() {
    return Ordered.LOWEST_PRECEDENCE;
  }

  private void register(HttpClientBuilder client) {
    try {
      registrar.accept(client.getConnManager());
    } catch (RuntimeException | LinkageError ex) {
      // A LinkageError means an HttpClient upgrade changed getConnManager().
      if (failureLogged.compareAndSet(false, true)) {
        logger.warn("Could not watch a connection pool. Its metrics will be missing.", ex);
      }
    }
  }
}
