package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

class HttpPoolMetricsAutoConfigurationTest {

  private final ApplicationContextRunner withoutMetrics =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  HttpClientAutoConfiguration.class,
                  ImperativeHttpClientAutoConfiguration.class,
                  RestClientAutoConfiguration.class,
                  HttpPoolMetricsAutoConfiguration.class));

  private final ApplicationContextRunner contextRunner =
      withoutMetrics.withConfiguration(
          AutoConfigurations.of(
              MetricsAutoConfiguration.class,
              SimpleMetricsExportAutoConfiguration.class,
              CompositeMeterRegistryAutoConfiguration.class));

  @Test
  @DisplayName("Given the starter jar, when Boot looks for auto-configurations, then it is listed")
  void isListedForBoot() {
    assertThat(
            ImportCandidates.load(
                org.springframework.boot.autoconfigure.AutoConfiguration.class, null))
        .contains(HttpPoolMetricsAutoConfiguration.class.getName());
  }

  @Test
  @DisplayName(
      "Given HttpClient and a meter registry, when the context starts, then the monitor runs")
  void isOnByDefault() {
    contextRunner.run(
        context -> assertThat(context.getBean(PoolMonitor.class).isRunning()).isTrue());
  }

  @Test
  @DisplayName("Given enabled=false, when the context starts, then there is no monitor")
  void canBeSwitchedOff() {
    contextRunner
        .withPropertyValues("http-pool-metrics.enabled=false")
        .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PoolMonitor.class));
  }

  @Test
  @DisplayName("Given no HttpClient, when the context starts, then it starts without a monitor")
  void backsOffWithoutHttpClient() {
    contextRunner
        .withClassLoader(new FilteredClassLoader("org.apache.hc"))
        .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PoolMonitor.class));
  }

  @Test
  @DisplayName("Given no meter registry, when the context starts, then it starts without a monitor")
  void backsOffWithoutAMeterRegistry() {
    withoutMetrics.run(
        context -> assertThat(context).hasNotFailed().doesNotHaveBean(PoolMonitor.class));
  }

  @Test
  @DisplayName(
      "Given Boot set to the JDK client, when a client is built, then nothing fails or is measured")
  void doesNothingWithTheJdkClient() {
    contextRunner
        .withPropertyValues("spring.http.clients.imperative.factory=jdk")
        .run(context -> {
          context.getBean(RestClient.Builder.class).build();

          assertThat(context).hasNotFailed();
          assertThat(context.getBean(PoolRegistry.class).pools()).isEmpty();
        });
  }

  @Test
  @DisplayName("Given lazy initialization, when the context starts, then the monitor still runs")
  void runsWithLazyInitialization() {
    contextRunner
        .withInitializer(context ->
            context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()))
        .run(context -> assertThat(monitorThreads()).isPositive());
  }

  @Test
  @DisplayName("Given a running monitor, when the context closes, then its thread ends")
  void stopsWithTheContext() {
    contextRunner.run(context -> {
      await().until(() -> monitorThreads() == 1);

      context.close();

      await().until(() -> monitorThreads() == 0);
    });
  }

  @Test
  @DisplayName(
      "Given a RestClient calling a slow host, when requests queue, then the gauges show them")
  void showsTheQueueOfARestClient() {
    contextRunner.run(context -> {
      var client = context.getBean(RestClient.Builder.class).build();
      try (var server = new SlowServer();
          ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
        var url = "http://localhost:" + server.port() + "/";
        var meters = context.getBean(MeterRegistry.class);
        var target = "localhost:" + server.port();
        // Released even when an assertion fails, or closing the callers would wait for ever.
        try {
          for (int i = 0; i < 8; i++) {
            callers.submit(() -> client.get().uri(url).retrieve().toBodilessEntity());
          }
          await()
              .untilAsserted(() -> {
                assertThat(value(meters, "leased", target)).isEqualTo(5);
                assertThat(value(meters, "pending", target)).isEqualTo(3);
                assertThat(value(meters, "max", target)).isEqualTo(5);
              });
        } finally {
          server.release();
        }
      }
    });
  }

  @Test
  @DisplayName(
      "Given a team's own unordered customizer that sets a pool, when a client is built, "
          + "then that pool is watched")
  void watchesATeamsOwnPool() {
    contextRunner
        .withUserConfiguration(OwnPoolConfiguration.class)
        .run(context -> {
          context.getBean(RestClient.Builder.class);

          assertThat(context.getBean(PoolRegistry.class).pools())
              .containsExactly(context.getBean(PoolingHttpClientConnectionManager.class));
        });
  }

  // NaN until the first check has registered the gauge. An assertion on it fails and is retried.
  private static double value(MeterRegistry meters, String name, String target) {
    var gauge = meters.find("http.client.pool.route." + name).tag("target", target).gauge();
    return gauge == null ? Double.NaN : gauge.value();
  }

  private static long monitorThreads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(thread -> thread.getName().equals("http-pool-metrics"))
        .count();
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnPoolConfiguration {

    @Bean
    PoolingHttpClientConnectionManager teamPool() {
      return new PoolingHttpClientConnectionManager();
    }

    @Bean
    ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder>
        useTeamPool(PoolingHttpClientConnectionManager pool) {
      return builder ->
          builder.withHttpClientCustomizer(client -> client.setConnectionManager(pool));
    }
  }
}
