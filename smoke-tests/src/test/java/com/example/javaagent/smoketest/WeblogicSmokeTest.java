/*
 * Licensed to Elasticsearch B.V. under one or more contributor
 * license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright
 * ownership. Elasticsearch B.V. licenses this file to you under
 * the Apache License, Version 2.0 (the "License"); you may
 * not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package com.example.javaagent.smoketest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.trace.v1.Span;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * Starts two WebLogic servers with the agent, the first one calls a remote EJB of the second one
 * with the T3 protocol.
 *
 * <p>The Oracle WebLogic images require an authenticated Oracle Container Registry login and
 * license acceptance, they are never pulled automatically and the test is skipped when the image is
 * not available locally, unless {@code -Dio.opentelemetry.smoketest.weblogic.enabled=true} is set.
 */
public class WeblogicSmokeTest extends SmokeTest {

  // the test application uses the jakarta namespace, which requires WebLogic 15+
  private static final String IMAGE =
      "container-registry.oracle.com/middleware/weblogic:15.1.1.0-generic-jdk21-ol8";

  private static final int PORT = 7001;

  private static final String SECOND_HOST = "weblogic-second";

  private static GenericContainer<?> first = null;
  private static GenericContainer<?> second = null;

  private static Path testAppWar = null;

  @BeforeAll
  static void checkWeblogicImage() {
    // when explicitly enabled, the test must fail if the image is not available
    assumeTrue(
        Boolean.getBoolean("io.opentelemetry.smoketest.weblogic.enabled")
            || isImageAvailableLocally(IMAGE),
        "Skipping WebLogic smoke test because "
            + IMAGE
            + " is not pulled locally (pull it or pass"
            + " -Dio.opentelemetry.smoketest.weblogic.enabled=true)");

    String envPath = System.getProperty("io.opentelemetry.smoketest.agent.testAppWeblogicWar.path");
    assertThat(envPath).describedAs("missing WebLogic test war file").isNotNull();
    testAppWar = Path.of(envPath);
    assertThat(testAppWar).isRegularFile();
    assertThat(testAppWar.getFileName().toString()).endsWith(".war");
  }

  @AfterAll
  static void stopWeblogic() {
    if (first != null) {
      first.close();
    }
    if (second != null) {
      second.close();
    }
  }

  private static boolean isImageAvailableLocally(String image) {
    try {
      DockerClientFactory.instance().client().inspectImageCmd(image).exec();
      return true;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  @Test
  void callRemoteEjbWithT3() {
    startInstances();

    // each JVM is identified by its start time
    String firstId = httpGet(first, "/app/jvm");
    String secondId = httpGet(second, "/app/jvm");
    assertThat(firstId).isNotEmpty().isNotEqualTo(secondId);

    // the first instance calls the remote EJB deployed on the second instance
    String response = callSecondFromFirst("hello");
    assertThat(response)
        .describedAs("response must come from the second instance")
        .isEqualTo("echo from JVM started at " + secondId + ": hello");
  }

  @Test
  @Disabled("T3 protocol is not supported yet, there is no distributed trace")
  void distributedTraceWithT3() {
    startInstances();

    callSecondFromFirst("traced");

    // the call to the first instance and the remote EJB call on the second instance must be part of
    // the same trace
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () -> {
              List<ServiceSpan> spans = exportedSpans();

              ServiceSpan httpCall =
                  spans.stream()
                      .filter(s -> s.service.equals("weblogic-first"))
                      .filter(s -> s.span.getKind() == Span.SpanKind.SPAN_KIND_SERVER)
                      .filter(s -> s.span.getName().equals("GET /app/call"))
                      .findFirst()
                      .orElseThrow(() -> new AssertionError("missing HTTP server span"));

              List<ServiceSpan> trace =
                  spans.stream()
                      .filter(s -> s.span.getTraceId().equals(httpCall.span.getTraceId()))
                      .collect(Collectors.toList());

              // client span on the first instance, for the remote call
              List<ServiceSpan> clientSpans =
                  trace.stream()
                      .filter(s -> s.service.equals("weblogic-first"))
                      .filter(s -> s.span.getKind() == Span.SpanKind.SPAN_KIND_CLIENT)
                      .collect(Collectors.toList());
              assertThat(clientSpans)
                  .describedAs("client span for the T3 call on the first instance")
                  .isNotEmpty();

              // server span on the second instance, child of the client span
              assertThat(trace)
                  .describedAs("server span for the T3 call on the second instance")
                  .anyMatch(
                      s ->
                          s.service.equals("weblogic-second")
                              && s.span.getKind() == Span.SpanKind.SPAN_KIND_SERVER
                              && clientSpans.stream()
                                  .anyMatch(
                                      c -> c.span.getSpanId().equals(s.span.getParentSpanId())));
            });
  }

  private static void startInstances() {
    if (first == null) {
      first = startWeblogic("weblogic-first", "weblogic-first");
    }
    if (second == null) {
      second = startWeblogic("weblogic-second", SECOND_HOST);
    }
  }

  private String callSecondFromFirst(String message) {
    return httpGet(first, "/app/call?url=t3://" + SECOND_HOST + ":" + PORT + "&message=" + message);
  }

  private static class ServiceSpan {
    private final String service;
    private final Span span;

    private ServiceSpan(String service, Span span) {
      this.service = service;
      this.span = span;
    }
  }

  private List<ServiceSpan> exportedSpans() {
    List<ServiceSpan> result = new ArrayList<>();
    for (ExportTraceServiceRequest request : waitForTraces()) {
      request
          .getResourceSpansList()
          .forEach(
              resourceSpans -> {
                String service =
                    resourceSpans.getResource().getAttributesList().stream()
                        .filter(kv -> kv.getKey().equals("service.name"))
                        .map(kv -> kv.getValue().getStringValue())
                        .findFirst()
                        .orElse("");
                resourceSpans
                    .getScopeSpansList()
                    .forEach(
                        scopeSpans ->
                            scopeSpans
                                .getSpansList()
                                .forEach(span -> result.add(new ServiceSpan(service, span))));
              });
    }
    return result;
  }

  private static GenericContainer<?> startWeblogic(String serviceName, String hostAlias) {
    return testTarget(IMAGE)
        .withBaseEnvironmentVariables(true)
        .customize(
            container ->
                container
                    .withNetworkAliases(hostAlias)
                    .withEnv("OTEL_SERVICE_NAME", serviceName)
                    .withEnv("PRODUCTION_MODE", "dev")
                    .withEnv("ADMINISTRATION_PORT_ENABLED", "false")
                    .withExposedPorts(PORT)
                    .withCopyFileToContainer(
                        MountableFile.forClasspathResource("weblogic/domain.properties"),
                        "/u01/oracle/properties/domain.properties")
                    .withCopyFileToContainer(
                        MountableFile.forClasspathResource("weblogic/create-wls-domain.py"),
                        "/u01/oracle/create-wls-domain.py")
                    .withCopyFileToContainer(
                        MountableFile.forClasspathResource("weblogic/start-wls-test.sh", 0755),
                        "/u01/oracle/start-wls-test.sh")
                    .withCopyFileToContainer(
                        MountableFile.forHostPath(testAppWar), "/u01/oracle/app.war")
                    .withCommand("/u01/oracle/start-wls-test.sh")
                    .waitingFor(
                        Wait.forLogMessage(".*The server started in RUNNING mode.*", 1)
                            .withStartupTimeout(Duration.ofMinutes(4))))
        .start();
  }

  private String httpGet(GenericContainer<?> target, String path) {
    AtomicReference<String> body = new AtomicReference<>();
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () ->
                doRequest(
                    getUrl(target, path, PORT),
                    response -> {
                      assertThat(response.code()).isEqualTo(200);
                      assertThat(response.body()).isNotNull();
                      body.set(response.body().string());
                    }));
    return body.get();
  }
}
