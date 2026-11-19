FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY . .
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon :modules:contracts:bootJar

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN apk add --no-cache wget 'brotli-libs=1.2.1-r0'
COPY --from=build /workspace/modules/contracts/build/libs/contracts-0.0.1-SNAPSHOT.jar /app/app.jar
USER 10001:10001
EXPOSE 443
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
