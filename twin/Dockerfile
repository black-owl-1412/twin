# Build from the repository root:  docker build -f twin/Dockerfile -t twin/twin .

# The dashboard, built once; twin serve serves the files.
FROM node:22-alpine AS dashboard
WORKDIR /dashboard
COPY dashboard/package.json dashboard/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY dashboard/ ./
RUN npx ng build

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY payment-service/pom.xml payment-service/
COPY corpus/pom.xml corpus/
COPY twin/pom.xml twin/
RUN ./mvnw -B -q -N install && ./mvnw -B -q -pl twin -am dependency:go-offline -Dmaven.test.skip=true || true
COPY payment-service/src payment-service/src
COPY corpus/src corpus/src
COPY twin/src twin/src
# The twin jar plus the corpus generator, so the image can create its own corpus.
RUN ./mvnw -B -q -pl twin -am package -Dmaven.test.skip=true -Dspotless.check.skip=true

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
COPY --from=build /src/twin/target/twin.jar /app/twin.jar
COPY --from=build /src/corpus/target/corpus.jar /app/corpus.jar
COPY --from=dashboard /dashboard/dist/dashboard/browser /app/dashboard
WORKDIR /work
RUN chown app /work
USER app
# twin starts the two payment-service versions as sibling containers: run it with the Docker socket mounted
# (see docker-compose.yml).
ENTRYPOINT ["java", "-Xmx384m", "-jar", "/app/twin.jar"]
