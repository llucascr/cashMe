# Imagem da API para produção (Railway ou qualquer host com Docker).
# Build: Maven + JDK 21. Os testes ficam de fora porque precisam de um PostgreSQL (rode `mvn test` no CI/local).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 cashme
COPY --from=build /app/target/cashme-api-*.jar app.jar
USER cashme
# A JVM usa até 75% da memória do container (o padrão é 25%).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
# O Railway define PORT; o application.yml usa 8080 quando não há PORT.
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
