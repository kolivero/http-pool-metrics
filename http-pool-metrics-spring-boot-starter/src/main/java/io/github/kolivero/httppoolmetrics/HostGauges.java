package io.github.kolivero.httppoolmetrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * Three gauges for each target. A target that is absent from the samples reads 0, and is removed
 * after ten minutes. Only {@value #MAX_TARGETS} targets have gauges of their own; the rest are
 * summed under {@code other}. Updates must come from one thread; gauges may be read from any.
 */
class HostGauges {

  private static final Log logger = LogFactory.getLog(HostGauges.class);

  private static final int MAX_TARGETS = 100;

  private static final String OTHER = "other";

  private static final Duration REMOVE_AFTER = Duration.ofMinutes(10);

  private final MeterRegistry registry;

  private final Clock clock;

  private final Map<String, Target> targets = new HashMap<>();

  private Target other;

  private boolean capLogged;

  HostGauges(MeterRegistry registry, Clock clock) {
    this.registry = registry;
    this.clock = clock;
  }

  void update(Map<String, PoolSample> samples) {
    Instant now = clock.instant();
    // Remove first, so that a place freed now can be taken now.
    targets
        .entrySet()
        .removeIf(entry -> removeIfExpired(entry.getValue(), samples.get(entry.getKey()), now));
    PoolSample overflow = null;
    for (Map.Entry<String, PoolSample> entry : samples.entrySet()) {
      Target target = targets.get(entry.getKey());
      if (target == null && targets.size() < MAX_TARGETS) {
        target = new Target(entry.getKey());
        targets.put(entry.getKey(), target);
      }
      if (target != null) {
        target.seen(entry.getValue(), now);
      } else {
        overflow = overflow == null ? entry.getValue() : overflow.plus(entry.getValue());
      }
    }
    updateOther(overflow, now);
  }

  private void updateOther(PoolSample overflow, Instant now) {
    if (overflow != null) {
      if (other == null) {
        other = new Target(OTHER);
      }
      other.seen(overflow, now);
      if (!capLogged) {
        capLogged = true;
        logger.warn(
            "More than "
                + MAX_TARGETS
                + " targets. The others are summed under target=\""
                + OTHER
                + "\".");
      }
    } else if (other != null && removeIfExpired(other, null, now)) {
      other = null;
    }
  }

  // A target that is absent but not yet expired is set to zero.
  private boolean removeIfExpired(Target target, PoolSample sample, Instant now) {
    if (sample != null) {
      return false;
    }
    if (Duration.between(target.lastSeen, now).compareTo(REMOVE_AFTER) < 0) {
      target.sample = new PoolSample(0, 0, target.sample.max());
      return false;
    }
    target.meters.forEach(registry::remove);
    return true;
  }

  private class Target {

    private final List<Meter> meters = new ArrayList<>();

    private volatile PoolSample sample = new PoolSample(0, 0, 0);

    private Instant lastSeen = Instant.MIN;

    Target(String name) {
      register(name, "leased", "Connections in use", PoolSample::leased);
      register(name, "pending", "Requests waiting for a connection", PoolSample::pending);
      register(name, "max", "Connection limit for the route", PoolSample::max);
    }

    void seen(PoolSample latest, Instant now) {
      sample = latest;
      lastSeen = now;
    }

    private void register(
        String target, String name, String description, ToIntFunction<PoolSample> value) {
      meters.add(
          Gauge.builder("http.client.pool.route." + name, this, t -> value.applyAsInt(t.sample))
              .description(description)
              .tag("target", target)
              .strongReference(true)
              .register(registry));
    }
  }
}
