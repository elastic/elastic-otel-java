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

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Hashtable;
import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;

/**
 * Calls the remote EJB of another WebLogic instance over T3.
 *
 * <p>GET {@code /call?url=t3://host:7001&message=hello}
 */
public class CallServlet extends HttpServlet {

  // loaded by name at runtime, the class is provided by WebLogic
  private static final String WL_CONTEXT_FACTORY = "weblogic.jndi.WLInitialContextFactory";

  @Override
  protected void doGet(HttpServletRequest req, HttpServletResponse resp)
      throws ServletException, IOException {
    String url = req.getParameter("url");
    if (url == null || url.isEmpty()) {
      resp.sendError(400, "missing 'url' parameter, for example t3://host:7001");
      return;
    }
    String message = req.getParameter("message");
    if (message == null) {
      message = "hello";
    }

    try {
      String result = callRemote(url, message);
      resp.setStatus(200);
      resp.setContentType("text/plain");
      resp.getWriter().write(result);
    } catch (NamingException | RuntimeException e) {
      throw new ServletException("remote call to " + url + " failed", e);
    }
  }

  private static String callRemote(String url, String message) throws NamingException {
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
      return echo.echo(message);
    } finally {
      ctx.close();
    }
  }

  private static String getenv(String name, String defaultValue) {
    String value = System.getenv(name);
    return value != null ? value : defaultValue;
  }
}
