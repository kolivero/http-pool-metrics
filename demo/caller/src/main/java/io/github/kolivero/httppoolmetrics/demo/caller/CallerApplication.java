package io.github.kolivero.httppoolmetrics.demo.caller;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.http.client.HttpComponentsClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.autoconfigure.ClientHttpRequestFactoryBuilderCustomizer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;

/** Calls a slow downstream through a small connection pool, to show what starvation looks like. */
@SpringBootApplication
public class CallerApplication {

  public static void main(String[] args) {
    SpringApplication.run(CallerApplication.class, args);
  }

  /** Sets the pool limit. The starter needs none of this; it only makes the demo adjustable. */
  @Bean
  ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder>
      poolLimit(@Value("${demo.max-connections-per-route}") int limit) {
    return builder ->
        builder.withConnectionManagerCustomizer(
            // HttpClient also limits the whole pool, to 25 unless told otherwise.
            pool -> pool.setMaxConnPerRoute(limit).setMaxConnTotal(Math.max(limit, 25)));
  }

  @Bean
  ApplicationListener<ApplicationReadyEvent> startLoad(@Value("${demo.callers}") int callers) {
    return event -> {
      var context = event.getApplicationContext();
      var port = context.getEnvironment().getProperty("local.server.port");
      var loop = new LoadLoop(URI.create("http://localhost:" + port + "/orders"), callers);
      context.addApplicationListener(
          (ApplicationListener<ContextClosedEvent>) closed -> loop.close());
    };
  }
}
