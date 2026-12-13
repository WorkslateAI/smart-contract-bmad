FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /workspace
COPY . .
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon :modules:contracts:bootJar

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN apk add --no-cache wget 'brotli-libs=1.2.1-r0'
COPY --from=build /workspace/modules/contracts/build/libs/contracts-0.0.1-SNAPSHOT.jar /app/app.jar
# Give the runtime user a passwd entry and writable home: the Camunda OAuth
# credentials provider caches tokens under ~/.camunda, and without a home
# directory Java falls back to user.home=/, failing with
# AccessDeniedException: /.camunda on every authenticated cluster call.
RUN addgroup -g 10001 appgroup && adduser -D -H -h /home/appuser -u 10001 -G appgroup appuser \
    && mkdir -p /home/appuser && chown 10001:10001 /home/appuser
USER 10001:10001
EXPOSE 443
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
