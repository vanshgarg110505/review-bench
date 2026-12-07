FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml .
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 reviewbench
WORKDIR /app
COPY --from=build /build/target/reviewbench-backend-*.jar app.jar
COPY dataset /app/dataset
RUN mkdir -p /app/workspace && chown -R reviewbench /app/workspace
USER reviewbench
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
