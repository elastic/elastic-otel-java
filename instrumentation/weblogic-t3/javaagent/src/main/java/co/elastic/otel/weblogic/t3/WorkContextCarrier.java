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

import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import weblogic.workarea.PrimitiveContextFactory;
import weblogic.workarea.PrimitiveWorkContext;
import weblogic.workarea.PropagationMode;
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

  /** State to undo {@link #inject}: the entries that it added and the entries it had to replace. */
  public static final class Injected {
    private final List<String> keys = new ArrayList<>();
    // entries with the name of a propagated field that were already in the work context
    private final Map<String, Previous> previous = new LinkedHashMap<>();
  }

  private static final class Previous {
    private final WorkContext context;
    private final int propagationMode;

    private Previous(WorkContext context, int propagationMode) {
      this.context = context;
      this.propagationMode = propagationMode;
    }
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
          // ignored, the propagation is best-effort
        }
      };

  /** Adds the trace context to the work context of the current thread, to send it to the server. */
  public static Injected inject(io.opentelemetry.context.Context context) {
    Injected injected = new Injected();
    TextMapPropagator propagator =
        io.opentelemetry.api.GlobalOpenTelemetry.getPropagators().getTextMapPropagator();

    // A field that is absent from the current context, for example baggage that has been cleared,
    // is not written by the propagator. An entry received from the caller or set earlier would then
    // be forwarded as if it was part of the current context, hence the entries for all the fields
    // are set aside for the duration of the call.
    WorkContextMap map = currentMap();
    for (String field : propagator.fields()) {
      String key = PREFIX + field;
      try {
        WorkContext existing = map.get(key);
        if (existing != null) {
          int mode = map.getPropagationMode(key);
          map.remove(key);
          injected.previous.put(key, new Previous(existing, mode));
        }
      } catch (Exception e) {
        // ignored, the propagation is best-effort
      }
    }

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
      try {
        map.remove(PREFIX + key);
      } catch (Exception e) {
        // ignored
      }
    }
    // restore what was there before the call
    for (Map.Entry<String, Previous> entry : injected.previous.entrySet()) {
      try {
        map.put(entry.getKey(), entry.getValue().context, entry.getValue().propagationMode);
      } catch (Exception e) {
        // ignored
      }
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
