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
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.proto.trace.v1.Span;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * Tests the HTTP request body capture feature.
 *
 * <p>The request body capture is currently only supported for the Jakarta servlet API (servlet
 * 5.0+), the {@code javax.servlet} API is not supported yet. As a result, we can't test it with the
 * regular test application and {@link AgentFeaturesSmokeTest}, which is a Spring Boot 2.x
 * application relying on {@code javax.servlet}.
 *
 * <p>Instead, we deploy the {@code test-app-war} application, which uses the Jakarta API, in a
 * recent Tomcat container (Jakarta servlet 5.0 or newer). When the {@code javax.servlet} API gets
 * supported, this test should be merged into {@link AgentFeaturesSmokeTest}.
 */
class BodyCaptureSmokeTest extends SmokeTest {

  private static final int PORT = 8080;

  private static GenericContainer<?> target = null;

  @BeforeAll
  static void start() {
    String envPath = System.getProperty("io.opentelemetry.smoketest.agent.testAppWar.path");
    assertThat(envPath).describedAs("missing test war file").isNotNull();
    Path testAppWar = Path.of(envPath);
    assertThat(testAppWar).isRegularFile();
    assertThat(testAppWar.getFileName().toString()).endsWith(".war");

    target =
        testTarget("tomcat:latest")
            .withBaseEnvironmentVariables(true)
            .customize(
                container ->
                    container
                        // enable HTTP request body capture
                        .withEnv("ELASTIC_OTEL_CAPTURE_BODY_ENABLED", "true")
                        .withExposedPorts(PORT)
                        .waitingFor(Wait.forListeningPorts(PORT))
                        .withCopyFileToContainer(
                            MountableFile.forHostPath(testAppWar),
                            "/usr/local/tomcat/webapps/app.war"))
            .start();
  }

  @AfterAll
  static void end() {
    if (target != null) {
      target.close();
    }
  }

  @Test
  void httpRequestBodyCapture() {
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () ->
                assertThatNoException()
                    .isThrownBy(
                        () -> getRequest(getUrl("/app/"), okResponseBody("home sweet home"))));

    Map<String, String> headers = new HashMap<>();
    headers.put("Content-Type", "text/plain; charset=utf-8");
    postRequest(
        getUrl("/app/"),
        "Elastic".getBytes(StandardCharsets.UTF_8),
        headers,
        okResponseBody("received Elastic"));

    List<Span> spans = getSpans(waitForTraces()).collect(Collectors.toList());
    assertThat(spans)
        .filteredOn(span -> span.getKind() == Span.SpanKind.SPAN_KIND_SERVER)
        .filteredOn(
            span ->
                "POST"
                    .equals(
                        getAttributes(span.getAttributesList())
                            .get("http.request.method")
                            .getStringValue()))
        .hasSize(1)
        .allSatisfy(
            span ->
                assertThat(getAttributes(span.getAttributesList()))
                    .containsEntry("http.request.body.content", attributeValue("Elastic")));
  }

  private static String getUrl(String path) {
    return containerUrl(target, path, PORT);
  }
}
