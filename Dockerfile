FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY broker-core broker-core
COPY home-cloud home-cloud
RUN ./gradlew :home-cloud:bootJar --no-daemon

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /src/home-cloud/build/libs/home-cloud.jar app.jar
EXPOSE 7410
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
