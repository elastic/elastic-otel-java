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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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

  private static final String REGISTRY = "container-registry.oracle.com/middleware/weblogic:";

  /** Tested WebLogic version, the same as the ones covered by the upstream JMX metrics tests. */
  private static final class Version {
    private final String key;
    private final String image;
    // WebLogic 15+ uses the 'jakarta' namespace, older versions the 'javax' one
    private final boolean jakarta;

    private Version(String key, String tag, boolean jakarta) {
      this.key = key;
      this.image = REGISTRY + tag;
      this.jakarta = jakarta;
    }

    private String firstService() {
      return "weblogic-first-" + key;
    }

    private String secondService() {
      return "weblogic-second-" + key;
    }

    @Override
    public String toString() {
      return image.substring(REGISTRY.length());
    }
  }

  private static Stream<Version> allVersions() {
    return Stream.of(
        new Version("12-2-1", "12.2.1.4", false),
        new Version("14-1-1", "14.1.1.0-8-ol8", false),
        new Version("14-1-2", "14.1.2.0-generic-jdk17-ol8", false),
        new Version("15-1-1", "15.1.1.0-generic-jdk21-ol8", true),
        new Version("26-1", "26.1.0.0-generic-jdk21-ol8", true));
  }

  private static boolean isEnabled() {
    return Boolean.getBoolean("io.opentelemetry.smoketest.weblogic.enabled");
  }

  /**
   * Versions to test: all of them when explicitly enabled, which fails if an image is missing,
   * otherwise only the ones with an image available locally. Skipped versions are not part of the
   * invocations, so they don't go through the per-test setup of {@link SmokeTest}, which is slow.
   */
  static Stream<Version> versions() {
    return allVersions().filter(v -> isEnabled() || isImageAvailableLocally(v.image));
  }

  private static final int PORT = 7001;

  // number of consecutive remote calls, in the same request, to verify the trace
  private static final int CALLS = 3;

  /** The pair of servers of a version, started on first use and shared by the tests. */
  private static final class Instances {
    private final GenericContainer<?> first;
    private final GenericContainer<?> second;

    private Instances(GenericContainer<?> first, GenericContainer<?> second) {
      this.first = first;
      this.second = second;
    }
  }

  private static final Map<String, Instances> instances = new LinkedHashMap<>();

  private static Path testAppWar = null;
  private static Path testAppJavaxWar = null;

  @BeforeAll
  static void checkTestApps() {
    // skip the whole class, before any per-test setup, when there is nothing to test
    assumeTrue(
        isEnabled() || allVersions().anyMatch(v -> isImageAvailableLocally(v.image)),
        "Skipping WebLogic smoke tests because no WebLogic image is pulled locally (pull one or"
            + " pass -Dio.opentelemetry.smoketest.weblogic.enabled=true)");

    testAppWar = warPath("io.opentelemetry.smoketest.agent.testAppWeblogicWar.path");
    testAppJavaxWar = warPath("io.opentelemetry.smoketest.agent.testAppWeblogicJavaxWar.path");
  }

  private static Path warPath(String property) {
    String envPath = System.getProperty(property);
    assertThat(envPath).describedAs("missing WebLogic test war file: " + property).isNotNull();
    Path path = Path.of(envPath);
    assertThat(path).isRegularFile();
    assertThat(path.getFileName().toString()).endsWith(".war");
    return path;
  }

  @AfterAll
  static void stopWeblogic() {
    instances
        .values()
        .forEach(i -> {
          i.first.close();
          i.second.close();
        });
    instances.clear();
  }

  private static boolean isImageAvailableLocally(String image) {
    try {
      DockerClientFactory.instance().client().inspectImageCmd(image).exec();
      return true;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("versions")
  void callRemoteEjbWithT3(Version version) {
    Instances i = startInstances(version);

    // each JVM is identified by its start time
    String firstId = httpGet(i.first, "/app/jvm");
    String secondId = httpGet(i.second, "/app/jvm");
    assertThat(firstId).isNotEmpty().isNotEqualTo(secondId);

    // the first instance calls the remote EJB deployed on the second instance
    String response = callSecondFromFirst(version, i, "hello");
    assertThat(response)
        .describedAs("response must come from the second instance")
        .isEqualTo("echo from JVM started at " + secondId + ": hello");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("versions")
  void distributedTraceWithT3(Version version) {
    Instances i = startInstances(version);

    // multiple calls in a row, in the same request
    String response = callSecondFromFirst(version, i, "traced", CALLS);
    assertThat(response.split("\n")).hasSize(CALLS).allMatch(line -> line.endsWith(": traced"));

    // the call to the first instance and the remote EJB calls on the second instance must be part
    // of the same trace
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> {
          List<ServiceSpan> spans = exportedSpans();

          ServiceSpan httpCall =
              spans.stream()
                  .filter(s -> s.service.equals(version.firstService()))
                  .filter(s -> s.span.getKind() == Span.SpanKind.SPAN_KIND_SERVER)
                  .filter(s -> s.span.getName().equals("GET /app/call"))
                  .findFirst()
                  .orElseThrow(() -> new AssertionError("missing HTTP server span"));

          List<ServiceSpan> trace =
              spans.stream()
                  .filter(s -> s.span.getTraceId().equals(httpCall.span.getTraceId()))
                  .toList();

          // one client span on the first instance for each remote call, children of the HTTP
          // request
          List<ServiceSpan> clientSpans =
              trace.stream()
                  .filter(s -> s.service.equals(version.firstService()))
                  .filter(s -> s.span.getKind() == Span.SpanKind.SPAN_KIND_CLIENT)
                  .toList();
          assertThat(clientSpans)
              .describedAs("client spans for the T3 calls on the first instance")
              .hasSize(CALLS)
              .allMatch(s -> s.span.getParentSpanId().equals(httpCall.span.getSpanId()));
          clientSpans.forEach(s -> assertRpcSpan(s.span));

          // one server span on the second instance for each client span, as its child
          List<ServiceSpan> serverSpans =
              trace.stream()
                  .filter(s -> s.service.equals(version.secondService()))
                  .filter(s -> s.span.getKind() == Span.SpanKind.SPAN_KIND_SERVER)
                  .toList();
          assertThat(serverSpans)
              .describedAs("server spans for the T3 calls on the second instance")
              .hasSize(CALLS);
          assertThat(
                  serverSpans.stream()
                      .map(s -> s.span.getParentSpanId())
                      .collect(Collectors.toSet()))
              .describedAs("each server span is the child of a distinct client span")
              .isEqualTo(
                  clientSpans.stream().map(s -> s.span.getSpanId()).collect(Collectors.toSet()));
          serverSpans.forEach(s -> assertRpcSpan(s.span));
        });
  }

  private static void assertRpcSpan(Span span) {
    // the generated parts of the remote interface name must not be in the service name
    assertThat(span.getName()).isEqualTo("co.elastic.otel.smoketest.weblogic.EchoBean/echo");
    assertThat(getAttributes(span.getAttributesList()))
        .containsEntry("rpc.system", attributeValue("weblogic_t3"))
        .containsEntry("rpc.service", attributeValue("co.elastic.otel.smoketest.weblogic.EchoBean"))
        .containsEntry("rpc.method", attributeValue("echo"));
  }

  private static Instances startInstances(Version version) {
    return instances.computeIfAbsent(
        version.key,
        k ->
            new Instances(
                startWeblogic(version, version.firstService()),
                startWeblogic(version, version.secondService())));
  }

  private String callSecondFromFirst(Version version, Instances i, String message) {
    return callSecondFromFirst(version, i, message, 1);
  }

  private String callSecondFromFirst(Version version, Instances i, String message, int count) {
    return httpGet(
        i.first,
        "/app/call?url=t3://"
            + version.secondService()
            + ":"
            + PORT
            + "&message="
            + message
            + "&count="
            + count);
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
          .forEach(resourceSpans -> {
            String service =
                resourceSpans.getResource().getAttributesList().stream()
                    .filter(kv -> kv.getKey().equals("service.name"))
                    .map(kv -> kv.getValue().getStringValue())
                    .findFirst()
                    .orElse("");
            resourceSpans
                .getScopeSpansList()
                .forEach(scopeSpans ->
                    scopeSpans
                        .getSpansList()
                        .forEach(span -> result.add(new ServiceSpan(service, span))));
          });
    }
    return result;
  }

  private static GenericContainer<?> startWeblogic(Version version, String serviceName) {
    return testTarget(version.image)
        .withBaseEnvironmentVariables(true)
        .customize(container ->
            container
                .withNetworkAliases(serviceName)
                // the licensed images are never pulled, a missing image is a failure
                .withImagePullPolicy(image -> false)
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
                    MountableFile.forHostPath(version.jakarta ? testAppWar : testAppJavaxWar),
                    "/u01/oracle/app.war")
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
        .untilAsserted(() ->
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
