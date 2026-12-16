plugins {
  id("elastic-otel.java-conventions")
  war
}

// Sample application for WebLogic, it can be used both as:
// - a server: exposes a remote EJB, reachable over the T3 protocol (or IIOP)
// - a client: the '/call' HTTP endpoint invokes the remote EJB of another instance over T3
// WebLogic 15+ is required as it uses the 'jakarta' namespace.
dependencies {
  // all those are provided by WebLogic, the WebLogic client classes are loaded by name at runtime
  compileOnly("jakarta.servlet:jakarta.servlet-api:5.0.0")
  compileOnly("jakarta.ejb:jakarta.ejb-api:4.0.1")
}

val packagingAttribute = Attribute.of("elastic.packaging", String::class.java)
dependencies.attributesSchema {
  attribute(packagingAttribute)
}

java {
  sourceCompatibility = JavaVersion.VERSION_1_8
  targetCompatibility = JavaVersion.VERSION_1_8
}

tasks {
  // javadoc not required
  javadoc {
    isEnabled = false
  }
  assemble {
    dependsOn(war)
  }
}

configurations.archives {
  attributes {
    // using a custom elastic attribute for variant selection as the produced one does not
    // have any by default, hence preventing selection
    attribute(packagingAttribute, "war")
  }
}
