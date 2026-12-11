FROM docker.elastic.co/wolfi/chainguard-base:latest@sha256:b11f2799636c6d3ffbbd99e19ff9d2515821a07fbb9fe1eb60aaaba9f9c8c69b
ARG JAR_FILE
ARG EXTENSION_JAR_FILE
COPY --chown=65532:65532 ${JAR_FILE} /javaagent.jar
COPY --chown=65532:65532 ${EXTENSION_JAR_FILE} /extensions/elastic-otel-agentextension.jar
# Use wolfi's "nonroot" user/group to satisfy k8s runAsNonRoot security policies.
USER 65532:65532
RUN chmod go+r /javaagent.jar /extensions
