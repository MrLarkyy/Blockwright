FROM eclipse-temurin:25-jre

# No server jar and no eula.txt here: both exist only at runtime, after the operator's explicit acceptance.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --create-home blockwright \
    && mkdir /cache /world /srv/run \
    && chown blockwright /cache /world /srv/run

COPY --chmod=755 entrypoint.sh /usr/local/bin/entrypoint.sh

USER blockwright
ENTRYPOINT ["sh", "/usr/local/bin/entrypoint.sh"]
