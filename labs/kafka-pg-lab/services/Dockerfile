# Tek Dockerfile, üç servis: docker build --build-arg SERVICE=trade-service -t lab/trade-service:dev .
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY platform-proto/pom.xml platform-proto/
COPY customer-service/pom.xml customer-service/
COPY wallet-service/pom.xml wallet-service/
COPY trade-service/pom.xml trade-service/
# Bağımlılıkları ayrı katmanda indir: kod değişince tekrar indirilmez
RUN mvn -B -q dependency:go-offline -DexcludeArtifactIds=platform-proto || true
COPY . .
ARG SERVICE
RUN mvn -B -q -pl ${SERVICE} -am package -DskipTests

FROM eclipse-temurin:21-jre
ARG SERVICE
RUN useradd -r -u 1001 app
COPY --from=build /src/${SERVICE}/target/app.jar /app/app.jar
USER 1001
# Container belleğine göre heap: limitin %75'i (Modül 7'de konuşacağız)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080 8081 9090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
