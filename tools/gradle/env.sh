# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Sourced by tools/gradle/run_module.sh and tools/ci/lane.sh: the host's JDK, Gradle home
# and temp folder for the Gradle test build, and OFF. Values already set by the caller win; a host without any of these
# (a GitHub-hosted runner) builds from Maven Central.
# the builders: ~/lumen-tools/env.sh names JDK 21 (the self-hosted CI runners' jobs start without JAVA_HOME)
if [ -z "${JAVA_HOME:-}" ] && [ -f "$HOME/lumen-tools/env.sh" ]; then
  . "$HOME/lumen-tools/env.sh" >/dev/null 2>&1 || true
fi
# a runner without ~/lumen-tools names its JDK 21 in JAVA_HOME_21_X64 (its .env: tools/ci/runner/install.sh)
if [ -z "${JAVA_HOME:-}" ] && [ -n "${JAVA_HOME_21_X64:-}" ]; then
  JAVA_HOME=$JAVA_HOME_21_X64
fi
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17)
fi
export JAVA_HOME
# a host with a fast cache disk (build-host: /fast, NVMe) keeps Gradle's home and the scratch folders there
if [ -z "${GRADLE_USER_HOME:-}" ] && [ -d /fast/cache/gradle ]; then export GRADLE_USER_HOME=/fast/cache/gradle; fi
if [ -z "${TMPDIR:-}" ] && [ -d /fast/tmp ] && [ -w /fast/tmp ]; then export TMPDIR=/fast/tmp; fi
# the local Maven mirror (settings.gradle.kts reads it first when it exists) is a cache: a file it lacks comes from
# Maven Central, checked like every download. LUMEN_OFFLINE=1 forbids the network (a host without internet).
OFF=
if [ "${LUMEN_OFFLINE:-}" = 1 ]; then OFF=--offline; fi
