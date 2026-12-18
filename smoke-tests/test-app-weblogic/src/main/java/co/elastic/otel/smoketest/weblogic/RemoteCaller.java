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
package co.elastic.otel.smoketest.weblogic;

import java.util.Hashtable;
import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;

/**
 * Calls the remote EJB of another WebLogic instance over T3.
 *
 * <p>This class does not depend on the servlet API, which is the only part that differs between the
 * {@code javax} and {@code jakarta} variants of the application: the servlets only delegate to it.
 */
public class RemoteCaller {

  // loaded by name at runtime, the class is provided by WebLogic
  private static final String WL_CONTEXT_FACTORY = "weblogic.jndi.WLInitialContextFactory";

  private RemoteCaller() {}

  /**
   * Calls the remote EJB {@code count} times in a row.
   *
   * @param url the T3 url of the remote instance, for example {@code t3://host:7001}
   * @param message the message sent to the EJB
   * @param count the number of consecutive calls
   * @return the result of each call, one per line
   */
  public static String call(String url, String message, int count) throws NamingException {
    Hashtable<String, String> env = new Hashtable<>();
    env.put(Context.INITIAL_CONTEXT_FACTORY, WL_CONTEXT_FACTORY);
    env.put(Context.PROVIDER_URL, url);
    // The call is anonymous by default, the sample domain allows it. Credentials are only used when
    // provided with environment variables.
    if (System.getenv("WLS_USER") != null) {
      env.put(Context.SECURITY_PRINCIPAL, getenv("WLS_USER", "weblogic"));
      env.put(Context.SECURITY_CREDENTIALS, getenv("WLS_PASSWORD", "Welcome12345"));
    }

    Context ctx = new InitialContext(env);
    try {
      EchoRemote echo = (EchoRemote) ctx.lookup(EchoRemote.JNDI_NAME);
      StringBuilder result = new StringBuilder();
      for (int i = 0; i < count; i++) {
        if (i > 0) {
          result.append('\n');
        }
        result.append(echo.echo(message));
      }
      return result.toString();
    } finally {
      ctx.close();
    }
  }

  private static String getenv(String name, String defaultValue) {
    String value = System.getenv(name);
    return value != null ? value : defaultValue;
  }
}
