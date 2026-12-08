# Build
FROM eclipse-temurin:25-jdk-jammy AS build
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon || true

COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test

# Runtime
FROM eclipse-temurin:25-jre-jammy
WORKDIR /app

RUN useradd -r -u 10001 autocase \
    && mkdir -p /tmp/autocase-uploads \
    && chown -R autocase:autocase /tmp/autocase-uploads
COPY --from=build /workspace/build/libs/*.jar /app/app.jar
USER autocase

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENV AUTOCASE_UPLOADS_DIR=/tmp/autocase-uploads
EXPOSE 8080
HEALTHCHECK --interval=20s --timeout=5s --start-period=60s --retries=5 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080' || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
