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

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

final class TomcatContextAttributesExtractor
    implements AttributesExtractor<org.apache.catalina.Context, Void> {

  private static final AttributeKey<String> TOMCAT_CONTEXT =
      AttributeKey.stringKey("tomcat.context");

  @Override
  public void onStart(
      AttributesBuilder attributes,
      Context parentContext,
      org.apache.catalina.Context tomcatContext) {
    attributes.put(TOMCAT_CONTEXT, tomcatContext.getPath());
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      org.apache.catalina.Context tomcatContext,
      @Nullable Void unused,
      @Nullable Throwable error) {}
}
