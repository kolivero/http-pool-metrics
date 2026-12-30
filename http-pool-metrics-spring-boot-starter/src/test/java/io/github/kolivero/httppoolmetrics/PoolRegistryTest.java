package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.ref.WeakReference;
import org.apache.hc.client5.http.impl.io.BasicHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PoolRegistryTest {

  private final PoolRegistry registry = new PoolRegistry();

  @Test
  @DisplayName("Given two pools, when one is registered twice, then each pool is held once")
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
  @DisplayName("Given a manager that does not pool, when it is registered, then it is ignored")
  void ignoresAManagerThatDoesNotPool() {
    try (var manager = new BasicHttpClientConnectionManager()) {
      registry.register(manager);

      assertThat(registry.pools()).isEmpty();
    }
  }

  @Test
  @DisplayName("Given a registered pool, when it is closed, then it is dropped")
  void dropsAClosedPool() {
    var pool = new PoolingHttpClientConnectionManager();
    registry.register(pool);

    pool.close();

    assertThat(registry.pools()).isEmpty();
  }

  @Test
  @DisplayName(
      "Given a pool nothing else holds, when it is collected, then the registry lets it go")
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
