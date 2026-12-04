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
package co.elastic.otel;

import static io.opentelemetry.semconv.DeploymentAttributes.DEPLOYMENT_ENVIRONMENT_NAME;

import co.elastic.otel.config.ConfigLoggingAgentListener;
import co.elastic.otel.dynamicconfig.BlockableLogRecordExporter;
import co.elastic.otel.dynamicconfig.BlockableMetricExporter;
import co.elastic.otel.dynamicconfig.BlockableSpanExporter;
import co.elastic.otel.dynamicconfig.CentralConfig;
import co.elastic.otel.logging.AgentLog;
import co.elastic.otel.spanname.SpanNameSettings;
import co.elastic.otel.spanname.SpanNamingSpanExporter;
import com.google.auto.service.AutoService;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.resources.Resource;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.logging.Logger;

@AutoService(AutoConfigurationCustomizerProvider.class)
public class ElasticAutoConfigurationCustomizerProvider
    implements AutoConfigurationCustomizerProvider {

  private static final Logger logger =
      Logger.getLogger(ElasticAutoConfigurationCustomizerProvider.class.getName());

  private static final String DISABLED_RESOURCE_PROVIDERS = "otel.java.disabled.resource.providers";
  private static final String RUNTIME_EXPERIMENTAL_TELEMETRY =
      "otel.instrumentation.runtime-telemetry.emit-experimental-telemetry";
  private static final String METRIC_TEMPORALITY_PREFERENCE =
      "otel.exporter.otlp.metrics.temporality.preference";
  private static final String TRACES_SAMPLER = "otel.traces.sampler";

  // must match value in io.opentelemetry.contrib.stacktrace.StackTraceAutoConfig
  private static final String STACKTRACE_OTEL_FILTER =
      "otel.java.experimental.span-stacktrace.filter";
  static final String STACKTRACE_OTEL_DURATION =
      "otel.java.experimental.span-stacktrace.min.duration";
  static final String STACKTRACE_LEGACY1_DURATION =
      "elastic.otel.java.span-stacktrace.min.duration";
  static final String STACKTRACE_LEGACY2_DURATION =
      "elastic.otel.java.span.stacktrace.min.duration";

  // request body capture
  private static final String EDOT_CAPTURE_BODY_PREFIX = "elastic.otel.capture_body.";
  private static final String OTEL_CAPTURE_REQUEST_BODY_PREFIX =
      "otel.instrumentation.servlet.experimental.capture-request-body.";

  // messaging headers capture, option renamed in upstream 3.0
  static final String MESSAGING_HEADERS_OTEL =
      "otel.instrumentation.common.messaging.headers.included";
  static final String MESSAGING_HEADERS_LEGACY =
      "otel.instrumentation.messaging.experimental.capture-headers";

  private static final AttributeKey<String> DEPLOYMENT_LEGACY =
      AttributeKey.stringKey("deployment.environment");
  private static final String OTEL_JAVAAGENT_EXPERIMENTAL_INDY = "otel.javaagent.experimental.indy";

  @Override
  public void customize(AutoConfigurationCustomizer autoConfiguration) {
    // Order is important: headers and server certificate bypass need access to the unwrapped
    // exporters and must execute first
    autoConfiguration.addSpanExporterCustomizer(
        (exporter, config) -> {
          exporter = ElasticUserAgentHeader.configureIfPossible(exporter);
          exporter = ElasticVerifyServerCert.configureIfPossible(exporter, config);
          SpanNameSettings spanNameSettings = SpanNameSettings.getInstance();
          spanNameSettings.init(config);
          exporter = new SpanNamingSpanExporter(exporter, spanNameSettings);
          return BlockableSpanExporter.createCustomInstance(exporter);
        });
    autoConfiguration.addMetricExporterCustomizer(
        (exporter, config) -> {
          exporter = ElasticUserAgentHeader.configureIfPossible(exporter);
          exporter = ElasticVerifyServerCert.configureIfPossible(exporter, config);
          return BlockableMetricExporter.createCustomInstance(exporter);
        });
    autoConfiguration.addLogRecordExporterCustomizer(
        (exporter, config) -> {
          exporter = ElasticUserAgentHeader.configureIfPossible(exporter);
          exporter = ElasticVerifyServerCert.configureIfPossible(exporter, config);
          return BlockableLogRecordExporter.createCustomInstance(exporter);
        });

    autoConfiguration.addPropertiesCustomizer(
        ElasticAutoConfigurationCustomizerProvider::propertiesCustomizer);
    autoConfiguration.addResourceCustomizer(resourceProviders());
    // make sure this comes after anything that might set the service name
    autoConfiguration.addTracerProviderCustomizer(
        (providerBuilder, properties) -> {
          CentralConfig.init(providerBuilder, properties);
          AgentLog.addSpanLoggingIfRequired(providerBuilder, properties);
          return providerBuilder;
        });
  }

  static Map<String, String> propertiesCustomizer(ConfigProperties configProperties) {
    Map<String, String> config = new HashMap<>();

    experimentalTelemetry(config, configProperties);
    deltaMetricsTemporality(config, configProperties);
    resourceProviders(config, configProperties);
    spanStackTrace(config, configProperties);
    defaultSampler(config, configProperties);
    ConfigLoggingAgentListener.logTheConfig(
        configProperties.getBoolean(ConfigLoggingAgentListener.LOG_THE_CONFIG, true));
    indyInstrumentation(config, configProperties);
    messagingHeaders(config, configProperties);
    captureBody(config, configProperties);

    return config;
  }

  static BiFunction<Resource, ConfigProperties, Resource> resourceProviders() {
    return (resource, configProperties) -> {

      // duplicate deprecated deployment.environment to deployment.environment.name as a convenience
      String deploymentLegacy = resource.getAttribute(DEPLOYMENT_LEGACY);
      if (deploymentLegacy != null && resource.getAttribute(DEPLOYMENT_ENVIRONMENT_NAME) == null) {
        resource = resource.toBuilder().put(DEPLOYMENT_ENVIRONMENT_NAME, deploymentLegacy).build();
      }

      return resource;
    };
  }

  private static void experimentalTelemetry(
      Map<String, String> config, ConfigProperties configProperties) {
    // enable experimental telemetry metrics by default if not explicitly disabled
    boolean experimentalTelemetry =
        configProperties.getBoolean(RUNTIME_EXPERIMENTAL_TELEMETRY, true);
    config.put(RUNTIME_EXPERIMENTAL_TELEMETRY, Boolean.toString(experimentalTelemetry));
  }

  private static void deltaMetricsTemporality(
      Map<String, String> config, ConfigProperties configProperties) {
    // enable experimental telemetry metrics by default if not explicitly disabled
    String temporalityPreference =
        configProperties.getString(METRIC_TEMPORALITY_PREFERENCE, "DELTA");
    config.put(METRIC_TEMPORALITY_PREFERENCE, temporalityPreference);
  }

  private static void resourceProviders(
      Map<String, String> config, ConfigProperties configProperties) {
    Set<String> disabledResourceProviders =
        new HashSet<>(configProperties.getList(DISABLED_RESOURCE_PROVIDERS));

    // disable upstream distro name & version provider
    disabledResourceProviders.add(
        "io.opentelemetry.javaagent.tooling.resources.DistroResourceProvider");
    config.put(DISABLED_RESOURCE_PROVIDERS, String.join(",", disabledResourceProviders));
  }

  private static void defaultSampler(
      Map<String, String> config, ConfigProperties configProperties) {
    // enable EDOT default sampler by default if not explicitly disabled
    String sampler =
        configProperties.getString(
            TRACES_SAMPLER, "experimental_composite_parentbased_traceidratio");
    config.put(TRACES_SAMPLER, sampler);
  }

  private static void spanStackTrace(
      Map<String, String> config, ConfigProperties configProperties) {

    String value = configProperties.getString(STACKTRACE_OTEL_DURATION);
    if (value == null) {
      value = configProperties.getString(STACKTRACE_LEGACY1_DURATION);
      if (value != null) {
        warnLegacyOption(STACKTRACE_LEGACY1_DURATION, STACKTRACE_OTEL_DURATION);
      } else {
        value = configProperties.getString(STACKTRACE_LEGACY2_DURATION);
        if (value != null) {
          warnLegacyOption(STACKTRACE_LEGACY2_DURATION, STACKTRACE_OTEL_DURATION);
        }
      }
      config.put(STACKTRACE_OTEL_DURATION, value);
    }
  }

  private static void indyInstrumentation(
      Map<String, String> config, ConfigProperties configProperties) {
    boolean enabled = configProperties.getBoolean(OTEL_JAVAAGENT_EXPERIMENTAL_INDY, true);
    config.put(OTEL_JAVAAGENT_EXPERIMENTAL_INDY, Boolean.toString(enabled));
  }

  private static void messagingHeaders(
      Map<String, String> config, ConfigProperties configProperties) {
    // upstream 3.0 renamed the option to capture messaging headers, we keep supporting the legacy
    // option to avoid breaking users on upgrade. The new option has precedence when both are set.
    if (configProperties.getString(MESSAGING_HEADERS_OTEL) == null) {
      String legacy = configProperties.getString(MESSAGING_HEADERS_LEGACY);
      if (legacy != null) {
        warnLegacyOption(MESSAGING_HEADERS_LEGACY, MESSAGING_HEADERS_OTEL);
        config.put(MESSAGING_HEADERS_OTEL, legacy);
      }
    }
  }

  private static void captureBody(Map<String, String> config, ConfigProperties configProperties) {
    // maps the EDOT 'elastic.otel.capture_body.*' options to the upstream servlet instrumentation
    // options, an explicit upstream option set by the user has precedence.
    mapOption(
        config,
        configProperties,
        EDOT_CAPTURE_BODY_PREFIX + "enabled",
        OTEL_CAPTURE_REQUEST_BODY_PREFIX + "enabled");
    mapOption(
        config,
        configProperties,
        EDOT_CAPTURE_BODY_PREFIX + "max_size",
        OTEL_CAPTURE_REQUEST_BODY_PREFIX + "max-size");
    mapOption(
        config,
        configProperties,
        EDOT_CAPTURE_BODY_PREFIX + "media_types",
        OTEL_CAPTURE_REQUEST_BODY_PREFIX + "media-types.included");
  }

  private static void mapOption(
      Map<String, String> config, ConfigProperties configProperties, String from, String to) {
    String value = configProperties.getString(from);
    if (value != null && configProperties.getString(to) == null) {
      config.put(to, value);
    }
  }

  private static void warnLegacyOption(String legacy, String replacement) {
    logger.warning(
        "Configuration option '"
            + legacy
            + "' is deprecated and will be removed in a future release, use '"
            + replacement
            + "' instead.");
  }
}
