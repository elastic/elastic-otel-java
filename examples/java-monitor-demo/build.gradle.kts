plugins {
  application
  java

  id("org.springframework.boot") version "3.5.16"
  id("io.spring.dependency-management") version "1.1.7"
}

group = "co.elastic.tutorial"
version = "1.0.0"
description = "Sample Spring Boot app for the Elastic Observability Java monitoring tutorial"

repositories {
  mavenCentral()
}

dependencies {
  implementation("org.springframework.boot:spring-boot-starter-web")
  implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
}

application {
  mainClass.set("co.elastic.tutorial.javamonitor.JavaMonitorDemoApplication")
}

tasks {
  compileJava {
    options.release.set(17)
  }
}
