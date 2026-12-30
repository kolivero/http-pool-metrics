compose := "docker compose -f demo/compose.yaml"

# List the available commands
default:
    @just --list

# Build, test and check formatting
build:
    ./gradlew build

# Run the tests; extra arguments go to Gradle, such as: just test --tests '*PoolSamplerTest'
test *args:
    ./gradlew test {{ args }}

# Fix formatting
format:
    ./gradlew spotlessApply

# Start the demo with Prometheus and Grafana; `just down` stops it
up:
    {{ compose }} up --build --detach --wait
    @echo "Dashboard: http://localhost:3000/d/http-pool-metrics"

# Restart the caller with another pool limit, such as: just limit 50
limit connections:
    DEMO_MAX_CONNECTIONS_PER_ROUTE={{ connections }} {{ compose }} up --detach --wait --no-deps caller

# Follow the logs of the demo
logs:
    {{ compose }} logs --follow

# Stop the demo and remove its containers
down:
    {{ compose }} down
