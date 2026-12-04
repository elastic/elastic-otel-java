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

import static co.elastic.otel.ElasticAutoConfigurationCustomizerProvider.propertiesCustomizer;
import static co.elastic.otel.ElasticAutoConfigurationCustomizerProvider.resourceProviders;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import co.elastic.otel.testing.OtelReflectionUtils;
import io.opentelemetry.javaagent.tooling.EmptyConfigProperties;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import io.opentelemetry.sdk.metrics.InstrumentType;
import io.opentelemetry.sdk.metrics.data.AggregationTemporality;
import io.opentelemetry.sdk.metrics.export.MetricExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.semconv.DeploymentAttributes;
import io.opentelemetry.semconv.incubating.DeploymentIncubatingAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class ElasticAutoConfigurationCustomizerProviderTest {

  @Test
  void defaultConfiguration() {
    Map<String, String> config = propertiesCustomizer(EmptyConfigProperties.INSTANCE);
    assertThat(config)
        .describedAs("upstream distro version resource provider must be disabled")
        .containsEntry(
            "otel.java.disabled.resource.providers",
            "io.opentelemetry.javaagent.tooling.resources.DistroResourceProvider");

    assertThat(config)
        .describedAs("runtime experimental metrics must be enabled")
        .containsEntry(
            "otel.instrumentation.runtime-telemetry.emit-experimental-telemetry", "true");

    assertThat(config)
        .describedAs("edot default sampler when not set by user")
        .containsEntry("otel.traces.sampler", "experimental_composite_parentbased_traceidratio");

    assertThat(config)
        .describedAs("does not enable http request body capture by default")
        .doesNotContainKey("elastic.otel.capture_body.enabled")
        .doesNotContainKey(
            "otel.instrumentation.servlet.experimental.capture-request-body.enabled");
  }

  @Test
  void disableCustomResourceProvider() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("otel.java.disabled.resource.providers", "my.disabled.provider.Provider");
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    String value = config.get("otel.java.disabled.resource.providers");
    assertThat(value)
        .satisfies(
            v ->
                assertThat(v.split(","))
                    .containsExactly(
                        "io.opentelemetry.javaagent.tooling.resources.DistroResourceProvider",
                        "my.disabled.provider.Provider"));
  }

  @Test
  void disableExperimentalRuntimeMetrics() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("otel.instrumentation.runtime-telemetry.emit-experimental-telemetry", "false");
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    String value = config.get("otel.instrumentation.runtime-telemetry.emit-experimental-telemetry");
    assertThat(value).isEqualTo("false");
  }

  @Test
  void ensureDefaultMetricTemporalityIsDelta() {
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(new HashMap<>()));
    String value = config.get("otel.exporter.otlp.metrics.temporality.preference");
    assertThat(value).isEqualTo("DELTA");
  }

  @Test
  void customizeMetricTemporalityPreference() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("otel.exporter.otlp.metrics.temporality.preference", "LOWMEMORY");
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    String value = config.get("otel.exporter.otlp.metrics.temporality.preference");
    assertThat(value).isEqualTo("LOWMEMORY");
  }

  @Test
  void customizeSampler() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("otel.traces.sampler", "always_off");
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    String value = config.get("otel.traces.sampler");
    assertThat(value).isEqualTo("always_off");
  }

  @Test
  void verifyDefaultTemporalityOverriddenToDelta() {
    try (OpenTelemetrySdk sdk =
        AutoConfiguredOpenTelemetrySdk.builder().build().getOpenTelemetrySdk()) {
      List<MetricExporter> metricExporters =
          OtelReflectionUtils.extractMetricExporters(sdk.getSdkMeterProvider());

      assertThat(metricExporters).hasSize(1);

      MetricExporter otlp = metricExporters.get(0);
      assertThat(otlp.getAggregationTemporality(InstrumentType.COUNTER))
          .isEqualTo(AggregationTemporality.DELTA);
      assertThat(otlp.getAggregationTemporality(InstrumentType.OBSERVABLE_COUNTER))
          .isEqualTo(AggregationTemporality.DELTA);
      assertThat(otlp.getAggregationTemporality(InstrumentType.HISTOGRAM))
          .isEqualTo(AggregationTemporality.DELTA);
      assertThat(otlp.getAggregationTemporality(InstrumentType.UP_DOWN_COUNTER))
          .isEqualTo(AggregationTemporality.CUMULATIVE);
      assertThat(otlp.getAggregationTemporality(InstrumentType.OBSERVABLE_UP_DOWN_COUNTER))
          .isEqualTo(AggregationTemporality.CUMULATIVE);
    }
  }

  @Test
  void legacyDeploymentEnvironment() {
    Resource input =
        Resource.builder()
            .put(DeploymentIncubatingAttributes.DEPLOYMENT_ENVIRONMENT, "test")
            .put("other", "other")
            .build();
    Resource resource = resourceProviders().apply(input, null);

    assertThat(resource.getAttributes())
        .hasSize(3)
        .describedAs("when legacy attribute set agent should send both")
        .containsEntry(DeploymentIncubatingAttributes.DEPLOYMENT_ENVIRONMENT, "test")
        .containsEntry(DeploymentAttributes.DEPLOYMENT_ENVIRONMENT_NAME, "test")
        .containsEntry("other", "other");
  }

  @Test
  void legacyDeploymentRemoveLegacyWhenBothSet() {
    Resource input =
        Resource.builder()
            .put(DeploymentIncubatingAttributes.DEPLOYMENT_ENVIRONMENT, "legacy")
            .put(DeploymentAttributes.DEPLOYMENT_ENVIRONMENT_NAME, "new")
            .put("other", "other")
            .build();
    Resource resource = resourceProviders().apply(input, null);
    assertThat(resource.getAttributes())
        .hasSize(3)
        .describedAs("when both attributes are set, agent should send them as-is")
        .containsEntry(DeploymentIncubatingAttributes.DEPLOYMENT_ENVIRONMENT, "legacy")
        .containsEntry(DeploymentAttributes.DEPLOYMENT_ENVIRONMENT_NAME, "new")
        .containsEntry("other", "other");
  }

  @Test
  void httpBodyCaptureOptionMapping() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("elastic.otel.capture_body.enabled", "true");
    userConfig.put("elastic.otel.capture_body.max_size", "4096");
    userConfig.put("elastic.otel.capture_body.media_types", "text/plain,application/json");
    Map<String, String> config =
        propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    assertThat(config)
        .containsEntry(
            "otel.instrumentation.servlet.experimental.capture-request-body.enabled", "true")
        .containsEntry(
            "otel.instrumentation.servlet.experimental.capture-request-body.max-size", "4096")
        .containsEntry(
            "otel.instrumentation.servlet.experimental.capture-request-body.media-types.included",
            "text/plain,application/json");
  }

  @Test
  void messagingHeadersNotSetByDefault() {
    Map<String, String> config = propertiesCustomizer(EmptyConfigProperties.INSTANCE);
    assertThat(config).doesNotContainKey("otel.instrumentation.common.messaging.headers.included");
  }

  @Test
  void legacyMessagingHeadersCapture() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put(
        "otel.instrumentation.messaging.experimental.capture-headers", "My_Header,Other");
    List<String> warnings = new ArrayList<>();
    Map<String, String> config = withCapturedWarnings(userConfig, warnings);
    assertThat(warnings)
        .describedAs("a warning must be issued when legacy option is used")
        .hasSize(1)
        .allSatisfy(
            w ->
                assertThat(w)
                    .contains("otel.instrumentation.messaging.experimental.capture-headers")
                    .contains("otel.instrumentation.common.messaging.headers.included"));
    assertThat(config)
        .describedAs("legacy option must be mapped to the new one")
        .containsEntry("otel.instrumentation.common.messaging.headers.included", "My_Header,Other");
  }

  @Test
  void messagingHeadersCaptureNewOptionHasPrecedence() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put("otel.instrumentation.messaging.experimental.capture-headers", "legacy");
    userConfig.put("otel.instrumentation.common.messaging.headers.included", "new");
    List<String> warnings = new ArrayList<>();
    Map<String, String> config = withCapturedWarnings(userConfig, warnings);
    assertThat(warnings).describedAs("no warning when new option is set").isEmpty();
    assertThat(config)
        .describedAs("new option set by user must not be overridden")
        .doesNotContainKey("otel.instrumentation.common.messaging.headers.included");
  }

  @Test
  void legacyStackTraceDurationWarning() {
    Map<String, String> userConfig = new HashMap<>();
    userConfig.put(ElasticAutoConfigurationCustomizerProvider.STACKTRACE_LEGACY1_DURATION, "10ms");
    List<String> warnings = new ArrayList<>();
    Map<String, String> config = withCapturedWarnings(userConfig, warnings);
    assertThat(config)
        .containsEntry(ElasticAutoConfigurationCustomizerProvider.STACKTRACE_OTEL_DURATION, "10ms");
    assertThat(warnings).hasSize(1);
  }

  private static Map<String, String> withCapturedWarnings(
      Map<String, String> userConfig, List<String> warnings) {
    Logger logger = Logger.getLogger(ElasticAutoConfigurationCustomizerProvider.class.getName());
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
              warnings.add(record.getMessage());
            }
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    logger.addHandler(handler);
    try {
      return propertiesCustomizer(DefaultConfigProperties.createFromMap(userConfig));
    } finally {
      logger.removeHandler(handler);
    }
  }
}
