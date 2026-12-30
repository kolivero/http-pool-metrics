# Builds both demo apps. The build context is the repository root.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon :demo:caller:bootJar :demo:downstream:bootJar

FROM eclipse-temurin:21-jre AS caller
COPY --from=build /src/demo/caller/build/libs/caller-*-SNAPSHOT.jar /app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "/app.jar"]

FROM eclipse-temurin:21-jre AS downstream
COPY --from=build /src/demo/downstream/build/libs/downstream-*-SNAPSHOT.jar /app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "/app.jar"]
