package io.github.kolivero.httppoolmetrics;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings for the connection pool metrics. */
@ConfigurationProperties("http-pool-metrics")
class HttpPoolMetricsProperties {

  /** Whether to publish connection pool metrics for each host. */
  private boolean enabled = true;

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }
}
