FROM maven:3.9-eclipse-temurin-11 AS build
WORKDIR /src
COPY pom.xml .
COPY src ./src
COPY resources ./resources
RUN mvn -q clean package -DskipTests

FROM eclipse-temurin:11-jre
WORKDIR /app
COPY --from=build /src/target/plc-analyzer-0.1-jar-with-dependencies.jar ./iba.jar

ENTRYPOINT ["java", "-Xmx3072m", "-jar", "iba.jar"]