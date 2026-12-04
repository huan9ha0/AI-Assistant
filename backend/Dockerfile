# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml ./
COPY backend/pom.xml backend/
COPY backend/commons/pom.xml backend/commons/
COPY backend/commons/commons-core/pom.xml backend/commons/commons-core/
COPY backend/commons/commons-core/src/main/ backend/commons/commons-core/src/main/
COPY backend/commons/commons-web/pom.xml backend/commons/commons-web/
COPY backend/commons/commons-web/src/main/ backend/commons/commons-web/src/main/
COPY backend/ai-service/pom.xml backend/ai-service/
COPY backend/ai-service/src/main/ backend/ai-service/src/main/
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl backend/ai-service -am -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/backend/ai-service/target/ai-service-*.jar app.jar
EXPOSE 8103
ENTRYPOINT ["java", "-jar", "app.jar"]
