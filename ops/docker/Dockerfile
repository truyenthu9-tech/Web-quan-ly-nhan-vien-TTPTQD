FROM eclipse-temurin:25-jre-jammy
ARG JAR
WORKDIR /opt/ptqd
COPY ${JAR} app.jar
COPY --chmod=755 ops/docker/health.sh /usr/local/bin/ptqd-health
RUN mkdir -p /opt/ptqd/work /var/lib/ptqd/imports && chown -R 10001:10001 /opt/ptqd/work /var/lib/ptqd
USER 10001:10001
ENTRYPOINT ["java", "-Xmx256m", "-jar", "app.jar"]
