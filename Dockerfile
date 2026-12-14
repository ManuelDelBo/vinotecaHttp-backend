# Stage 1: Build - compila el proyecto con Maven
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Runtime - ejecuta solo el jar generado
FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
# El proceso no corre como root: usuario sin shell ni directorio propio. La app no escribe en disco
# (las imagenes van a Cloudinary), asi que no necesita permisos de escritura en /app.
RUN groupadd --system app && useradd --system --gid app --no-create-home --shell /usr/sbin/nologin app
USER app
# La imagen arranca con el perfil de produccion (sin Swagger); compose.yaml fija el mismo.
# El desarrollo local, con Swagger, se hace desde el IDE o Maven.
ENV SPRING_PROFILES_ACTIVE=prod
# Puerto de Spring Boot (server.port en application.yaml). compose.yaml lo publica como 8080 en el equipo.
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
