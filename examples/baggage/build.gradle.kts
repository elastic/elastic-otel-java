plugins {
  application
  java

  id("com.gradleup.shadow")
}

group = "baggage.example"
version = "1.0-SNAPSHOT"

repositories {
  mavenCentral()
}

val edotVersion = "1.14.0"
val otelApiVersion = "1.68.0"

dependencies {
  implementation("co.elastic.otel:elastic-otel-runtime-attach:${edotVersion}")
  implementation(platform("org.slf4j:slf4j-bom:2.0.20"))

  // using a "real" logger backend as slf4j-simple just uses stdout/stderr
  // and is not instrumented for log capture by otel instrumentation
  implementation("org.apache.logging.log4j:log4j-slf4j2-impl:2.26.1")

  // otel API to access Baggage API
  implementation("io.opentelemetry:opentelemetry-api:${otelApiVersion}")

}

application {
  mainClass = "baggage.example.Main"
}

tasks {
  compileJava {
    options.release.set(21)
  }

  shadowJar {
    archiveFileName.set("baggage-app.jar")
  }

  assemble {
    dependsOn("shadowJar")
  }
}
