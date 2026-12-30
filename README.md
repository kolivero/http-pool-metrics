# http-pool-metrics

A Spring Boot starter that shows which downstream host is exhausting your app's HTTP connection pool.

**Not released yet.** To try it, install it into your local Maven repository, as described below.

## The problem

When an Apache HttpClient 5 connection pool runs out, requests queue inside your app. The downstream service looks healthy, because it answers each request as fast as ever, while your callers see slow responses. The defaults make this easy to hit: 5 connections per host and 25 in total.

The demo in this repository has 50 callers and a downstream that takes 200 ms:

![Grafana dashboard: with a limit of 5, callers wait 2 s and 45 requests are pending; with a limit of 50, callers wait 0.2 s. The downstream stays at 0.2 s.](docs/dashboard.png)

On the left of each graph the limit is 5 and callers wait 2 seconds. On the right it is 50 and they wait 0.2 seconds. The downstream never changes.

This starter reports, for each downstream host, the connections in use, the requests waiting and the limit. It needs no code changes.

## Requirements

- Java 21
- Spring Boot 4.1 or later (tested with 4.1.4 and 4.2.1). Boot 4.0 is not supported.
- Apache HttpClient 5 and Micrometer
- HTTP clients built by Spring Boot: an injected `RestClient.Builder` or `RestTemplateBuilder`, or an HTTP service group that uses `RestClient`

## Quick start

1. Clone this repository and install the starter:

   ```bash
   ./gradlew publishToMavenLocal
   ```

2. Add it to your application, along with HttpClient 5 and a meter registry. The versions below come from Spring Boot, so this assumes your build already applies Boot's dependency management, as a project from [start.spring.io](https://start.spring.io) does. With Gradle:

   ```kotlin
   repositories {
       mavenLocal()
       mavenCentral()
   }

   dependencies {
       implementation("io.github.kolivero:http-pool-metrics-spring-boot-starter:0.1.0-SNAPSHOT")

       implementation("org.springframework.boot:spring-boot-starter-webmvc")
       implementation("org.springframework.boot:spring-boot-starter-restclient")
       implementation("org.apache.httpcomponents.client5:httpclient5")
       implementation("org.springframework.boot:spring-boot-starter-actuator")
       implementation("io.micrometer:micrometer-registry-prometheus")
   }
   ```

3. Expose the Prometheus endpoint in `application.yaml`:

   ```yaml
   management:
     endpoints:
       web:
         exposure:
           include: health,prometheus
   ```

4. Call a downstream service through a client that Boot builds, then open `/actuator/prometheus`. For example, with 50 requests in flight to one host:

   ```
   http_client_pool_route_leased{target="downstream:8081"} 5.0
   http_client_pool_route_max{target="downstream:8081"} 5.0
   http_client_pool_route_pending{target="downstream:8081"} 45.0
   ```

   A host appears once your application has called it.

## Metrics

All three are gauges with one tag, `target`, which is `host:port`.

| Micrometer name | Meaning |
|---|---|
| `http.client.pool.route.leased` | Connections in use |
| `http.client.pool.route.pending` | Requests waiting for a connection |
| `http.client.pool.route.max` | Per-route limit |

- Pools that call the same host are added together.
- When no pool holds a connection to a host any more, `leased` and `pending` read 0. After 10 minutes its gauges are removed.
- At most 100 hosts are tracked. Any others are added together under `target="other"`.

The first time requests queue for a host, the log also says which limit was reached:

```
Requests are waiting for a connection to localhost:8081: the per-route limit of 5 is reached (5 in use, 45 waiting). This is logged once for each target.
```

## Alerting

Alert on waiting requests, not on connections in use. A busy pool with nobody waiting is fine.

```yaml
groups:
  - name: http-client-pool
    rules:
      - alert: HttpConnectionPoolExhausted
        expr: max by (job, instance, target) (http_client_pool_route_pending) > 0
        for: 5m
        annotations:
          summary: "Requests to {{ $labels.target }} are waiting for a connection"
```

## Raising the limit

The starter only reports. To raise a limit, customize the clients that Boot builds:

```java
@Bean
ClientHttpRequestFactoryBuilderCustomizer<HttpComponentsClientHttpRequestFactoryBuilder> poolLimits() {
    return builder -> builder.withConnectionManagerCustomizer(
            pool -> pool.setMaxConnPerRoute(20).setMaxConnTotal(100));
}
```

Set both: the total limit of 25 still applies when only the per-route limit is raised. Limits apply to each app instance, so 10 replicas with 20 connections each can open 200 connections to one downstream.

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `http-pool-metrics.enabled` | `true` | Set to `false` to turn the starter off |

The starter also stays off without HttpClient 5 on the classpath, or without a single or primary `MeterRegistry`.

## Known limits

- **Short queues are missed.** The pools are read once a second.
- **Only clients built through Boot's request factory builder are seen.** Missed are clients you build yourself (for example with `HttpClients.custom()`), and all clients if you define your own `ClientHttpRequestFactoryBuilder` bean.
- **A pool set on an injected builder is missed.** If your code injects Boot's `ClientHttpRequestFactoryBuilder` and then sets its own connection manager on it, the starter watches the pool that was replaced. Set the pool in a `ClientHttpRequestFactoryBuilderCustomizer` bean instead.
- **Classic client only.** The async client, `WebClient` and the JDK client are not covered.
- **A sum can hide a full pool.** With two pools to one host, 5 of 10 in use may mean that one of them is full. `pending` still shows it.
- **`target` is what the client connects to.** If you call pods by IP address, each IP is a target. Services behind one gateway share a target, and also share its limit.
- **It relies on an internal method.** `HttpClientBuilder.getConnManager()` is marked `@Internal`, so an HttpClient upgrade could change it. If that happens, the starter logs a warning and the metrics go missing; requests are not affected.

Reading a pool takes its lock. With one downstream host under the demo load, a check took 0.3 ms at the median and under 1 ms at worst (Apple M4). The cost with many hosts has not been measured.

## Compared with other options

**Apache's `httpclient5-observation`** has `ConnPoolMeters`, which you bind to each client builder yourself. It reports the pool's total leased, available and pending connections. It has no per-host numbers and no limit. It also needs a distinct tag for each pool: Spring Boot creates a pool for every injected `RestClient.Builder`, and when two pools register the same name and tags, Micrometer keeps only the first. In a test with two pools, the gauge read 0 while 15 requests waited in the second one.

It is the better choice if you want pool totals, async client support, or a library maintained by Apache.

**Spring Boot** has no built-in pool metrics. Support is tracked in [spring-boot#44643](https://github.com/spring-projects/spring-boot/issues/44643), which was open and awaiting design work on 30 December 2026. If Boot ships what you need, use that.

## Demo

With [just](https://github.com/casey/just) and Docker:

```bash
just up          # apps, Prometheus and Grafana: http://localhost:3000/d/http-pool-metrics
just limit 50    # restart the caller with a bigger pool
just down
```

The demo also loads the alert above, with a wait of 30 seconds instead of 5 minutes. See it fire at http://localhost:9090/alerts, and clear after `just limit 50`. There is no Alertmanager, so no notification is sent.

To run it in a local Kubernetes cluster, with [kind](https://kind.sigs.k8s.io) and `kubectl`:

```bash
just k8s-up
just k8s-metrics
just k8s-down
```

## Build

```bash
./gradlew build           # compile, test and check formatting
./gradlew spotlessApply   # fix formatting
```

## License

[MIT](LICENSE)
