compose := "docker compose -f demo/compose.yaml"
cluster := "http-pool-metrics"
kubectl := "kubectl --context kind-" + cluster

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

# Run the demo in a local Kubernetes cluster, with the downstream behind a Service
k8s-up:
    kind get clusters --quiet | grep -qx {{ cluster }} || kind create cluster --name {{ cluster }} --wait 2m
    {{ compose }} build caller downstream
    kind load docker-image --name {{ cluster }} http-pool-metrics-demo-caller:latest http-pool-metrics-demo-downstream:latest
    {{ kubectl }} apply -f demo/k8s/demo.yaml
    {{ kubectl }} rollout restart deployment
    {{ kubectl }} rollout status deployment/downstream --timeout 2m
    {{ kubectl }} rollout status deployment/caller --timeout 2m

# Show the pool metrics of every caller pod
k8s-metrics:
    #!/usr/bin/env bash
    set -euo pipefail
    for pod in $({{ kubectl }} get pods -l app=caller --field-selector status.phase=Running -o name); do
        echo "$pod"
        {{ kubectl }} get --raw "/api/v1/namespaces/default/pods/${pod#pod/}:8080/proxy/actuator/prometheus" |
            grep '^http_client_pool'
    done

# Delete the local cluster
k8s-down:
    kind delete cluster --name {{ cluster }}
