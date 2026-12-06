FROM maven:3.9.12-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
# Chỉ đóng gói template dùng biến môi trường; không đưa cấu hình cá nhân vào image.
COPY docs/application-example.properties ./src/main/resources/application.properties
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
RUN groupadd --gid 10001 scrum && useradd --uid 10001 --gid scrum --no-create-home scrum
COPY --from=build --chown=scrum:scrum /build/target/jira-0.0.1-SNAPSHOT.jar /app/app.jar
USER scrum
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
