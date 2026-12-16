plugins {
  id("elastic-otel.java-conventions")
  war
}

// Sample application for WebLogic, it can be used both as:
// - a server: exposes a remote EJB, reachable over the T3 protocol (or IIOP)
// - a client: the '/call' HTTP endpoint invokes the remote EJB of another instance over T3
// The 'jakarta' namespace requires WebLogic 15+, the war is also built with the 'javax' namespace
// for older versions: the sources are generated from the jakarta ones, see 'warJavax'.
dependencies {
  // all those are provided by WebLogic, the WebLogic client classes are loaded by name at runtime
  compileOnly("jakarta.servlet:jakarta.servlet-api:5.0.0")
  compileOnly("jakarta.ejb:jakarta.ejb-api:4.0.1")
}

val javaxCompileOnly: Configuration by configurations.creating {
  isCanBeResolved = true
  isCanBeConsumed = false
}
dependencies {
  javaxCompileOnly("javax.servlet:javax.servlet-api:4.0.1")
  javaxCompileOnly("javax.ejb:javax.ejb-api:3.2")
}

val packagingAttribute = Attribute.of("elastic.packaging", String::class.java)
dependencies.attributesSchema {
  attribute(packagingAttribute)
}

java {
  sourceCompatibility = JavaVersion.VERSION_1_8
  targetCompatibility = JavaVersion.VERSION_1_8
}

val javaxSources = tasks.register<Sync>("javaxSources") {
  from("src/main/java")
  into(layout.buildDirectory.dir("generated/javax/java"))
  filter { line -> line.replace("jakarta.", "javax.") }
}

val javaxClasses = tasks.register<JavaCompile>("javaxClasses") {
  source(javaxSources)
  classpath = javaxCompileOnly
  destinationDirectory.set(layout.buildDirectory.dir("classes/javax"))
  sourceCompatibility = "8"
  targetCompatibility = "8"
}

val warJavax = tasks.register<War>("warJavax") {
  archiveClassifier.set("javax")
  setClasspath(files(javaxClasses))
  webXml = file("src/main/webapp-javax/WEB-INF/web.xml")
  // the web.xml of the jakarta variant is replaced by the javax one
  exclude("WEB-INF/web.xml")
}

// consumed explicitly by the smoke tests
val javaxWarElements: Configuration by configurations.creating {
  isCanBeResolved = false
  isCanBeConsumed = true
}
artifacts.add(javaxWarElements.name, warJavax)

tasks {
  // javadoc not required
  javadoc {
    isEnabled = false
  }
  assemble {
    dependsOn(war, warJavax)
  }
}

configurations.archives {
  attributes {
    // using a custom elastic attribute for variant selection as the produced one does not
    // have any by default, hence preventing selection
    attribute(packagingAttribute, "war")
  }
}
