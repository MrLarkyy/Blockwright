FROM eclipse-temurin:25-jre

# libgl1: the client creates its OpenGL bindings at startup, headless or not.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl libgl1 socat \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --create-home blockwright \
    && mkdir /cache \
    && chown blockwright /cache

# The host's :cli:installDist output, passed as the named build context `dist`. A Windows build context has no
# executable bits, hence --chmod. The client itself is downloaded at runtime into /cache.
COPY --from=dist --chmod=755 / /opt/blockwright/
COPY --chmod=755 entrypoint.sh /usr/local/bin/entrypoint.sh

ENV XDG_CACHE_HOME=/cache \
    PATH=/opt/blockwright/bin:$PATH

USER blockwright
ENTRYPOINT ["sh", "/usr/local/bin/entrypoint.sh"]
