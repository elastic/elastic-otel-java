plugins {
  alias(catalog.plugins.muzzleGeneration)
  alias(catalog.plugins.muzzleCheck)
  id("elastic-otel.instrumentation-conventions")
}

dependencies {
  compileOnly("org.apache.tomcat.embed:tomcat-embed-core:7.0.0")

  // tomcat-embed-core < 8.0 doesn't bundle the logging classes (JULI) required to start Tomcat
  testImplementation("org.apache.tomcat.embed:tomcat-embed-core:8.0.41")
}

muzzle {
  pass {
    group.set("org.apache.tomcat.embed")
    module.set("tomcat-embed-core")
    versions.set("[7.0.0,)")
    assertInverse.set(true)
  }
}
