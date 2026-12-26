package io.github.kolivero.httppoolmetrics;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.context.SmartLifecycle;

/** Checks the pools once a second on a daemon thread of its own, while the context runs. */
class PoolMonitor implements SmartLifecycle {

  private static final Log logger = LogFactory.getLog(PoolMonitor.class);

  private final PoolRegistry registry;

  private final PoolSampler sampler = new PoolSampler();

  private final HostGauges gauges;

  private final QueueWarning warning;

  private final AtomicBoolean failureLogged = new AtomicBoolean();

  private ScheduledExecutorService executor;

  PoolMonitor(PoolRegistry registry, HostGauges gauges, QueueWarning warning) {
    this.registry = registry;
    this.gauges = gauges;
    this.warning = warning;
  }

  /** One check. It never throws, because a scheduled task that throws is not run again. */
  synchronized void check() {
    try {
      List<PoolReading> readings = sampler.read(registry.pools());
      gauges.update(PoolSampler.sum(readings));
      warning.check(readings);
    } catch (RuntimeException | LinkageError ex) {
      if (failureLogged.compareAndSet(false, true)) {
        logger.warn("Could not update connection pool metrics.", ex);
      }
    }
  }

  @Override
  public synchronized void start() {
    if (executor == null) {
      executor =
          Executors.newSingleThreadScheduledExecutor(
              Thread.ofPlatform().name("http-pool-metrics").daemon().factory());
      executor.scheduleWithFixedDelay(this::check, 1, 1, TimeUnit.SECONDS);
    }
  }

  @Override
  public synchronized void stop() {
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
  }

  @Override
  public synchronized boolean isRunning() {
    return executor != null;
  }
}
