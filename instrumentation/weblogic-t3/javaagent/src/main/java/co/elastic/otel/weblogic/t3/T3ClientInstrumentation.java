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
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import weblogic.rmi.extensions.server.RuntimeMethodDescriptor;

/** Remote calls made by a client or by a server acting as a client. */
public class T3ClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    // ClusterableRemoteRef does not extend BasicRemoteRef and is used by EJB and JNDI stubs
    return namedOneOf(
        "weblogic.rmi.internal.BasicRemoteRef", "weblogic.rmi.cluster.ClusterableRemoteRef");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // invoke(Remote, RuntimeMethodDescriptor, Object[], Method)
    // the work context is transferred when the request is created, which happens while this method
    // is executing, before the arguments are serialized and the request is sent
    transformer.applyAdviceToMethod(
        named("invoke").and(takesArguments(4)), getClass().getName() + "$InvokeAdvice");
  }

  @SuppressWarnings("unused")
  public static class InvokeAdvice {

    public static class AdviceScope {
      private final CallDepth callDepth;
      @Nullable private final T3Request request;
      @Nullable private final Context context;
      @Nullable private final Scope scope;
      @Nullable private final WorkContextCarrier.Injected injected;

      private AdviceScope(
          CallDepth callDepth,
          @Nullable T3Request request,
          @Nullable Context context,
          @Nullable Scope scope,
          @Nullable WorkContextCarrier.Injected injected) {
        this.callDepth = callDepth;
        this.request = request;
        this.context = context;
        this.scope = scope;
        this.injected = injected;
      }

      public static AdviceScope start(RuntimeMethodDescriptor descriptor) {
        CallDepth callDepth = CallDepth.forClass(T3Request.class);
        if (callDepth.getAndIncrement() > 0) {
          return new AdviceScope(callDepth, null, null, null, null);
        }

        T3Request request = null;
        Context context = null;
        Scope scope = null;
        try {
          Context parentContext = Context.current();
          request = T3Request.create(descriptor);
          if (request == null || !T3Singletons.client().shouldStart(parentContext, request)) {
            return new AdviceScope(callDepth, null, null, null, null);
          }
          context = T3Singletons.client().start(parentContext, request);
          scope = context.makeCurrent();
          WorkContextCarrier.Injected injected = WorkContextCarrier.inject(context);
          return new AdviceScope(callDepth, request, context, scope, injected);
        } catch (Throwable t) {
          // Any failure in this method is suppressed by the advice, which then has no scope for the
          // exit advice to end. What was already done must be undone here, otherwise the context
          // stays current on the thread, the span is never ended and the call depth stays above
          // zero,
          // which would suppress all the following calls of the thread.
          callDepth.decrementAndGet();
          if (scope != null) {
            scope.close();
          }
          if (context != null) {
            T3Singletons.client().end(context, request, null, t);
          }
          throw t;
        }
      }

      public void end(@Nullable Throwable throwable) {
        if (callDepth.decrementAndGet() > 0 || scope == null) {
          return;
        }
        scope.close();
        WorkContextCarrier.clear(injected);
        if (context != null && request != null) {
          T3Singletons.client().end(context, request, null, throwable);
        }
      }
    }

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(@Advice.Argument(1) RuntimeMethodDescriptor descriptor) {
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
