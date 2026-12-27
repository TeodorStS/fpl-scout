# Website stage: turns the TypeScript into plain files for the browser.
FROM node:22-slim AS website
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
# No package may run a script of its own here.
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY frontend .
RUN npm run build

# Build stage: has the JDK and Maven, and is thrown away afterwards.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY src/main src/main
COPY --from=website /src/dist src/main/resources/static
# Tests need Docker themselves, so they run before the image is built, not inside it.
RUN mvn -B -q package -Dmaven.test.skip=true

# Runtime stage: a JRE and the jar, run by a user without privileges.
FROM eclipse-temurin:17-jre
RUN useradd --system --no-create-home --shell /usr/sbin/nologin fplscout
WORKDIR /app
COPY --from=build /src/target/fplscout-*.jar app.jar
USER fplscout
# The heap may use at most half of the container's memory limit; the serial collector suits a small app.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
