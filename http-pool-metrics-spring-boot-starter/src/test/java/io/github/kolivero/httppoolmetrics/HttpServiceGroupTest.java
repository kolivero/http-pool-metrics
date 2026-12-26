package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.registry.ImportHttpServices;

class HttpServiceGroupTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  MetricsAutoConfiguration.class,
                  SimpleMetricsExportAutoConfiguration.class,
                  CompositeMeterRegistryAutoConfiguration.class,
                  HttpClientAutoConfiguration.class,
                  ImperativeHttpClientAutoConfiguration.class,
                  HttpServiceClientPropertiesAutoConfiguration.class,
                  RestClientAutoConfiguration.class,
                  HttpServiceClientAutoConfiguration.class,
                  HttpPoolMetricsAutoConfiguration.class))
          .withUserConfiguration(TwoGroups.class);

  @Test
  @DisplayName(
      "Given two HTTP service groups calling different hosts, when requests are in flight, "
          + "then there is a target for each")
  void showsOneTargetForEachServiceGroup() {
    try (var first = new SlowServer();
        var second = new SlowServer()) {
      contextRunner
          .withPropertyValues(
              "spring.http.serviceclient.orders.base-url=http://localhost:" + first.port(),
              "spring.http.serviceclient.stock.base-url=http://localhost:" + second.port())
          .run(context -> {
            var orders = context.getBean(OrderClient.class);
            var stock = context.getBean(StockClient.class);
            var meters = context.getBean(MeterRegistry.class);
            try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
              // Released even on failure, or closing the callers would wait for ever.
              try {
                callers.submit(orders::order);
                callers.submit(stock::stock);
                callers.submit(stock::stock);

                await()
                    .untilAsserted(() -> {
                      assertThat(leased(meters, "localhost:" + first.port())).isEqualTo(1);
                      assertThat(leased(meters, "localhost:" + second.port())).isEqualTo(2);
                    });
              } finally {
                first.release();
                second.release();
              }
            }
          });
    }
  }

  private static double leased(MeterRegistry meters, String target) {
    Gauge gauge = meters.find("http.client.pool.route.leased").tag("target", target).gauge();
    return gauge == null ? Double.NaN : gauge.value();
  }

  interface OrderClient {

    @GetExchange("/order")
    void order();
  }

  interface StockClient {

    @GetExchange("/stock")
    void stock();
  }

  @Configuration(proxyBeanMethods = false)
  @ImportHttpServices(group = "orders", types = OrderClient.class)
  @ImportHttpServices(group = "stock", types = StockClient.class)
  static class TwoGroups {}
}
