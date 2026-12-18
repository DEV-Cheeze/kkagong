ARG JAVA_VERSION=21
FROM eclipse-temurin:${JAVA_VERSION}-jre

WORKDIR /app

# Path to a Spring Boot executable JAR, relative to the build context.
ARG JAR_FILE=build/libs/be-0.0.1-SNAPSHOT.jar
COPY --chown=10001:10001 ["${JAR_FILE}", "/app/app.jar"]

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
