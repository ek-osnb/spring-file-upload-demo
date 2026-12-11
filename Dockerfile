# ---------- Build stage ----------
FROM eclipse-temurin:25-jdk AS build

WORKDIR /build

COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline

COPY src src
RUN ./mvnw -B -q package -DskipTests

# ---------- Runtime stage ----------
FROM eclipse-temurin:25-jre

RUN groupadd --system app \
    && useradd --system --gid app --no-create-home app

WORKDIR /app

# Without the azure profile, the app saves the images in /app/uploads (LocalFileStorage).
# /app belongs to root, so create the folder here and let the app user write to it.
RUN mkdir uploads && chown app:app uploads

COPY --from=build --chown=app:app /build/target/*.jar app.jar
USER app

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
