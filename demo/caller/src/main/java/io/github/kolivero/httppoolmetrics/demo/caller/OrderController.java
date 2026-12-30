package io.github.kolivero.httppoolmetrics.demo.caller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@RestController
class OrderController {

  private final RestClient downstream;

  OrderController(RestClient.Builder builder, @Value("${demo.downstream-url}") String url) {
    this.downstream = builder.baseUrl(url).build();
  }

  @GetMapping("/orders")
  String orders() {
    return downstream.get().uri("/price").retrieve().body(String.class);
  }
}
