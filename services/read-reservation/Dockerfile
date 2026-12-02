FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY proto ./proto
WORKDIR /build/services/read-reservation
COPY services/read-reservation/pom.xml .
COPY services/read-reservation/src ./src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/services/read-reservation/target/read-reservation.jar app.jar
EXPOSE 50051
USER 1000
ENTRYPOINT ["java", "-jar", "app.jar"]
