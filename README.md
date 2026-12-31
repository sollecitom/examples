# Playground

A playground to test various things, before spinning them out as separate repositories.

## Requirements

1. The JDK version in `gradle/gradle-daemon-jvm.properties`: Gradle runs on it, and the workspace's Gradle conventions compile and test on it. Gradle never downloads it; the workspace installs it (`just ensure-workspace-requirements`).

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