plugins {
  id("elastic-otel.java-conventions")
}

val warOnly: Configuration by configurations.creating {
  isTransitive = false
  isCanBeResolved = true
  isCanBeConsumed = false
}

val weblogicWarOnly: Configuration by configurations.creating {
  isTransitive = false
  isCanBeResolved = true
  isCanBeConsumed = false
}

val weblogicJavaxWarOnly: Configuration by configurations.creating {
  isTransitive = false
  isCanBeResolved = true
  isCanBeConsumed = false
}

tasks {
  compileTestJava {
    options.release.set(17)
  }

  test {
    useJUnitPlatform()

    testLogging.showStandardStreams = true

    // ensure test application docker image is available locally with 'latest' tag
    dependsOn(":smoke-tests:test-app:assemble")

    // depends on packaged agent output file
    val agentShadowTask = project(":agent").tasks.named<Jar>("shadowJar")
    val agentJarPath = agentShadowTask.flatMap { it.archiveFile }
    dependsOn(agentShadowTask)
    inputs.files(agentJarPath).withPropertyName("javaagent")

    // depends on the packaged test app war file
    dependsOn(":smoke-tests:test-app-war:assemble")
    val warFile = provider { warOnly.files.first { it.name.endsWith(".war") } }
    inputs.files(warOnly).withPropertyName("testAppWar")

    // depends on the packaged WebLogic test app war file
    dependsOn(":smoke-tests:test-app-weblogic:assemble")
    val weblogicWarFile =
      provider { weblogicWarOnly.files.first { it.name.endsWith(".war") && !it.name.contains("javax") } }
    val weblogicJavaxWarFile = provider { weblogicJavaxWarOnly.files.first { it.name.endsWith(".war") } }
    inputs.files(weblogicJavaxWarOnly).withPropertyName("testAppWeblogicJavaxWar")
    inputs.files(weblogicWarOnly).withPropertyName("testAppWeblogicWar")

    // the WebLogic smoke test is skipped when the image is not available locally, unless it is
    // explicitly enabled with -Dio.opentelemetry.smoketest.weblogic.enabled=true, then it fails
    val weblogicEnabled =
      providers.systemProperty("io.opentelemetry.smoketest.weblogic.enabled").orElse("false")
    inputs.property("weblogicEnabled", weblogicEnabled)

    doFirst {
      jvmArgs(
        "-Dio.opentelemetry.smoketest.agent.shadowJar.path=${agentJarPath.get()}",
        "-Dio.opentelemetry.smoketest.agent.testAppWar.path=${warFile.get()}",
        "-Dio.opentelemetry.smoketest.agent.testAppWeblogicWar.path=${weblogicWarFile.get()}",
        "-Dio.opentelemetry.smoketest.agent.testAppWeblogicJavaxWar.path=${weblogicJavaxWarFile.get()}",
        "-Dio.opentelemetry.smoketest.weblogic.enabled=${weblogicEnabled.get()}",
      )
    }
  }
}

dependencies {
  testImplementation(catalog.testcontainers)
  testImplementation(catalog.jackson)
  testImplementation(catalog.protobuf.util)
  testImplementation(catalog.okhttp)
  testImplementation(catalog.opentelemetryProto)
  testImplementation(catalog.awaitility)
  testImplementation(catalog.wiremock)
  testImplementation("io.opentelemetry:opentelemetry-api")

  testImplementation(catalog.logback)

  testImplementation(catalog.assertj.core)

  testImplementation(catalog.bundles.semconv)

  testImplementation(catalog.mockserver.client)

  warOnly(project("test-app-war")) {
    attributes {
      attribute(Attribute.of("elastic.packaging", String::class.java), "war")
    }
  }

  weblogicJavaxWarOnly(project(path = ":smoke-tests:test-app-weblogic", configuration = "javaxWarElements"))

  weblogicWarOnly(project("test-app-weblogic")) {
    attributes {
      attribute(Attribute.of("elastic.packaging", String::class.java), "war")
    }
  }
}
