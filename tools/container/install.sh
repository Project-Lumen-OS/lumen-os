#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# install.sh USE...: install the programs of programs.tsv for these uses (image, inputs, sdk, check, airplay, tests, release, base) on a computer with Ubuntu 26.04.
# A program with a SHA-256 decides bytes of an image: it comes in the version of the table, out of the archive of Ubuntu as it was at the SNAPSHOT of the
# Dockerfile beside this file, and as the build for every amd64. Ubuntu has another one of the same version for newer processors (amd64v3), which GitHub's
# computers take, with other bytes. At the end each of these files is compared with its SHA-256. Every other program comes in the version that the archive
# has today. The container has exactly the versions of the table. ./gradlew doctor says what is still missing.
#   bash tools/container/install.sh image inputs sdk check
set -euo pipefail
[ $# -gt 0 ] || { sed -n '3,8p' "$0"; exit 2; }
here=$(cd "$(dirname "$0")" && pwd); root=(); [ "$(id -u)" = 0 ] || root=(sudo)
# rows COLUMNS TEST: these columns of the rows for the uses whose SHA-256 passes the test
rows() { awk -F '\t' -v uses="$1" "BEGIN { n = split(uses, u, \" \"); for (i = 1; i <= n; i++) want[u[i]] = 1 }
  !/^#/ && NF > 5 && \$1 != \"path\" && ($3) { n = split(\$5, u, \",\"); for (i = 1; i <= n; i++) if (u[i] in want) { print $2; break } }" "$here/programs.tsv" | sort -u; }
mapfile -t pinned < <(rows "$*" '$2 "=" $3' '$4 != "-"'); mapfile -t sums < <(rows "$*" '$4 "  " $1' '$4 != "-"'); mapfile -t others < <(rows "$*" '$2' '$4 == "-"')
[ $((${#pinned[@]} + ${#others[@]})) -gt 0 ] || { echo "install.sh: no program is for $*"; exit 2; }
apt() { "${root[@]}" env DEBIAN_FRONTEND=noninteractive apt-get --quiet --yes -o Acquire::Retries=5 "$@"; }
if [ ${#others[@]} -gt 0 ]; then apt update; apt install --no-install-recommends "${others[@]}"; fi
[ ${#pinned[@]} -gt 0 ] || exit 0
if ! printf '%s\n' "${sums[@]}" | sha256sum --check --quiet --strict 2> /dev/null; then
  snapshot=$(sed -n 's/^ARG SNAPSHOT=//p' "$here/Dockerfile"); lists=$(mktemp -d); trap '"${root[@]}" rm -rf "$lists"' EXIT; chmod 755 "$lists"; mkdir "$lists/state"
  printf 'Types: deb\nURIs: https://snapshot.ubuntu.com/ubuntu/%s\nSuites: resolute resolute-updates resolute-security\nComponents: main universe\nArchitectures: amd64\nSigned-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg\n' "$snapshot" > "$lists/ubuntu.sources"
  # its own lists, so that nothing of the computer's own sources, mirrors and processor is asked, and nothing of them is changed
  then=(-o "Dir::Etc::sourcelist=$lists/ubuntu.sources" -o Dir::Etc::sourceparts=/dev/null -o "Dir::State::lists=$lists/state" -o Dir::Etc::preferencesparts=/dev/null -o APT::Architecture-Variants= -o Acquire::Check-Valid-Until=false
    -o Acquire::Languages=none -o Acquire::IndexTargets::deb::CNF::DefaultEnabled=false -o Acquire::https::Timeout=20)   # only the lists that name the packages
  # that server has bad minutes, in which one request of three is refused. What it gives is held against the signature and the SHA-256 all the same
  for try in 1 2 3 4 5; do
    if apt "${then[@]}" update && apt "${then[@]}" install --reinstall --allow-downgrades --no-install-recommends "${pinned[@]}"; then break; fi
    [ "$try" -lt 5 ] || { echo "install.sh: snapshot.ubuntu.com did not give the programs"; exit 1; }
    sleep $((try * 15))
  done
fi
printf '%s\n' "${sums[@]}" | sha256sum --check --strict || { echo "install.sh: a program that decides bytes of an image is another one than programs.tsv says"; exit 1; }
