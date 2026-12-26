FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY db ./db
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/wechatpay-v3-sim-0.1.0.jar /app/app.jar
COPY fixtures/dev /app/fixtures/dev
ENV SIM_ADMIN_TOKEN=""
VOLUME ["/data"]
EXPOSE 18080
ENTRYPOINT ["java", "-Dfile.encoding=UTF-8", "-jar", "/app/app.jar", "--sim.storage.db-path=/data/wechatpay-sim.db"]
