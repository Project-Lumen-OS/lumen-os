#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# apk_order_test.sh: the APK step (build-logic ApkBuilder.kt, launched by apps/build_apk.sh) gives the same bytes on
# every host: whatever umask the build runs under and whatever order the file system lists the app's folders in. The
# pins built on the Mac did not rebuild on a build host: zip stored classes.dex with the mode d8 left (0644 under
# the Mac's umask 022, 0664 under the hosts' umask 002), and the javac source order and the classes.jar entry order
# followed the file system (APFS, ext4). One small app (three packages, inner and anonymous classes, a lambda, an enum
# switch, R, a native library) is written twice, the files of one copy created in byte order, of the other in
# reverse, on a tmpfs where a folder lists in creation order (/dev/shm; elsewhere TMPDIR); copy one is built under umask
# 002, copy two under umask 022, each into its own scratch BUILD_DIR:
#   1. the two APKs are byte-identical
#   2. sources.txt of each build lists src/ then gen/, each in byte order of the path (LC_ALL=C)
#   3. classes.jar of each build: entries in byte order, no folder entries, every entry dated 1980-01-01 00:00
#   4. the zip entries the step adds have the Mac's modes: classes.dex 0644, the native library 0755
#   bash build-logic/test/apk_order_test.sh
# Needs the APK step's Android SDK (ANDROID_SDK: build-tools/36.0.0, platforms/android-34) and a JDK 17+ (JAVA_HOME,
# or java_home on a Mac); without them it exits 77 (SKIP).
set -eu
G=$(cd "$(dirname "$0")/../.." && pwd)
SDK=${ANDROID_SDK:-$HOME/Library/Android/sdk}
BT=${BUILD_TOOLS:-$SDK/build-tools/36.0.0}
[ -x "$BT/d8" ] && [ -f "$SDK/platforms/${PLATFORM:-android-34}/android.jar" ] || { echo "SKIP: no Android SDK at $SDK"; exit 77; }
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21 2>/dev/null || /usr/libexec/java_home -v 17 2>/dev/null || true)
fi
[ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ] || { echo "SKIP: no JDK (JAVA_HOME)"; exit 77; }
export JAVA_HOME
base=${TMPDIR:-/tmp}
[ -d /dev/shm ] && [ -w /dev/shm ] && base=/dev/shm
T=$(mktemp -d "$base/apk_order.XXXXXX")
: "${T:?}"
trap 'rm -rf "$T"' EXIT
n=0 fails=0
ok() { n=$((n + 1)); echo "ok   $1"; }
bad() { n=$((n + 1)); fails=$((fails + 1)); echo "FAIL $1"; }

# ---- the app
R=$T/ref; P=$R/src/org/lumen/ordertest
mkdir -p "$P/a" "$P/b" "$P/z" "$R/res/values" "$R/lib/arm64-v8a"
# a stand-in native library (the step only stores it): an executable file, as a checkout's .so
printf '\177ELF order test\n' > "$R/lib/arm64-v8a/liborder.so"
chmod 755 "$R/lib/arm64-v8a/liborder.so"
cat > "$R/AndroidManifest.xml" <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lumen.ordertest">
    <application android:label="@string/app_name" android:extractNativeLibs="false">
        <activity android:name=".Main" android:exported="false"/>
    </application>
</manifest>
EOF
cat > "$R/res/values/strings.xml" <<'EOF'
<resources>
    <string name="app_name">Order test</string>
    <string name="other">Other</string>
</resources>
EOF
cat > "$P/Main.java" <<'EOF'
package org.lumen.ordertest;

import android.app.Activity;
import android.os.Bundle;
import org.lumen.ordertest.a.Alpha;
import org.lumen.ordertest.b.Bravo;
import org.lumen.ordertest.z.Zulu;

public class Main extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Runnable r = () -> setTitle(getString(R.string.app_name) + Bravo.name(Kind.TWO) + new Zulu().count()
            + Alpha.twice(Yankee.START));
        r.run();
    }
}
EOF
cat > "$P/Kind.java" <<'EOF'
package org.lumen.ordertest;

public enum Kind { ONE, TWO, THREE }
EOF
cat > "$P/Yankee.java" <<'EOF'
package org.lumen.ordertest;

public final class Yankee {
    public static final int START = 7;

    private Yankee() {}
}
EOF
cat > "$P/a/Alpha.java" <<'EOF'
package org.lumen.ordertest.a;

public final class Alpha {
    private Alpha() {}

    public static int twice(int v) {
        return Helper.add(v, v);
    }

    static final class Helper {
        static int add(int x, int y) {
            return x + y;
        }
    }
}
EOF
cat > "$P/a/Echo.java" <<'EOF'
package org.lumen.ordertest.a;

interface Echo {
    String say(String s);

    Echo LOUD = s -> s.toUpperCase(java.util.Locale.ROOT);
}
EOF
cat > "$P/b/Bravo.java" <<'EOF'
package org.lumen.ordertest.b;

import org.lumen.ordertest.Kind;

public final class Bravo {
    private Bravo() {}

    public static String name(Kind k) {
        switch (k) {
            case ONE: return "one";
            case TWO: return "two";
            default: return "many";
        }
    }
}
EOF
cat > "$P/b/Charlie.java" <<'EOF'
package org.lumen.ordertest.b;

import org.lumen.ordertest.Kind;

final class Charlie {
    private Charlie() {}

    static int rank(Kind k) {
        switch (k) {
            case THREE: return 3;
            default: return 0;
        }
    }
}
EOF
cat > "$P/z/Zulu.java" <<'EOF'
package org.lumen.ordertest.z;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class Zulu {
    private final List<String> items = new ArrayList<>();

    public Zulu() {
        items.add("b");
        items.add("a");
        items.sort(new Comparator<String>() {
            @Override
            public int compare(String x, String y) {
                return x.compareTo(y);
            }
        });
    }

    public int count() {
        return new Inner().size();
    }

    final class Inner {
        int size() {
            return items.size();
        }
    }
}
EOF
cat > "$P/z/Xray.java" <<'EOF'
package org.lumen.ordertest.z;

final class Xray {
    private Xray() {}

    static Runnable later(StringBuilder sb) {
        return new Runnable() {
            @Override
            public void run() {
                sb.append("x");
            }
        };
    }
}
EOF

# ---- two copies, files created in opposite orders (on a tmpfs a folder lists in creation order)
copy() {   # copy DST SORT_FLAGS
  (cd "$R" && find . -type f | LC_ALL=C sort $2) | while read -r f; do
    mkdir -p "$1/$(dirname "$f")"
    cp -p "$R/$f" "$1/$f"
  done
}
copy "$T/one" ""
copy "$T/two" "-r"
l1=$(cd "$T/one" && find . | tr '\n' ' ')
l2=$(cd "$T/two" && find . | tr '\n' ' ')
if [ "$l1" = "$l2" ]; then echo "note: the file system lists both copies in one order (no tmpfs here): checks 2 and 3 carry the test"; fi

build() {   # build NAME UMASK
  (umask "$2" && BUILD_DIR=$T/build_$1 sh "$G/apps/build_apk.sh" "$T/$1" "$T/$1.apk") > "$T/$1.log" 2>&1
}
if build one 002 && build two 022; then ok "both copies build (umask 002, umask 022)"; else bad "build failed"; tail -20 "$T/one.log" "$T/two.log"; echo "$n checks, $fails failed"; exit 1; fi

# ---- 1. byte-identical
if cmp -s "$T/one.apk" "$T/two.apk"; then ok "the two APKs are byte-identical"
else
  bad "the two APKs differ"
  unzip -l -v "$T/one.apk" > "$T/one.lst" 2>&1; unzip -l -v "$T/two.apk" > "$T/two.lst" 2>&1
  diff "$T/one.lst" "$T/two.lst" | head -10 | sed 's/^/     /'
fi

# ---- 2. sources.txt in byte order, src/ before gen/
for b in one two; do
  s=$T/build_$b/sources.txt
  src=$(grep -c "\"$T/$b/src/" "$s" || true); gen=$(grep -c "\"$T/build_$b/gen/" "$s" || true)
  if [ "$src" -gt 0 ] && [ "$gen" -gt 0 ] && [ "$((src + gen))" = "$(grep -c . "$s")" ] \
      && head -n "$src" "$s" | LC_ALL=C sort -c 2> /dev/null && tail -n "$gen" "$s" | LC_ALL=C sort -c 2> /dev/null \
      && head -n "$src" "$s" | grep -q "/src/" && tail -n 1 "$s" | grep -q "/gen/"; then
    ok "$b: sources.txt is src/ ($src) then gen/ ($gen), each in byte order"
  else
    bad "$b: sources.txt is not in byte order (src/ then gen/)"; sed 's/^/     /' "$s" | head -14
  fi
done

# ---- 3. classes.jar: byte order, no folder entries, 1980 times
for b in one two; do
  j=$T/build_$b/classes.jar
  names=$(unzip -Z1 "$j")
  times=$(unzip -Z -T "$j" | awk '$1 ~ /^[-dl][-rwxs]/ {print $(NF-1)}' | sort -u)
  if [ -n "$names" ] && printf '%s\n' "$names" | LC_ALL=C sort -c 2> /dev/null && ! printf '%s\n' "$names" | grep -q '/$' \
      && ! printf '%s\n' "$names" | grep -qv '\.class$' && [ "$times" = "19800101.000000" ]; then
    ok "$b: classes.jar has $(printf '%s\n' "$names" | grep -c .) class entries in byte order, no folders, 1980 times"
  else
    bad "$b: classes.jar order or times"; printf '%s\n' "$names" | head -8 | sed 's/^/     /'; echo "     times: $times"
  fi
done

# ---- 4. modes of the entries the step adds
for b in one two; do
  m=$(zipinfo "$T/$b.apk" classes.dex lib/arm64-v8a/liborder.so 2> /dev/null | awk '{print $1, $NF}' | tr '\n' ' ')
  if [ "$m" = "-rw-r--r-- classes.dex -rwxr-xr-x lib/arm64-v8a/liborder.so " ]; then ok "$b: classes.dex 0644, native library 0755"
  else bad "$b: entry modes: $m"; fi
done
echo "$n checks, $fails failed"
[ "$fails" = 0 ]
