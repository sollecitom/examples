# Playground

A playground to test various things, before spinning them out as separate repositories.

## Requirements

1. A JDK to run Gradle. The build compiles with the Java toolchain the workspace's Gradle conventions set (Java 25 as of December 2026), which Gradle downloads if it's missing.

## How to

### Build the project (incrementally)

```bash
just build

```

### Rebuild the project (without caches)

```bash
just rebuild

```

### Upgrade the Gradle wrapper to the newest release published for at least seven days

```bash
just update-gradle

```

### Update all dependencies if more recent versions exist, and remove unused ones (it will update `gradle/libs.versions.toml`)

```bash
just update-dependencies

```

### Publish the libraries to the local Maven repository

```bash
just publish-libraries

```