# syntax=docker/dockerfile:1
# A stock image (mysql, redis, flyway) plus secret-env, so its entrypoint can fetch secrets from
# secret-registry-service instead of .env (ADR 0018). Built by compose with BASE and the secret-registry context.
ARG BASE
FROM ${BASE}
COPY --from=secret-registry /usr/local/bin/secret-env /usr/local/bin/secret-env
