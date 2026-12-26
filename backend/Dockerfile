FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew ./
COPY gradle/wrapper/ gradle/wrapper/
COPY backend/build.gradle backend/settings.gradle ./
COPY backend/src/main/ src/main/
RUN sed -i 's/\r$//' gradlew && sh gradlew --no-daemon --max-workers=2 -Pneon bootJar

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/agroshift-backend-*.jar /app/agroshift.jar
USER 10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=55","-jar","/app/agroshift.jar"]
