# The environment for the packages, the images and the tests of Lumen OS: the JDK and the programs of programs.tsv in exactly
# these versions (docs/ENVIRONMENT.md). The packages come from the archive of Ubuntu as it was at SNAPSHOT, so the same definition
# gives the same programs later too. It holds no Android SDK and no other input: those stay in the directory /cache.
#
#   docker build -t lumen-build tools/container
#   mkdir -p ~/.cache/lumen
#   docker run --rm --init -u "$(id -u):$(id -g)" -v "$PWD:/work" -v "$HOME/.cache/lumen:/cache" lumen-build ./gradlew doctor
FROM ubuntu:26.04@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd
ARG SNAPSHOT=20261223T000000Z
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates \
 && apt-get update --snapshot "$SNAPSHOT" \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends --allow-downgrades --snapshot "$SNAPSHOT" \
      openjdk-21-jdk-headless=21.0.13.1+2-1~26.04.1 \
      erofs-utils=1.9.1-1 \
      liblz4-1=1.10.0-8 \
      e2fsprogs=1.47.2-3ubuntu4 \
      libext2fs2t64=1.47.2-3ubuntu4 \
      zstd=1.5.7+dfsg-3ubuntu0.1 \
      unzip=6.0-29ubuntu1 \
      git=1:2.53.0-1ubuntu1.2 \
      python3=3.14.3-0ubuntu2 \
      gcc=4:15.2.0-5ubuntu1 \
      g++=4:15.2.0-5ubuntu1 \
      bison=2:3.8.2+dfsg-1ubuntu0.26.04.1 \
      curl=8.18.0-1ubuntu2.9 \
      openssl=3.5.5-1ubuntu3.8 \
      fakeroot=1.37.2-1 \
      gawk=1:5.3.2-1ubuntu1.1 \
      patch=2.8-2ubuntu0.26.04.2 \
      zip=3.0-15ubuntu3.1 \
      rsync=3.5.2+ds1-2ubuntu0.26.04.1 \
      libfreetype6=2.14.2+dfsg-1ubuntu0.2 \
      libfontconfig1=2.17.1-3ubuntu1 \
      python3-pil=12.1.1-2ubuntu1.6 \
      python3-numpy=1:2.3.5+ds-3ubuntu1 \
 && rm -rf /var/lib/apt/lists/* \
 && git config --system --add safe.directory /work
ENV JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 LANG=C.UTF-8 TZ=UTC \
    HOME=/cache/home GRADLE_USER_HOME=/cache/gradle LUMEN_CACHE=/cache
WORKDIR /work
