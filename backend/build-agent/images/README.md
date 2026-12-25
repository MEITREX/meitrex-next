# Build images

Student builds run without a network, as user 10001, with a read-only root file system. So an image must contain
everything a build needs, and the build may write only to `/workspace` and `/tmp`.

| Image | Content | Used by |
|---|---|---|
| `ghcr.io/meitrex/build-java:25` | JDK 25, Gradle 9, Maven 3, JUnit 6, AssertJ, Ares | `java-gradle`, `java-maven` |
| `ghcr.io/meitrex/build-python:3.14` | Python 3.14, pytest, pytest-timeout, pytest-xdist | `python-pytest` |

A release publishes them as `:25-<version>` and `:3.14-<version>` too, and its templates name those, which never change.
`:25` and `:3.14` follow the latest release.

`./build.sh` builds both for the platform of your computer; arguments go to `docker build`. The context of the Java image is
the directory of the exercise templates: the image builds the sample exercises once, and what Gradle and Maven download for
that becomes the read-only cache. After a change of the libraries in a template, build the image again.

## Libraries for a course

Extend an image and enter its name in the exercise (an administrator may have limited which names are allowed):

```dockerfile
FROM ghcr.io/meitrex/build-python:3.14
USER root
RUN pip install --no-cache-dir numpy
USER 10001:10001
```

For Java, copy `java/Dockerfile` and give it a context whose `java-gradle/tests/build.gradle` and `java-maven/tests/pom.xml`
name the additional libraries.

- **Gradle** reads its libraries from `GRADLE_RO_DEP_CACHE=/opt/gradle-cache`, a copy of `caches/modules-2` without lock files.
  Its own home is `/workspace/.gradle-home`. Always use `--offline`.
- **Maven** finds them through `MAVEN_ARGS`: `/opt/maven-repo` is the tail of the local repository, which itself is
  `/workspace/.m2`. Always use `-o`.

## Any other language

An image needs `sh`, `tar`, `find`, `sort` and `head`, and a tool that writes JUnit XML. Choose the language template
"Other language" and adapt image, phases and result paths. `HOME` is `/workspace/.home`, which does not exist at first.
