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

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import weblogic.rmi.extensions.server.RuntimeMethodDescriptor;

/** Remote calls received by a server. */
public class T3ServerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("weblogic.rmi.internal.BasicServerRef");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // invoke(RuntimeMethodDescriptor, InboundRequest, OutboundResponse)
    transformer.applyAdviceToMethod(
        named("invoke").and(takesArguments(3)), getClass().getName() + "$InvokeAdvice");
  }

  @SuppressWarnings("unused")
  public static class InvokeAdvice {

    public static class AdviceScope {
      private final T3Request request;
      private final Context context;
      private final Scope scope;

      private AdviceScope(T3Request request, Context context) {
        this.request = request;
        this.context = context;
        this.scope = context.makeCurrent();
      }

      @Nullable
      public static AdviceScope start(RuntimeMethodDescriptor descriptor) {
        Context parentContext = Context.current();
        T3Request request = T3Request.create(descriptor);
        if (request == null || !T3Singletons.server().shouldStart(parentContext, request)) {
          return null;
        }
        return new AdviceScope(request, T3Singletons.server().start(parentContext, request));
      }

      public void end(@Nullable Throwable throwable) {
        scope.close();
        T3Singletons.server().end(context, request, null, throwable);
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(@Advice.Argument(0) RuntimeMethodDescriptor descriptor) {
      return AdviceScope.start(descriptor);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
