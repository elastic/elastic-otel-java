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

import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcAttributesGetter;

final class T3AttributesGetter implements RpcAttributesGetter<T3Request, Void> {

  // There is no well-known value for T3 in the semantic conventions, custom values are allowed. It
  // follows the naming of the existing ones ('java_rmi'), and it must not be 'java_rmi' as T3 is
  // not
  // the JRMP protocol used by the JDK.
  @Override
  public String getSystem(T3Request request) {
    return "weblogic_t3";
  }

  // The fully-qualified name of the remote service, like the 'java_rmi' instrumentation does with
  // the remote interface. For EJBs, it is the package and name of the bean.
  @Override
  public String getService(T3Request request) {
    return request.getService();
  }

  // The name of the remote method, without the service, like the 'java_rmi' instrumentation.
  @Override
  public String getMethod(T3Request request) {
    return request.getMethod();
  }
}
