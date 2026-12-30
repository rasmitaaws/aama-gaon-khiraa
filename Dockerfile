FROM node:22-slim AS web
WORKDIR /web
COPY frontend/package.json ./
RUN npm install
COPY frontend ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS java
WORKDIR /app
COPY backend ./
RUN mvn -q package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=java /app/target/dairy.jar ./
COPY --from=java /app/target/lib ./lib
COPY --from=web /web/dist ./web
RUN useradd --system dairy
USER dairy
EXPOSE 8080
CMD ["java", "-XX:MaxRAMPercentage=65", "-XX:+UseSerialGC", "-jar", "dairy.jar"]
