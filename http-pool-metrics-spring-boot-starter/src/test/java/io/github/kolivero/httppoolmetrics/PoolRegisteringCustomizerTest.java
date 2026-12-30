package io.github.kolivero.httppoolmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.function.Consumer;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.io.HttpClientConnectionManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

class PoolRegisteringCustomizerTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  HttpClientAutoConfiguration.class,
                  ImperativeHttpClientAutoConfiguration.class,
                  RestClientAutoConfiguration.class,
                  RegisteringConfiguration.class));

  @Test
  @DisplayName("Given two injected builders, when they are created, then two pools are registered")
  void registersOnePoolForEachInjectedBuilder() {
    contextRunner.run(context -> {
      context.getBean(RestClient.Builder.class);
      context.getBean(RestClient.Builder.class);

      assertThat(context.getBean(PoolRegistry.class).pools()).hasSize(2);
    });
  }

  @Test
  @DisplayName(
      "Given a team's own shared pool, when two builders use it, then it is registered once")
  void registersATeamsOwnPoolAndCountsItOnceWhenShared() {
    contextRunner
        .withUserConfiguration(OwnPoolConfiguration.class)
        .run(context -> {
          context.getBean(RestClient.Builder.class);
          context.getBean(RestClient.Builder.class);

          assertThat(context.getBean(PoolRegistry.class).pools())
              .containsExactly(context.getBean(PoolingHttpClientConnectionManager.class));
        });
  }

  @Test
  @DisplayName("Given a registrar that throws, when a client is built, then the build succeeds")
  void aFailingRegistrationDoesNotStopTheClientBeingBuilt() {
    Consumer<HttpClientConnectionManager> failing =
        manager -> {
          throw new IllegalStateException("boom");
        };
    var builder =
        new PoolRegisteringCustomizer(failing)
            .customize(
                org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
                    .httpComponents());

    assertThatCode(builder::build).doesNotThrowAnyException();
  }

  /** Fails clearly if an HttpClient upgrade changes this {@code @Internal} method. */
  @Test
  @DisplayName(
      "Given a builder with a pool, when its manager is asked for, then the pool is returned")
  void httpClientStillExposesTheConnectionManagerOfABuilder() {
    try (var pool = new PoolingHttpClientConnectionManager()) {
      var builder = HttpClientBuilder.create().setConnectionManager(pool);

      assertThat(builder.getConnManager()).isSameAs(pool);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class RegisteringConfiguration {

    @Bean
    PoolRegistry poolRegistry() {
      return new PoolRegistry();
    }

    @Bean
    PoolRegisteringCustomizer poolRegisteringCustomizer(PoolRegistry registry) {
      return new PoolRegisteringCustomizer(registry::register);
    }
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
