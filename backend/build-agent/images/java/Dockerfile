# Java build image: JDK, Gradle and Maven with the libraries of the exercise templates, usable without a network.
# The build context is the directory of the exercise templates, see README.md.
FROM gradle:9-jdk25@sha256:252142bf1c383d09281569bafad41e4cd4e5bb1e08f275fe3e735adb761e20e4 AS gradle
FROM maven:3-eclipse-temurin-25@sha256:76d19431f9ac48f100fc7b0ba10590c643816dfbe302edc8edeca954c4772cbd AS maven

FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS tools
COPY --from=gradle /opt/gradle /opt/gradle
COPY --from=maven /usr/share/maven /opt/maven
ENV PATH=/opt/gradle/bin:/opt/maven/bin:$PATH

# Builds the sample exercises once, so that everything they need is in the caches.
FROM tools AS warm
COPY . /templates
RUN mkdir /gradle /maven && cd /gradle && cp -r /templates/java-gradle/tests/. . && cp -r /templates/java-gradle/solution assignment \
    && GRADLE_USER_HOME=/gradle-home gradle --no-daemon --console=plain test \
    && mkdir /ro-cache && cp -r /gradle-home/caches/modules-2 /ro-cache/ && find /ro-cache \( -name '*.lock' -o -name gc.properties \) -delete
RUN cd /maven && cp -r /templates/java-maven/tests/. . && cp -r /templates/java-maven/solution assignment \
    && mvn -B -ntp -Dmaven.repo.local=/maven-repo test

FROM tools
COPY --from=warm /ro-cache /opt/gradle-cache
COPY --from=warm /maven-repo /opt/maven-repo
# The root file system is read-only at run time; everything Gradle and Maven write goes to the workspace.
ENV GRADLE_RO_DEP_CACHE=/opt/gradle-cache \
    GRADLE_USER_HOME=/workspace/.gradle-home \
    MAVEN_ARGS="-Dmaven.repo.local=/workspace/.m2 -Dmaven.repo.local.tail=/opt/maven-repo -Dmaven.repo.local.tail.ignoreAvailability=true"
USER 10001:10001
WORKDIR /workspace
