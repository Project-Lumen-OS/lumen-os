# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Sourced by the scripts that start Gradle or a JVM themselves: JAVA_HOME (JDK 21) and OFF. What the caller has set wins.
if [ -z "${JAVA_HOME:-}" ] && [ -n "${JAVA_HOME_21_X64:-}" ]; then   # a runner of GitHub names its JDK 21 like this
  JAVA_HOME=$JAVA_HOME_21_X64
fi
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21)
fi
export JAVA_HOME
# LUMEN_OFFLINE=1 forbids the network
OFF=
if [ "${LUMEN_OFFLINE:-}" = 1 ]; then OFF=--offline; fi
