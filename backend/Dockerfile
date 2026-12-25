# syntax=docker/dockerfile:1@sha256:572cebbc2b15e6f84c077742952674889cb63cd5e9b80abdffcbe587b6f19183
# Two images: --target app (the core application) and --target build-agent.
# The jars are the same on every platform, so they are built once, on the platform of the builder.

FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /src
ENV GRADLE_OPTS="-Dorg.gradle.daemon=false -Dorg.gradle.console=plain -Dorg.gradle.vfs.watch=false"
COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY buildSrc buildSrc
# the wrapper downloads Gradle here, so that changes in the sources don't repeat it
RUN --mount=type=cache,target=/root/.gradle ./gradlew --version
COPY . .
ARG VERSION=0.0.0-dev

FROM build AS build-app
# docs/guide/student, which is outside of the context: docker build --build-context student-guide=../docs/guide/student
COPY --from=student-guide / /docs/guide/student/
RUN --mount=type=cache,target=/root/.gradle ./gradlew :app:bootJar -PreleaseVersion="$VERSION" \
    && java -Djarmode=tools -jar app/build/libs/meitrex.jar extract --layers --destination /out \
    && mkdir /empty

FROM build AS build-build-agent
RUN --mount=type=cache,target=/root/.gradle ./gradlew :build-agent:bootJar -PreleaseVersion="$VERSION" \
    && java -Djarmode=tools -jar build-agent/build/libs/build-agent.jar extract --layers --destination /out

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS runtime
WORKDIR /app
# A read-only root file system is fine: everything that is written goes to /tmp and /data.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError --enable-native-access=ALL-UNNAMED"

FROM runtime AS build-agent
COPY --from=build-build-agent /out/dependencies/ ./
COPY --from=build-build-agent /out/spring-boot-loader/ ./
COPY --from=build-build-agent /out/snapshot-dependencies/ ./
COPY --from=build-build-agent /out/application/ ./
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "build-agent.jar"]

FROM runtime AS app
# JGit keeps what it has measured about the file system there; without a home directory it would try /.config
ENV XDG_CONFIG_HOME=/tmp
COPY --from=build-app /out/dependencies/ ./
COPY --from=build-app /out/spring-boot-loader/ ./
COPY --from=build-app /out/snapshot-dependencies/ ./
COPY --from=build-app /out/application/ ./
# Default place of the git repositories. The directory gives a new named volume its owner.
COPY --chown=10001:10001 --from=build-app /empty /data/git
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "meitrex.jar"]
