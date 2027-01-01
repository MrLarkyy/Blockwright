# The headless client image. Two targets share `base`; the client itself is downloaded at runtime into /cache.
#   release (default) - the Linux release archive, passed in a folder of its own as the named build context `dist`
#   task              - the host's :cli:installDist output as `dist`, on a separate Java runtime (compose.task.yml)

# The OS under eclipse-temurin:25-jre, so the Java runtime copied into `task` matches its libraries.
FROM ubuntu:26.04 AS base

# The client needs OpenGL (Mesa renders in software), an X server and the X libraries AWT loads.
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl libgl1 libglx-mesa0 libgl1-mesa-dri \
        libxtst6 libxi6 libxrender1 socat tini xvfb \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --create-home blockwright \
    && mkdir /cache \
    && chown blockwright /cache

ENV XDG_CACHE_HOME=/cache \
    LIBGL_ALWAYS_SOFTWARE=1 \
    GALLIUM_DRIVER=llvmpipe \
    PATH=/opt/blockwright/bin:$PATH

# Downloaded client files stay out of the container's own layer, so they cannot be committed into an image. The one
# exception is the native libraries a running client unpacks into its run directory under /tmp.
VOLUME /cache
EXPOSE 8080

# A Windows build context has no executable bits, hence --chmod.
COPY --chmod=755 entrypoint.sh healthcheck.sh /usr/local/bin/
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=3 CMD ["sh", "/usr/local/bin/healthcheck.sh"]
# -s: still reaps orphans when `--init` puts another process first.
ENTRYPOINT ["tini", "-s", "--", "/usr/local/bin/entrypoint.sh"]

FROM base AS task
COPY --from=eclipse-temurin:25-jre /opt/java/openjdk /opt/java/openjdk
ENV JAVA_HOME=/opt/java/openjdk
COPY --from=dist --chmod=755 / /opt/blockwright/
USER blockwright

FROM base AS release
ARG TARGETARCH
RUN --mount=type=bind,from=dist,target=/dist \
    case "$TARGETARCH" in \
        amd64) classifier=linux-x64 ;; \
        arm64) classifier=linux-arm64 ;; \
        *) echo "unsupported architecture: $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    set -- /dist/blockwright-*-"$classifier".tar.gz; \
    if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then \
        echo "the dist context must hold exactly one blockwright-*-$classifier.tar.gz" >&2; exit 1; \
    fi; \
    mkdir /opt/blockwright && tar -xzf "$1" -C /opt/blockwright --strip-components=1 --no-same-owner
LABEL org.opencontainers.image.title="Blockwright" \
    org.opencontainers.image.source="https://github.com/MrLarkyy/Blockwright" \
    org.opencontainers.image.licenses="Apache-2.0"
USER blockwright
