FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /workspace

# Cache Maven reactor metadata and third-party dependencies before copying sources
COPY pom.xml ./
COPY libs/common-lib/pom.xml libs/common-lib/
COPY infra/eureka-server/pom.xml infra/eureka-server/
COPY infra/api-gateway/pom.xml infra/api-gateway/
COPY services/assignment-service/pom.xml services/assignment-service/
COPY services/incident-service/pom.xml services/incident-service/
COPY services/major-incident-service/pom.xml services/major-incident-service/
COPY services/rca-service/pom.xml services/rca-service/
COPY services/dashboard-service/pom.xml services/dashboard-service/

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl infra/eureka-server dependency:go-offline

COPY infra/eureka-server/src infra/eureka-server/src

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -pl infra/eureka-server package -DskipTests \
    && java -Djarmode=tools -jar infra/eureka-server/target/*.jar extract --layers --application-filename app.jar --destination extracted

FROM eclipse-temurin:17-jre-alpine AS runtime
RUN apk add --no-cache curl \
    && addgroup -S icc \
    && adduser -S icc -G icc

WORKDIR /app
COPY --from=builder --chown=icc:icc /workspace/extracted/dependencies/ ./
COPY --from=builder --chown=icc:icc /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=icc:icc /workspace/extracted/application/ ./

USER icc
EXPOSE 8761

ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=4 \
    CMD curl -fsS http://127.0.0.1:8761/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
