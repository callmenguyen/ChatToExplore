# syntax=docker/dockerfile:1
# web: Servlet/JSP on Tomcat 9, Java 21 (ADR 0002). Build context = repository root.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY libs/protocol-java libs/protocol-java
COPY libs/config-java libs/config-java
COPY db db
# the root aggregator lists every module; only its pom is needed for this build
COPY services/chat-service/pom.xml services/chat-service/pom.xml
COPY services/web services/web
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl services/web -am package -DskipTests

FROM tomcat:9.0-jdk21-temurin
RUN rm -rf /usr/local/tomcat/webapps/* \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --create-home app \
    # legacy image folder mounted by META-INF/context.xml (figure editing is locked; the folder must exist)
    && mkdir -p /home/app/FinalProject/images \
    && chown -R app:app /usr/local/tomcat /home/app
COPY --from=build --chown=app:app /src/services/web/target/FinalProject.war /usr/local/tomcat/webapps/ROOT.war
# secrets come from secret-registry-service at start (ADR 0018); compose passes the secret-registry context
COPY --from=secret-registry /usr/local/bin/secret-env /usr/local/bin/secret-env
USER app
EXPOSE 8080
ENTRYPOINT ["secret-env", "DB_APP_RW_PASSWORD", "REDIS_PASSWORD", "--"]
CMD ["catalina.sh", "run"]
