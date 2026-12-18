# JDK, Maven and Gradle come from their official Docker Hub images.
ARG JDK=21
ARG GRADLE=false

FROM eclipse-temurin:${JDK}-jdk AS jdk
FROM maven:3.9-eclipse-temurin-21 AS maven

FROM gradle:9-jdk21 AS gradle-true
RUN mkdir /out && cp -a /opt/gradle /out/gradle
FROM maven AS gradle-false
RUN mkdir /out
FROM gradle-${GRADLE} AS gradle

# Only what is copied here is added to the sandbox.
FROM scratch
COPY --from=jdk /opt/java/openjdk /opt/java/openjdk
COPY --from=maven /usr/share/maven /opt/maven
COPY --from=gradle /out/ /opt/
COPY setup.sh /opt/java-kit/setup.sh
ENV JAVA_HOME=/opt/java/openjdk
