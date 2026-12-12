# CWguard 1.0.0

This branch contains the CWguard 1.0.0 source package and its GitHub Actions build.

## Build

A push to `cwguard-1.0.0-build` runs GitHub Actions on Temurin JDK 21. The workflow reassembles `CWguard-1.0.0-sources.tar.xz`, runs `mvn clean verify`, and publishes the installable plugin JAR plus source archive as a workflow artifact. On a successful push build, the files are also committed under `dist/` on this branch.

## Install

1. Install PacketEvents 2.x on the Paper-compatible server.
2. Download `dist/CWguard-1.0.0.jar` after the workflow completes successfully.
3. Place the JAR in the server's `plugins/` directory and restart the server.

The project targets Java 21 bytecode and Paper API 1.21.4 or newer, subject to runtime compatibility testing.
