# Built once with network access; at review time it runs with --network none.
FROM maven:3.9-eclipse-temurin-21 AS deps
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:copy-dependencies -DoutputDirectory=/build/lib -DincludeScope=runtime

FROM eclipse-temurin:21-jre
COPY --from=deps /build/lib /opt/checkstyle/lib
COPY checkstyle.xml /opt/checkstyle/checkstyle.xml
COPY entrypoint.sh /opt/checkstyle/entrypoint.sh
RUN chmod 0555 /opt/checkstyle/entrypoint.sh
WORKDIR /tmp
ENTRYPOINT ["/opt/checkstyle/entrypoint.sh"]
