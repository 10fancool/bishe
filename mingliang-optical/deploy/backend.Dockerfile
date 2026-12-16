FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY backend ./backend
ARG MODULE
RUN mvn -B -f backend/pom.xml -pl ${MODULE} -am -DskipTests package

FROM eclipse-temurin:17-jre
ARG MODULE
WORKDIR /app
COPY --from=build /src/backend/${MODULE}/target/${MODULE}.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
