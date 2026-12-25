#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Lumen Home weather city search (CitySearch: Latin and Cyrillic names whatever the UI language, transliterations,
# no IP location involved). sh test/weather/run.sh (plain JDK, no R.java). LIVE=1 also asks the real Open-Meteo
# service the way Weather.search does (network).
set -eu
HERE=$(cd "$(dirname "$0")/../.." && pwd)
JAVA_HOME=${JAVA_HOME:-$( [ -x /usr/libexec/java_home ] && /usr/libexec/java_home -v 21 2>/dev/null || echo /usr/lib/jvm/java-21-openjdk-amd64)}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
"$JAVA_HOME/bin/javac" -encoding UTF-8 -nowarn -proc:none -d "$OUT" \
  "$HERE/src/org/lumen/home/weather/CitySearch.java" "$HERE/test/weather/CitySearchTest.java" \
  "$HERE/test/weather/CitySearchLive.java" \
  "$HERE/src/org/lumen/home/weather/WeatherDue.java" "$HERE/test/weather/WeatherDueTest.java"
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.weather.CitySearchTest
"$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.weather.WeatherDueTest
if [ "${LIVE:-0}" = 1 ]; then
  "$JAVA_HOME/bin/java" -cp "$OUT" org.lumen.home.weather.CitySearchLive \
    Moskva en Moscow en "Москва" en "Москва" ru Moskva ru Ekaterinburg en "Екатеринбург" en \
    Rostov-na-Donu en "Sankt-Peterburg" en "Санкт-Петербург" de "Київ" en Almaty ru "Великий Новгород" en Kazan en
fi
echo "home weather search: ok"
