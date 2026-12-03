FROM node:22-alpine AS ui
WORKDIR /ui
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ .
RUN npm run build
FROM maven:3.9-eclipse-temurin-17 AS server
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -q test-compile dependency:copy-dependencies && java -cp 'target/classes:target/test-classes:target/dependency/*' desk.LedgerTest
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=server /src/target/classes classes
COPY --from=server /src/target/dependency lib
COPY --from=ui /ui/dist web
ENV HOST=0.0.0.0 WEB_DIR=/app/web DATA_DIR=/data
CMD ["java","-cp","classes:lib/*","desk.Main"]
