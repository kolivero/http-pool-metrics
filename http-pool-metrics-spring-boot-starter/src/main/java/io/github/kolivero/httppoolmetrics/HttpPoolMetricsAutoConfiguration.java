package io.github.kolivero.httppoolmetrics;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;

/** Publishes per-host connection pool metrics for the HttpClient 5 clients that Boot builds. */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration",
      "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration"
    })
@ConditionalOnClass(
    name = {
      "org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager",
      "io.micrometer.core.instrument.MeterRegistry",
      "org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer"
    })
@ConditionalOnProperty(name = "http-pool-metrics.enabled", matchIfMissing = true)
@ConditionalOnSingleCandidate(MeterRegistry.class)
@EnableConfigurationProperties(HttpPoolMetricsProperties.class)
class HttpPoolMetricsAutoConfiguration {

  @Bean
  PoolRegistry httpPoolRegistry() {
    return new PoolRegistry();
  }

  @Bean
  PoolRegisteringCustomizer httpPoolRegisteringCustomizer(PoolRegistry registry) {
    return new PoolRegisteringCustomizer(registry::register);
  }

  // Nothing injects the monitor, so lazy initialization would never create it.
  @Bean
  @Lazy(false)
  PoolMonitor httpPoolMonitor(PoolRegistry registry, MeterRegistry meters) {
    Clock clock = Clock.systemUTC();
    return new PoolMonitor(registry, new HostGauges(meters, clock), new QueueWarning(clock));
  }
}
