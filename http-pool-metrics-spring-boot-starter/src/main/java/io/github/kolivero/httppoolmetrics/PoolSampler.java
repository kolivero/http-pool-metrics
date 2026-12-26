package io.github.kolivero.httppoolmetrics;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.hc.client5.http.HttpRoute;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.pool.PoolStats;

/** Reads pools and sums their numbers by target, which is {@code host:port}. */
class PoolSampler {

  private static final Log logger = LogFactory.getLog(PoolSampler.class);

  private final AtomicBoolean failureLogged = new AtomicBoolean();

  Map<String, PoolSample> sample(List<PoolingHttpClientConnectionManager> pools) {
    Map<String, PoolSample> totals = new HashMap<>();
    for (PoolingHttpClientConnectionManager pool : pools) {
      try {
        read(pool).forEach((target, sample) -> totals.merge(target, sample, PoolSample::plus));
      } catch (RuntimeException | LinkageError ex) {
        if (failureLogged.compareAndSet(false, true)) {
          logger.warn("Could not read a connection pool. Its numbers are left out.", ex);
        }
      }
    }
    return totals;
  }

  // Read into a map of its own, so that a pool that fails part way adds nothing.
  private Map<String, PoolSample> read(PoolingHttpClientConnectionManager pool) {
    Map<String, PoolSample> samples = new HashMap<>();
    for (HttpRoute route : pool.getRoutes()) {
      PoolStats stats = pool.getStats(route);
      samples.merge(
          target(route.getTargetHost()),
          new PoolSample(stats.getLeased(), stats.getPending(), pool.getMaxPerRoute(route)),
          PoolSample::plus);
    }
    return samples;
  }

  private static String target(HttpHost host) {
    return host.toHostString().toLowerCase(Locale.ROOT);
  }
}
