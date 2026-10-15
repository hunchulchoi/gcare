# gcare demo image: Maven(JDK 8) build -> Tomcat 9 (JDK 8). Secrets come from the runtime environment only.
FROM maven:3.9.9-eclipse-temurin-8 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B -q -DskipTests package \
 && mvn -B -q dependency:copy -Dartifact=org.postgresql:postgresql:42.7.4 -DoutputDirectory=/drivers

FROM tomcat:9.0-jdk8-temurin
ENV TZ=Asia/Seoul
RUN rm -rf /usr/local/tomcat/webapps/*
COPY --from=build /drivers/postgresql-42.7.4.jar /usr/local/tomcat/lib/
COPY deploy/context.xml /usr/local/tomcat/conf/context.xml
COPY deploy/setenv.sh /usr/local/tomcat/bin/setenv.sh
COPY --from=build /src/target/gcare.war /usr/local/tomcat/webapps/ROOT.war
EXPOSE 8080
