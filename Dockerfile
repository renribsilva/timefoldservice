# ==========================================
# Build
# ==========================================
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /workspace

COPY pom.xml .
COPY src ./src

RUN mvn -B -DskipTests package

# ==========================================
# Runtime
# ==========================================
FROM eclipse-temurin:21-jre

WORKDIR /work

COPY --from=build /workspace/target/quarkus-app/ ./

ENV QUARKUS_HTTP_HOST=0.0.0.0
ENV QUARKUS_HTTP_PORT=8080

EXPOSE 8080

USER 1001

ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
