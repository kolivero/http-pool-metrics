package io.github.kolivero.httppoolmetrics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * Logs once for each target whose requests start to queue, naming the limit that was hit. Each pool
 * is checked on its own, because a sum over pools can hide one that is full. A target that has been
 * absent for ten minutes is forgotten, and can be logged again. Checks must come from one thread.
 */
class QueueWarning {

  private static final Log logger = LogFactory.getLog(QueueWarning.class);

  private static final Duration FORGET_AFTER = Duration.ofMinutes(10);

  private final Clock clock;

  // The targets already logged, with the time each was last present.
  private final Map<String, Instant> warned = new HashMap<>();

  QueueWarning(Clock clock) {
    this.clock = clock;
  }

  void check(List<PoolReading> readings) {
    Instant now = clock.instant();
    // Refresh those present first, so that they are never forgotten.
    readings.forEach(reading -> reading.targets().keySet().forEach(t -> warned.replace(t, now)));
    warned
        .values()
        .removeIf(lastSeen -> Duration.between(lastSeen, now).compareTo(FORGET_AFTER) >= 0);
    for (PoolReading reading : readings) {
      reading.targets().forEach((target, sample) -> warnIfQueuing(target, sample, reading, now));
    }
  }

  private void warnIfQueuing(String target, PoolSample sample, PoolReading pool, Instant now) {
    if (sample.pending() > 0 && warned.putIfAbsent(target, now) == null) {
      logger.warn(
          "Requests are waiting for a connection to "
              + target
              + ": "
              + limit(sample, pool)
              + ". This is logged once for each target.");
    }
  }

  private static String limit(PoolSample sample, PoolReading pool) {
    String numbers = sample.leased() + " in use, " + sample.pending() + " waiting";
    if (pool.totalLeased() >= pool.totalMax() && sample.leased() < sample.max()) {
      return "the pool's total limit of " + pool.totalMax() + " is reached (" + numbers + ")";
    }
    return "the per-route limit of " + sample.max() + " is reached (" + numbers + ")";
  }
}
