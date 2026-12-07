# Built once with network access; at review time it runs with --network none.
FROM maven:3.9-eclipse-temurin-21 AS deps
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:copy-dependencies -DoutputDirectory=/build/lib -DincludeScope=runtime
# FindSecBugs is a SpotBugs plugin: it must be a plugin jar, not on the application classpath.
RUN mkdir -p /build/plugins && cp /build/lib/findsecbugs-plugin-*.jar /build/plugins/ && rm /build/lib/findsecbugs-plugin-*.jar

# A JDK (not JRE) is required: compilation uses javac as a fallback and ECJ needs the JDK's class library.
FROM eclipse-temurin:21-jdk
COPY --from=deps /build/lib /opt/spotbugs/lib
COPY --from=deps /build/plugins /opt/spotbugs/plugins
COPY entrypoint.sh /opt/spotbugs/entrypoint.sh
RUN chmod 0555 /opt/spotbugs/entrypoint.sh
WORKDIR /tmp
ENTRYPOINT ["/opt/spotbugs/entrypoint.sh"]
