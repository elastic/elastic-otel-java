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
package co.elastic.otel.weblogic.t3;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Instruments the WebLogic T3 protocol (WebLogic RMI): creates client and server spans for the
 * remote calls and propagates the trace context in the WebLogic work context, which is transferred
 * with each remote call.
 */
@AutoService(InstrumentationModule.class)
public class T3InstrumentationModule extends InstrumentationModule {

  public T3InstrumentationModule() {
    super("weblogic-t3");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    return hasClassesNamed(
        "weblogic.rmi.internal.BasicRemoteRef", "weblogic.workarea.WorkContextMap");
  }

  @Override
  public boolean isHelperClass(String className) {
    return className.startsWith("co.elastic.otel.weblogic.t3");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(new T3ClientInstrumentation(), new T3ServerInstrumentation());
  }
}
