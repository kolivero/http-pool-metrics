package io.github.kolivero.httppoolmetrics;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;

/**
 * The live connection pools. Pools are held weakly, so that watching one never keeps it alive, and
 * compared by identity, so that a pool shared by several clients is counted once.
 */
class PoolRegistry {

  private final List<WeakReference<PoolingHttpClientConnectionManager>> references =
      new ArrayList<>();

  /** Adds a pool. A manager that does not pool is ignored. */
  synchronized void register(HttpClientConnectionManager manager) {
    if (manager instanceof PoolingHttpClientConnectionManager pool
        && pools().stream().noneMatch(known -> known == pool)) {
      references.add(new WeakReference<>(pool));
    }
  }

  /** The pools that are still open, after forgetting those that are closed or collected. */
  synchronized List<PoolingHttpClientConnectionManager> pools() {
    List<PoolingHttpClientConnectionManager> pools = new ArrayList<>(references.size());
    references.removeIf(reference -> {
      PoolingHttpClientConnectionManager pool = reference.get();
      if (pool == null || pool.isClosed()) {
        return true;
      }
      pools.add(pool);
      return false;
    });
    return pools;
  }
}
