# syntax=docker/dockerfile:1
# chat-service: Java 21, CTE1 server + text ReAct agent (ADR 0004, 0005). Build context = repository root.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY libs/protocol-java libs/protocol-java
COPY libs/config-java libs/config-java
# the root aggregator lists every module; only their poms are needed for this build
COPY db/pom.xml db/pom.xml
COPY services/web/pom.xml services/web/pom.xml
COPY services/chat-service services/chat-service
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl services/chat-service -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app app
WORKDIR /app
COPY --from=build /src/services/chat-service/target/chat-service.jar /app/chat-service.jar
COPY --from=build /src/services/chat-service/target/lib /app/lib
# secrets come from secret-registry-service at start (ADR 0018); compose passes the secret-registry context
COPY --from=secret-registry /usr/local/bin/secret-env /usr/local/bin/secret-env
USER app
# prompts are mounted from the repository (chat.promptsDir), so editing them needs only a restart (CH-17)
ENTRYPOINT ["secret-env", "DB_CHAT_RO_PASSWORD", "--"]
CMD ["java", "-cp", "/app/chat-service.jar:/app/lib/*", "com.chattoexplore.chat.Main"]
