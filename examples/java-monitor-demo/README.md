# Java monitoring example

A small Spring Boot app instrumented with the Elastic Distribution of OpenTelemetry (EDOT) Java agent. It exposes a normal endpoint, an artificially slow one, and one that fails until you fix it, plus a background job that logs on a timer. That's enough traffic to see traces, metrics, and logs together in one place, and to practice finding and fixing a real failure using the data.

This example is the companion app for the [Monitor a Java application](https://www.elastic.co/docs/solutions/observability/get-started/other-tutorials/tutorial-monitor-java-application) tutorial, which walks through sending its data to Elastic and diagnosing the failure end-to-end. Use this README if you just want to build and run the app on its own.

## Prerequisites

- JDK 17 or later.
- `curl` and `bash`, for downloading the agent and generating traffic.
- Docker (optional), only for [Run with Docker](#run-with-docker).

Run all commands from the `examples/java-monitor-demo` directory.

## Build

```bash
./gradlew bootJar
```

This produces `build/libs/java-monitor-demo-1.0.0.jar`.

## Install the EDOT Java agent

Download the agent jar from Maven Central. Replace `<version>` with the [latest release](https://github.com/elastic/elastic-otel-java/releases/latest) number, without the leading `v` (for example, `1.14.0`):

```bash
curl -L -O https://repo1.maven.org/maven2/co/elastic/otel/elastic-otel-javaagent/<version>/elastic-otel-javaagent-<version>.jar
```

## Run

```bash
OTEL_SERVICE_NAME=java-monitor-demo \
  java -javaagent:./elastic-otel-javaagent-<version>.jar -jar build/libs/java-monitor-demo-1.0.0.jar
```

The app listens on `http://localhost:8080`. Confirm it's responding:

```bash
curl "http://localhost:8080/greeting?item=mug"
```

By default, the agent sends data over OTLP/HTTP to `localhost:4318`. If an OTLP collector is already listening there (for example, an Elastic Agent configured as an OTel Collector, or a local OpenTelemetry Collector), no further configuration is needed. Otherwise, set `OTEL_EXPORTER_OTLP_ENDPOINT` to point at your collector or Elastic endpoint. Sending directly to an Elastic endpoint also requires an API key:

```bash
OTEL_SERVICE_NAME=java-monitor-demo \
OTEL_EXPORTER_OTLP_ENDPOINT=https://<your-elastic-otlp-endpoint> \
OTEL_EXPORTER_OTLP_HEADERS="Authorization=ApiKey <your-api-key>" \
  java -javaagent:./elastic-otel-javaagent-<version>.jar -jar build/libs/java-monitor-demo-1.0.0.jar
```

If nothing is listening at the configured endpoint, the app still works normally, but the agent periodically logs export errors. This is expected.

## Endpoints

- `GET /greeting?item=mug`: a normal request. Returns the item's stock level.
- `GET /slow?item=mug`: simulates a slow downstream warehouse lookup (0.8-3s). Good for seeing latency in a trace.
- `GET /error?item=mug`: simulates calling a pricing service. Fails with `503` until you fix it (see below).

Items available: `mug`, `t-shirt`, `sticker-pack`.

## Generate traffic

In a second terminal, while the app is running:

```bash
# optionally pass host:port as argument
# ./scripts/generate-traffic.sh localhost:8080
./scripts/generate-traffic.sh
```

Defaults to `localhost:8080` and sends a steady mix of normal, slow, and failing requests every couple of seconds. Stop it with `Ctrl+C`.

## Fix the failure

`/error` returns `503` by default: the simulated pricing service is disabled. To learn how to diagnose this from traces, metrics, and logs, follow the [tutorial](https://www.elastic.co/docs/solutions/observability/get-started/other-tutorials/tutorial-monitor-java-application). To apply the fix, stop the app, then restart it with `PRICING_SERVICE_ENABLED=true`. If you're sending to a remote endpoint, carry `OTEL_EXPORTER_OTLP_ENDPOINT` and `OTEL_EXPORTER_OTLP_HEADERS` over to this restart too, otherwise telemetry falls back to `localhost`:

```bash
OTEL_SERVICE_NAME=java-monitor-demo \
PRICING_SERVICE_ENABLED=true \
  java -javaagent:./elastic-otel-javaagent-<version>.jar -jar build/libs/java-monitor-demo-1.0.0.jar
```

`/error` now returns `200` with a price. In a real app this would be a code or config fix; here it's a single environment variable so the scenario stays simple and repeatable.

## Run with Docker

Build the jar first (`./gradlew bootJar`), because the Dockerfile copies `build/libs/java-monitor-demo-1.0.0.jar` into the image. The image doesn't bundle the EDOT Java agent, so mount the agent jar you downloaded and attach it with `JAVA_TOOL_OPTIONS`:

```bash
docker build -t java-monitor-demo .
docker run -p 8080:8080 \
  --add-host=host.docker.internal:host-gateway \
  -v "$(pwd)/elastic-otel-javaagent-<version>.jar:/agent/elastic-otel-javaagent.jar:ro" \
  -e JAVA_TOOL_OPTIONS="-javaagent:/agent/elastic-otel-javaagent.jar" \
  -e OTEL_SERVICE_NAME=java-monitor-demo \
  -e OTEL_EXPORTER_OTLP_ENDPOINT=http://host.docker.internal:4318 \
  java-monitor-demo
```

The `--add-host` flag makes `host.docker.internal` resolve on Linux. Docker Desktop provides it already. The collector on the host must listen on `0.0.0.0` (not only `localhost`), because the container connects through the Docker bridge network. To apply the `/error` fix in the container, add `-e PRICING_SERVICE_ENABLED=true` to the `docker run` command.
