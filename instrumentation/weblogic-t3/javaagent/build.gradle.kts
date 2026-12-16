plugins {
  alias(catalog.plugins.muzzleGeneration)
  alias(catalog.plugins.muzzleCheck)
  id("elastic-otel.instrumentation-conventions")
}

// There is no 'muzzle' block with the versions to check: the WebLogic classes are not available in a
// public maven repository. Muzzle still verifies at runtime that the classes of the server match
// what the instrumentation needs, and the generation is required for the helper classes injection.

dependencies {
  compileOnly(project(":instrumentation:weblogic-t3:compile-stub"))
  compileOnly("io.opentelemetry.instrumentation:opentelemetry-instrumentation-api-incubator")
}
