package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.ref.WeakReference;
import org.apache.hc.client5.http.impl.io.BasicHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.Test;

class PoolRegistryTest {

  private final PoolRegistry registry = new PoolRegistry();

  @Test
  void holdsEachPoolOnce() {
    try (var first = new PoolingHttpClientConnectionManager();
        var second = new PoolingHttpClientConnectionManager()) {
      registry.register(first);
      registry.register(second);
      registry.register(first);

      assertThat(registry.pools()).containsExactly(first, second);
    }
  }

  @Test
  void ignoresAManagerThatDoesNotPool() {
    try (var manager = new BasicHttpClientConnectionManager()) {
      registry.register(manager);

      assertThat(registry.pools()).isEmpty();
    }
  }

  @Test
  void dropsAClosedPool() {
    var pool = new PoolingHttpClientConnectionManager();
    registry.register(pool);

    pool.close();

    assertThat(registry.pools()).isEmpty();
  }

  @Test
  void doesNotKeepAPoolAlive() {
    var reference = registerAbandonedPool();

    for (int attempt = 0; attempt < 100 && reference.get() != null; attempt++) {
      System.gc();
    }

    assertThat(reference.get()).isNull();
    assertThat(registry.pools()).isEmpty();
  }

  private WeakReference<PoolingHttpClientConnectionManager> registerAbandonedPool() {
    var pool = new PoolingHttpClientConnectionManager();
    registry.register(pool);
    return new WeakReference<>(pool);
  }
}
