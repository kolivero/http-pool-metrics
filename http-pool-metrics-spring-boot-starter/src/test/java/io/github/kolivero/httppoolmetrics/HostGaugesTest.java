package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class HostGaugesTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

  private final MutableClock clock = new MutableClock();

  private final HostGauges gauges = new HostGauges(registry, clock);

  @Test
  @DisplayName(
      "Given samples for two targets, when the gauges are updated, then each target has leased, pending and max gauges")
  void showsThreeGaugesForEachTarget() {
    gauges.update(Map.of("a:80", new PoolSample(5, 15, 5), "b:443", new PoolSample(1, 0, 10)));

    assertGauges("a:80", 5, 15, 5);
    assertGauges("b:443", 1, 0, 10);
  }

  @Test
  @DisplayName(
      "Given a target with gauges, when a newer sample arrives, then the gauges show the newer values")
  void followsTheLatestSample() {
    gauges.update(Map.of("a:80", new PoolSample(5, 15, 5)));
    gauges.update(Map.of("a:80", new PoolSample(2, 0, 50)));

    assertGauges("a:80", 2, 0, 50);
  }

  @Test
  @DisplayName(
      "Given a target with gauges, when it is absent from an update, then leased and pending read 0 and max keeps its value")
  void anAbsentTargetReadsZeroAndKeepsItsLimit() {
    gauges.update(Map.of("a:80", new PoolSample(5, 15, 5)));
    gauges.update(Map.of());

    assertGauges("a:80", 0, 0, 5);
  }

  @Test
  @DisplayName(
      "Given an absent target, when ten minutes have passed, then its gauges are removed and not before")
  void removesATargetThatHasBeenAbsentForTenMinutes() {
    gauges.update(Map.of("a:80", new PoolSample(5, 15, 5)));

    clock.advance(Duration.ofMinutes(10).minusSeconds(1));
    gauges.update(Map.of());
    assertGauges("a:80", 0, 0, 5);

    clock.advance(Duration.ofSeconds(1));
    gauges.update(Map.of());
    assertThat(registry.getMeters()).isEmpty();
  }

  @Test
  @DisplayName(
      "Given a target that returned after nine minutes, when it is absent nine minutes later, then its gauges remain")
  void aTargetThatReturnsStartsItsTenMinutesAgain() {
    gauges.update(Map.of("a:80", new PoolSample(1, 0, 5)));
    clock.advance(Duration.ofMinutes(9));
    gauges.update(Map.of("a:80", new PoolSample(2, 0, 5)));
    clock.advance(Duration.ofMinutes(9));
    gauges.update(Map.of());

    assertGauges("a:80", 0, 0, 5);
  }

  @Test
  @DisplayName(
      "Given 100 targets with gauges, when two more appear, then they are summed under other")
  void sumsTargetsPastTheFirstHundredUnderOther() {
    var samples = hosts(100);
    gauges.update(samples);
    samples.put("late-1:80", new PoolSample(2, 3, 5));
    samples.put("late-2:80", new PoolSample(1, 1, 5));

    gauges.update(samples);

    assertThat(targets()).hasSize(101).doesNotContain("late-1:80", "late-2:80");
    assertGauges("other", 3, 4, 10);
    assertGauges("host-0:80", 1, 0, 5);
  }

  @Test
  @DisplayName(
      "Given 100 targets with gauges, when one is removed and a new one appears, then the new one gets its own gauges")
  void aRemovedTargetFreesItsPlace() {
    gauges.update(hosts(100));
    var samples = hosts(100);
    samples.remove("host-0:80");
    samples.put("late:80", new PoolSample(2, 3, 5));
    clock.advance(Duration.ofMinutes(10));

    gauges.update(samples);

    assertThat(targets()).hasSize(100).contains("late:80").doesNotContain("host-0:80", "other");
  }

  @Test
  @DisplayName(
      "Given more than 100 targets, when the gauges are updated twice, then reaching the cap is logged once")
  void logsReachingTheCapOnce(CapturedOutput output) {
    gauges.update(hosts(101));
    gauges.update(hosts(102));

    assertThat(output).containsOnlyOnce("More than 100 targets");
  }

  private static Map<String, PoolSample> hosts(int count) {
    Map<String, PoolSample> samples = new LinkedHashMap<>();
    for (int i = 0; i < count; i++) {
      samples.put("host-" + i + ":80", new PoolSample(1, 0, 5));
    }
    return samples;
  }

  private void assertGauges(String target, int leased, int pending, int max) {
    assertThat(value("leased", target)).isEqualTo(leased);
    assertThat(value("pending", target)).isEqualTo(pending);
    assertThat(value("max", target)).isEqualTo(max);
  }

  private double value(String name, String target) {
    Gauge gauge = registry.get("http.client.pool.route." + name).tag("target", target).gauge();
    return gauge.value();
  }

  private java.util.List<String> targets() {
    return registry.find("http.client.pool.route.leased").gauges().stream()
        .map(gauge -> gauge.getId().getTag("target"))
        .toList();
  }

  private static class MutableClock extends Clock {

    private Instant now = Instant.EPOCH;

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
