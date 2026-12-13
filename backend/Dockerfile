FROM eclipse-temurin:21-jdk-alpine@sha256:c07bb82e004a166b5d3d63b84ad70e2e822f228505e2e0c0b8dfdc2890d22f13 AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline
COPY src src
# Tests run independently in CI; Docker build does not require a nested Docker daemon.
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70
RUN addgroup -S fixhere && adduser -S -G fixhere fixhere \
    && mkdir -p /app/uploads && chown -R fixhere:fixhere /app
WORKDIR /app
COPY --from=build --chown=fixhere:fixhere /workspace/target/fixhere-backend-0.1.0-SNAPSHOT.jar app.jar
USER fixhere
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
