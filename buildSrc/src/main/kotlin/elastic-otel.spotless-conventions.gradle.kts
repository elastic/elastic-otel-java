plugins {
  id("com.diffplug.spotless")
}

spotless {
  java {
    target("src/**/*.java")
    // Pinned because the default version depends on the JDK running gradle, which makes the
    // formatting differ between JDK versions. This version requires JDK 21+ to run, which is the
    // JDK used by CI (see '.java-version').
    googleJavaFormat("2.0.0")

    licenseHeaderFile(rootProject.file("buildscripts/spotless.license.java"), "(package|import|public)")
      .named("default")

    licenseHeaderFile(rootProject.file("buildscripts/spotless.reallogic.license.java"), "(package|import|public)")
      .named("reallogic")
      .onlyIfContentMatches("package co.elastic.otel.profiler.collections;")

  }
}
