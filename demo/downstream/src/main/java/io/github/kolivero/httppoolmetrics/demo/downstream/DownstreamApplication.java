package io.github.kolivero.httppoolmetrics.demo.downstream;

import java.time.Duration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** A healthy but slow service: every answer takes 200 ms. */
@SpringBootApplication
public class DownstreamApplication {

  public static void main(String[] args) {
    SpringApplication.run(DownstreamApplication.class, args);
  }

  @RestController
  static class PriceController {

    @GetMapping("/price")
    String price() throws InterruptedException {
      Thread.sleep(Duration.ofMillis(200));
      return "42";
    }
  }
}
