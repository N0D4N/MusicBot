# syntax=docker/dockerfile:1
FROM maven:3-eclipse-temurin-27-resolute AS build
WORKDIR /app

# Resolve dependencies in their own layer so source-only changes don't re-download them.
# The cache mount also keeps ~/.m2 between builds when the layer itself is invalidated (pom change).
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -P '!windows-natives' dependency:go-offline

COPY src src
# Tests already run in the Build and Test workflow.
RUN --mount=type=cache,target=/root/.m2 mvn -B -P '!windows-natives' package -DskipTests

FROM eclipse-temurin:27-jre-resolute
LABEL org.opencontainers.image.source="https://github.com/n0d4n/musicbot"

COPY --from=build /app/target/JMusicBot-Snapshot-All.jar /app/app.jar

# Declared last so a new commit doesn't invalidate the cached layers above.
ARG GIT_COMMIT=unknown
LABEL org.opencontainers.image.revision="${GIT_COMMIT}"
ENV GIT_COMMIT="${GIT_COMMIT}"

CMD ["java", "--enable-native-access=ALL-UNNAMED", "-Dconfig=/app/config/config.txt", "-jar", "/app/app.jar"]
