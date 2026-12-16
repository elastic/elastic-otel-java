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

import javax.annotation.Nullable;
import weblogic.rmi.extensions.server.RuntimeMethodDescriptor;

/** A remote call, used for both client and server side. */
public final class T3Request {

  private final String service;
  private final String method;

  private T3Request(String service, String method) {
    this.service = service;
    this.method = method;
  }

  /**
   * @param descriptor the descriptor of the remote method
   * @return the request, or {@literal null} for calls that must not be captured, like WebLogic
   *     internal calls (JNDI, security, ...)
   */
  @Nullable
  public static T3Request create(@Nullable RuntimeMethodDescriptor descriptor) {
    if (descriptor == null || descriptor.getDeclaringClass() == null) {
      return null;
    }
    String service = descriptor.getDeclaringClass().getName();
    if (service.startsWith("weblogic.") || service.startsWith("javax.")) {
      return null;
    }
    return new T3Request(service, descriptor.getMethod().getName());
  }

  public String getService() {
    return service;
  }

  public String getMethod() {
    return method;
  }
}
