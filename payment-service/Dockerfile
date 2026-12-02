# Build from the repository root:  docker build -f payment-service/Dockerfile -t twin/payment-service .
# Stage 1 compiles with the Maven wrapper, so the host needs only Docker.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY payment-service/pom.xml payment-service/
# Download dependencies in their own layer: it is reused until a pom changes.
RUN ./mvnw -B -q -N install && ./mvnw -B -q -f payment-service/pom.xml dependency:go-offline
COPY payment-service/src payment-service/src
RUN ./mvnw -B -q -f payment-service/pom.xml package -DskipTests -Dspotless.check.skip=true

# Stage 2 is only a JRE and the jar, running as a non-root user.
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
COPY --from=build /src/payment-service/target/payment-service-*-exec.jar /app/app.jar
USER app
EXPOSE 8080
# 256 MB is plenty for this service, and keeps two twins + two databases + Llama inside a laptop's memory.
ENTRYPOINT ["java", "-Xmx256m", "-jar", "/app/app.jar"]
