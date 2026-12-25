# http-pool-metrics

A Spring Boot starter that shows which downstream host is exhausting your app's HTTP connection pool.

**Work in progress.** Nothing is released yet.

When an Apache HttpClient 5 connection pool runs out, requests queue inside your app. The downstream service looks healthy while your callers see slow responses. This starter will report, for each downstream host, the connections in use, the requests waiting and the limit, with no code changes.

## Requirements

- Java 21
- Spring Boot 4.1 or later
- Apache HttpClient 5 and Micrometer

## Build

```bash
./gradlew build           # compile, test and check formatting
./gradlew spotlessApply   # fix formatting
```

## License

[MIT](LICENSE)
