package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class PoolMonitorTest {

  @Test
  @DisplayName(
      "Given a meter registry that fails, when the pools are checked twice, "
          + "then nothing is thrown and the failure is logged once")
  void aFailingCheckIsLoggedOnceAndNotThrown(CapturedOutput output) throws Exception {
    var meters = new SimpleMeterRegistry();
    meters
        .config()
        .meterFilter(
            new MeterFilter() {
              @Override
              public Meter.Id map(Meter.Id id) {
                throw new IllegalStateException("boom");
              }
            });
    var registry = new PoolRegistry();
    try (var pool = new PoolingHttpClientConnectionManager();
        var server = new SlowServer()) {
      registry.register(pool);
      PoolTestCalls.holdOneConnection(pool, server);
      var monitor =
          new PoolMonitor(
              registry,
              new HostGauges(meters, Clock.systemUTC()),
              new QueueWarning(Clock.systemUTC()));

      assertThatCode(
              () -> {
                monitor.check();
                monitor.check();
              })
          .doesNotThrowAnyException();

      assertThat(output).containsOnlyOnce("Could not update connection pool metrics");
      server.release();
    }
  }
}
