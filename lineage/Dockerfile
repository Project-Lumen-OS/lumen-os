# The build environment for the Android bases (docs/BASE.md), and the one that gets the Android sources.
# Nothing in it depends on the day: Ubuntu is named by its digest and the packages
# come from its archive as it was at SNAPSHOT. The program repo is not here, container.sh takes it at one commit.
FROM --platform=linux/amd64 ubuntu:22.04@sha256:b000e69a50ff940390233025e7a337fb8469b509e2334fa4d018ac30f3e18cdb
ENV DEBIAN_FRONTEND=noninteractive LANG=C.UTF-8 LC_ALL=C.UTF-8 USE_CCACHE=0
ARG SNAPSHOT=20261223T000000Z
# the certificates first, without them there is no way to the archive. They only open the connection
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates \
    && sed -i -E "s#http://(archive|security)\.ubuntu\.com/ubuntu/?#https://snapshot.ubuntu.com/ubuntu/$SNAPSHOT#" /etc/apt/sources.list \
    && apt-get update && apt-get install -y --no-install-recommends --allow-downgrades \
      bc bison build-essential curl flex g++ git git-lfs gnupg gperf \
      imagemagick libelf-dev libssl-dev libxml2 libxml2-utils lz4 lzop python3 python3-protobuf \
      protobuf-compiler rsync schedtool squashfs-tools xsltproc zip unzip zlib1g-dev \
      libncurses5 fontconfig procps less vim-tiny openssh-client file \
    && rm -rf /var/lib/apt/lists/* && ln -sf python3 /usr/bin/python \
    && git config --system user.name "Lumen build" && git config --system user.email "build@localhost" \
    && git config --system color.ui false && git config --system safe.directory "*" && git lfs install --system
WORKDIR /src
