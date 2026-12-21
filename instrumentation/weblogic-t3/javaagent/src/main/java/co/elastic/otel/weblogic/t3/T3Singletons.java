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

import static io.opentelemetry.instrumentation.api.incubator.semconv.rpc.internal.RpcExceptionEventExtractors.setRpcClientExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.rpc.internal.RpcExceptionEventExtractors.setRpcServerExceptionEventExtractor;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcServerAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcServerMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcSpanNameExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;

public final class T3Singletons {

  private static final String INSTRUMENTATION_NAME = "co.elastic.otel.weblogic-t3";

  private static final Instrumenter<T3Request, Void> CLIENT;
  private static final Instrumenter<T3Request, Void> SERVER;

  static {
    T3AttributesGetter getter = new T3AttributesGetter();

    InstrumenterBuilder<T3Request, Void> client =
        Instrumenter.<T3Request, Void>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                RpcSpanNameExtractor.create(getter))
            .addAttributesExtractor(RpcClientAttributesExtractor.create(getter))
            .addOperationMetrics(RpcClientMetrics.get());
    setRpcClientExceptionEventExtractor(client);
    CLIENT = client.buildInstrumenter(SpanKindExtractor.alwaysClient());

    InstrumenterBuilder<T3Request, Void> server =
        Instrumenter.<T3Request, Void>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                RpcSpanNameExtractor.create(getter))
            .addAttributesExtractor(RpcServerAttributesExtractor.create(getter))
            .addOperationMetrics(RpcServerMetrics.get());
    setRpcServerExceptionEventExtractor(server);
    SERVER = server.buildServerInstrumenter(WorkContextCarrier.GETTER);
  }

  public static Instrumenter<T3Request, Void> client() {
    return CLIENT;
  }

  public static Instrumenter<T3Request, Void> server() {
    return SERVER;
  }

  private T3Singletons() {}
}
