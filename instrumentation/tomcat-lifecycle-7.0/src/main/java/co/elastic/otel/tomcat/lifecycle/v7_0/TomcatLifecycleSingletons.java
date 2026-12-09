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
package co.elastic.otel.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import org.apache.catalina.Context;
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  private static final TomcatContextAttributesExtractor ATTRIBUTES_EXTRACTOR =
      new TomcatContextAttributesExtractor();

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
      createInstrumenter("Tomcat startup");
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createInstrumenter("Tomcat shutdown");

  private static final Instrumenter<Context, Void> contextDeployInstrumenter =
      createInstrumenter("Tomcat deploy", ATTRIBUTES_EXTRACTOR);
  private static final Instrumenter<Context, Void> contextUndeployInstrumenter =
      createInstrumenter("Tomcat undeploy", ATTRIBUTES_EXTRACTOR);

  private static <T> Instrumenter<T, Void> createInstrumenter(String spanName) {
    return TomcatLifecycleSingletons.<T>instrumenterBuilder(spanName).buildInstrumenter();
  }

  private static <T> Instrumenter<T, Void> createInstrumenter(
      String spanName, AttributesExtractor<T, Void> attributesExtractor) {
    return TomcatLifecycleSingletons.<T>instrumenterBuilder(spanName)
        .addAttributesExtractor(attributesExtractor)
        .buildInstrumenter();
  }

  private static <T> InstrumenterBuilder<T, Void> instrumenterBuilder(String spanName) {
    return Instrumenter.<T, Void>builder(
        GlobalOpenTelemetry.get(), "co.elastic.otel.tomcat-lifecycle-7.0", request -> spanName);
  }

  public static Instrumenter<Server, Void> serverStartupInstrumenter() {
    return serverStartupInstrumenter;
  }

  public static Instrumenter<Server, Void> serverShutdownInstrumenter() {
    return serverShutdownInstrumenter;
  }

  public static Instrumenter<Context, Void> contextDeployInstrumenter() {
    return contextDeployInstrumenter;
  }

  public static Instrumenter<Context, Void> contextUndeployInstrumenter() {
    return contextUndeployInstrumenter;
  }

  private TomcatLifecycleSingletons() {}
}
