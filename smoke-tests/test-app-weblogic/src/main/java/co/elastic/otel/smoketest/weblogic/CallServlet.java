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
import javax.naming.NamingException;

/**
 * HTTP endpoint calling the remote EJB of another WebLogic instance over T3, see {@link
 * RemoteCaller}.
 *
 * <p>GET {@code /call?url=t3://host:7001&message=hello&count=3}, where the optional {@code count}
 * is the number of consecutive calls, one result per line is returned.
 */
public class CallServlet extends HttpServlet {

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

    // number of consecutive calls to the remote EJB in the same request
    int count = 1;
    String countParam = req.getParameter("count");
    if (countParam != null) {
      try {
        count = Integer.parseInt(countParam);
      } catch (NumberFormatException e) {
        resp.sendError(400, "invalid 'count' parameter: " + countParam);
        return;
      }
    }

    try {
      String result = RemoteCaller.call(url, message, count);
      resp.setStatus(200);
      resp.setContentType("text/plain");
      resp.getWriter().write(result);
    } catch (NamingException | RuntimeException e) {
      throw new ServletException("remote call to " + url + " failed", e);
    }
  }
}
