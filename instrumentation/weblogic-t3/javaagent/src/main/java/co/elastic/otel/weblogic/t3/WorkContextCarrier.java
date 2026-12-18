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

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.annotation.Nullable;
import weblogic.workarea.NoWorkContextException;
import weblogic.workarea.PrimitiveContextFactory;
import weblogic.workarea.PrimitiveWorkContext;
import weblogic.workarea.PropagationMode;
import weblogic.workarea.PropertyReadOnlyException;
import weblogic.workarea.WorkContext;
import weblogic.workarea.WorkContextHelper;
import weblogic.workarea.WorkContextMap;

/**
 * Propagates the trace context with the WebLogic work context, which is transferred with each
 * remote call, there is no need for dedicated calls or support from the remote side.
 */
public final class WorkContextCarrier {

  private static final String PREFIX = "otel.";

  private WorkContextCarrier() {}

  /** Entries added to the work context of the current thread by {@link #inject}. */
  public static final class Injected {
    private final List<String> keys = new ArrayList<>();
  }

  private static WorkContextMap currentMap() {
    return WorkContextHelper.getWorkContextHelper().getWorkContextMap();
  }

  private static final TextMapSetter<Injected> SETTER =
      (injected, key, value) -> {
        try {
          currentMap()
              .put(PREFIX + key, PrimitiveContextFactory.createASCII(value), PropagationMode.RMI);
          injected.keys.add(key);
        } catch (Exception e) {
          // The work context can't be modified, for example 'Invalid Subject' when the call is made
          // with explicit credentials. The call must proceed without propagation.
        }
      };

  /** Adds the trace context to the work context of the current thread, to send it to the server. */
  public static Injected inject(io.opentelemetry.context.Context context) {
    TextMapPropagator propagator = GlobalOpenTelemetry.getPropagators().getTextMapPropagator();

    // A field that is absent from the current context, for example baggage that has been cleared,
    // is not written by the propagator. An entry received from the caller would then be forwarded
    // as if it was part of the current context, hence the entries of all the fields are removed.
    WorkContextMap map = currentMap();
    for (String field : propagator.fields()) {
      remove(map, PREFIX + field);
    }

    Injected injected = new Injected();
    propagator.inject(context, injected, SETTER);
    return injected;
  }

  /** Removes the entries added by {@link #inject}, so they don't leak to later remote calls. */
  public static void clear(@Nullable Injected injected) {
    if (injected == null) {
      return;
    }
    WorkContextMap map = currentMap();
    for (String key : injected.keys) {
      remove(map, PREFIX + key);
    }
  }

  private static void remove(WorkContextMap map, String key) {
    if (map.get(key) == null) {
      return;
    }
    try {
      map.remove(key);
    } catch (Exception e) {
      // same as in the setter, nothing can be done
    }
  }

  /** Reads the trace context that was sent by the client. */
  public static final TextMapGetter<T3Request> GETTER =
      new TextMapGetter<T3Request>() {
        @Override
        public Iterable<String> keys(T3Request request) {
          List<String> keys = new ArrayList<>();
          // 'keys()' returns null when nothing was propagated
          Iterator<?> iterator = currentMap().keys();
          while (iterator != null && iterator.hasNext()) {
            String key = String.valueOf(iterator.next());
            if (key.startsWith(PREFIX)) {
              keys.add(key.substring(PREFIX.length()));
            }
          }
          return keys;
        }

        @Nullable
        @Override
        public String get(@Nullable T3Request request, String key) {
          WorkContext context = currentMap().get(PREFIX + key);
          return context instanceof PrimitiveWorkContext
              ? String.valueOf(((PrimitiveWorkContext) context).get())
              : null;
        }
      };
}
