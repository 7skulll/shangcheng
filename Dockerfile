FROM eclipse-temurin:21.0.10_7-jre
WORKDIR /app
COPY target/mall.jar mall.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "mall.jar"]
