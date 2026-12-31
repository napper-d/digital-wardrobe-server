FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /build

COPY pom.xml maven-settings.xml ./
COPY src ./src

RUN mvn -s maven-settings.xml -B -DskipTests package

FROM eclipse-temurin:21-jre

WORKDIR /app

ENV TZ=Asia/Shanghai \
    SERVER_PORT=8080 \
    STORAGE_LOCAL_DIR=/app/data/photos

COPY --from=build /build/target/digital-wardrobe-server-1.0.0.jar /app/app.jar

RUN mkdir -p /app/data/photos

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
