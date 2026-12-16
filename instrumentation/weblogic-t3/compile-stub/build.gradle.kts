plugins {
  id("elastic-otel.java-conventions")
}

// Stubs of the proprietary WebLogic classes used by the instrumentation, they only have the
// signatures that are required to compile, they are never packaged and the real classes are used at
// runtime.
