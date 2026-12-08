FROM maven:3-eclipse-temurin-27-resolute AS build
COPY src /app/src
COPY pom.xml /app

RUN mvn -f /app/pom.xml clean install

FROM eclipse-temurin:27-jre-resolute
LABEL org.opencontainers.image.source="https://github.com/n0d4n/musicbot"

COPY --from=build /app/target/JMusicBot-Snapshot-All.jar /app/app.jar

# Declared last so a new commit doesn't invalidate the cached layers above.
ARG GIT_COMMIT=unknown
LABEL org.opencontainers.image.revision="${GIT_COMMIT}"
ENV GIT_COMMIT="${GIT_COMMIT}"

CMD ["java", "--enable-native-access=ALL-UNNAMED", "-Dconfig=/app/config/config.txt", "-jar", "/app/app.jar"]