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

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
 * not available locally.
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
    assumeTrue(
        isImageAvailableLocally(IMAGE),
        "Skipping WebLogic smoke test because " + IMAGE + " is not pulled locally");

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
    first = startWeblogic("weblogic-first", "weblogic-first");
    second = startWeblogic("weblogic-second", SECOND_HOST);

    // each JVM is identified by its start time
    String firstId = httpGet(first, "/app/jvm");
    String secondId = httpGet(second, "/app/jvm");
    assertThat(firstId).isNotEmpty().isNotEqualTo(secondId);

    // the first instance calls the remote EJB deployed on the second instance
    String response =
        httpGet(first, "/app/call?url=t3://" + SECOND_HOST + ":" + PORT + "&message=hello");
    assertThat(response)
        .describedAs("response must come from the second instance")
        .isEqualTo("echo from JVM started at " + secondId + ": hello");

    // NOTE: the T3 protocol is not supported yet, thus there is no distributed trace to verify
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
