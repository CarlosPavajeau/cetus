# syntax=docker/dockerfile:1
# The worker as a native binary (Mandrel). Build from the repository root: docker build -f apps/worker/Dockerfile .
# Rollback: apps/worker/Dockerfile.jvm, the same worker on the JVM.
#
# Layers go from what changes least to what changes most, so a build only redoes what changed:
#   1. Gradle wrapper  2. dependencies (build scripts)  3. sources.
# A change to the console or to another app's sources does not touch any of them.

# Mandrel's JDK runs Gradle and native-image. The binary bakes in this JDK's cacerts when it is built, so the
# CAs update-trust.sh removes are removed here, before the build.
FROM quay.io/quarkus/ubi9-quarkus-mandrel-builder-image:25.0.5.0-Final-java25-2026-11-08 AS java-build-base
USER root
COPY infra/security/update-trust.sh /usr/local/bin/cetus-update-trust
RUN sh /usr/local/bin/cetus-update-trust

# Every Gradle build script and lockfile, with the wrapper and the convention plugins, in the same directory layout.
# This stage reruns on any change, but its output only changes with the build scripts and lockfiles.
FROM java-build-base AS gradle-files
WORKDIR /src
COPY . .
RUN mkdir /out \
    && cp -r gradlew gradle build-logic settings.gradle.kts build.gradle.kts gradle.properties *gradle.lockfile /out/ \
    && find modules apps lint \( -name build.gradle.kts -o -name gradle.lockfile \) -exec cp --parents {} /out/ \;

FROM java-build-base AS build
WORKDIR /workspace
COPY --from=gradle-files /out/gradlew ./
COPY --from=gradle-files /out/gradle gradle
# ~/.gradle (dependencies and the build cache) persists between builds, so unchanged modules come from the
# cache. Railway only keeps a cache mount whose id is s/<service id>-<path>, with the ID written out.
RUN --mount=type=cache,id=s/de0bbaa5-d169-4ece-abe7-88ba34055bad-/root/.gradle,target=/root/.gradle ./gradlew --version --no-daemon
COPY --from=gradle-files /out ./
RUN --mount=type=cache,id=s/de0bbaa5-d169-4ece-abe7-88ba34055bad-/root/.gradle,target=/root/.gradle ./gradlew :apps:worker:resolveDependencies --no-daemon
COPY modules modules
COPY lint lint
COPY apps/worker apps/worker
# native-image's heap. With 4 GB on Railway's builder (4 cores) it spent 83% of the analysis in GC; bench/
# passes 4g, since Docker on a laptop has less memory than Railway's builder.
ARG NATIVE_IMAGE_XMX=8g
RUN --mount=type=cache,id=s/de0bbaa5-d169-4ece-abe7-88ba34055bad-/root/.gradle,target=/root/.gradle ./gradlew :apps:worker:build -x test --no-daemon \
    -Dorg.gradle.jvmargs=-Xmx1g \
    -Dquarkus.native.enabled=true -Dquarkus.package.jar.enabled=false -Dquarkus.native.container-build=false \
    -Dquarkus.native.native-image-xmx=${NATIVE_IMAGE_XMX} \
    && mkdir /workspace/app && cp apps/worker/build/*-runner /workspace/app/cetus-worker \
    && cp apps/worker/build/*.so /workspace/app/

# Not the micro image: the PDF draws with AWT, whose native libraries (the .so files next to the binary) need
# freetype and fontconfig.
FROM registry.access.redhat.com/ubi9/ubi-minimal:9.7
RUN microdnf install -y freetype fontconfig && microdnf update -y && microdnf clean all
WORKDIR /app
COPY --from=build /workspace/app/ ./
# A first value for a 1 GB container, to calibrate with bench/ before raising the job concurrency. The native image
# only has Serial GC: a large young generation keeps it from collecting on every few jobs.
ENV NATIVE_OPTS="-Xmx512m -Xmn256m -Duser.timezone=America/Bogota"
USER 10001:10001
EXPOSE 8081
# exec: the binary replaces the shell as PID 1 and gets the SIGTERM of a deploy, so Quarkus shuts down cleanly
# instead of being killed when the stop timeout runs out.
CMD ["sh", "-c", "exec ./cetus-worker $NATIVE_OPTS"]
