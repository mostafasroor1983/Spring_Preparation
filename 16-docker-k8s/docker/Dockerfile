# syntax=docker/dockerfile:1.6
# ---------- build stage ----------
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl 16-docker-k8s -am package -DskipTests \
 && java -Djarmode=layertools -jar 16-docker-k8s/target/16-docker-k8s-1.0.0.jar extract --destination /layers

# ---------- runtime stage: JRE only, no build tools, no shell needed at runtime ----------
FROM eclipse-temurin:17-jre-jammy
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app app
WORKDIR /app
# least-frequently-changing layers first => better cache hits, smaller pushes
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER 10001
EXPOSE 8080 8081
# Container-aware heap sizing; exit on OOM so Kubernetes restarts a clean JVM
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:+UseG1GC"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
