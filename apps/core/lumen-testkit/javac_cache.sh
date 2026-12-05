# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# javac_cache.sh: the javac of the host-test suites, sourced by their run.sh:
#   . "$G/apps/core/lumen-testkit/javac_cache.sh"; jc "$JAVA_HOME/bin/javac" -encoding UTF-8 ... -d OUT FILES...
# Without LUMEN_JAVAC_CACHE (every normal suite run) jc is that javac command, nothing else. The mutators set it to a
# folder of their own: a compile whose inputs equal an earlier one of the same run takes that compile's class files
# and its messages instead of running javac again (a mutant that does not touch a file of this compile reuses the
# unmutated classes). The inputs: the javac command, its version and its arguments with the -d folder left out, every
# source named (on the line or in an @file) by its file name and bytes in that order, every file under a -cp /
# -classpath / -sourcepath entry by its path inside the entry and its bytes. Folders do not count: a mutator's scratch
# tree has a new path every run, and a class file holds only its source's file name. Without a class path javac also
# looks in the current folder: when it holds an org/ or com/ package root, javac runs uncached. A failed compile is
# never kept, and any input that cannot be read runs javac uncached.
jc() {
  if [ -z "${LUMEN_JAVAC_CACHE:-}" ]; then "$@"; return; fi
  _jc_c=$1
  shift
  _jc_d=$(_jc_out "$@") || { "$_jc_c" "$@"; return; }
  if ! _jc_has_cp "$@" && { [ -d org ] || [ -d com ]; }; then "$_jc_c" "$@"; return; fi
  mkdir -p "$LUMEN_JAVAC_CACHE"
  _jc_t=$(mktemp -d "$LUMEN_JAVAC_CACHE/new.XXXXXX")
  if ! _jc_k=$(_jc_key "$_jc_t" "$_jc_c" "$@"); then rm -rf "$_jc_t"; "$_jc_c" "$@"; return; fi
  _jc_e=$LUMEN_JAVAC_CACHE/$_jc_k
  mkdir -p "$_jc_d"
  if [ -d "$_jc_e/classes" ]; then
    rm -rf "$_jc_t"
    cp -R "$_jc_e/classes/." "$_jc_d/"
    cat "$_jc_e/out.txt"
    return 0
  fi
  mkdir "$_jc_t/classes"
  _jc_a=
  for _jc_x do                       # the same arguments, -d the new entry's classes folder
    if [ "$_jc_a" = d ]; then _jc_x=$_jc_t/classes; fi
    case $_jc_x in -d) _jc_a=d ;; *) _jc_a= ;; esac
    set -- "$@" "$_jc_x"
    shift
  done
  _jc_r=0
  "$_jc_c" "$@" > "$_jc_t/out.txt" 2>&1 || _jc_r=$?
  cat "$_jc_t/out.txt"
  cp -R "$_jc_t/classes/." "$_jc_d/"
  rm -f "$_jc_t/manifest" "$_jc_t/sums"
  if [ "$_jc_r" = 0 ] && mv "$_jc_t" "$_jc_e" 2> /dev/null; then :; else rm -rf "$_jc_t"; fi
  return "$_jc_r"
}

_jc_has_cp() {
  for _jc_x do
    case $_jc_x in -cp|-classpath|--class-path) return 0 ;; esac
  done
  return 1
}

# the -d folder of a javac argument list (none: status 1)
_jc_out() {
  _jc_a=
  for _jc_x do
    if [ "$_jc_a" = d ]; then printf '%s\n' "$_jc_x"; return 0; fi
    case $_jc_x in -d) _jc_a=d ;; *) _jc_a= ;; esac
  done
  return 1
}

_jc_sum() { if command -v sha256sum > /dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }

# _jc_key WORK JAVAC ARGS...: the hash of the inputs (top of this file). WORK/manifest gets one line per input,
# "L<TAB>text" or "F<TAB>label<TAB>path", the files are hashed in one run, a file that cannot be read is status 1.
_jc_key() {
  _jc_w=$1
  shift
  {
    printf 'L\tjavac %s\n' "$1"
    "$1" -version 2>&1 | sed 's/^/L\tversion /'
    shift
    _jc_a=
    for _jc_x do
      case $_jc_a in
        d) printf 'L\targ -d\n' ;;
        cp)
          printf 'L\tpath\n'
          _jc_old=$IFS
          IFS=:
          for _jc_p in $_jc_x; do
            IFS=$_jc_old
            if [ -d "$_jc_p" ]; then
              (cd "$_jc_p" && find . -type f) | LC_ALL=C sort | while IFS= read -r _jc_f; do
                printf 'F\tin %s\t%s/%s\n' "$_jc_f" "$_jc_p" "$_jc_f"
              done
            elif [ -f "$_jc_p" ]; then printf 'F\tjar\t%s\n' "$_jc_p"
            else printf 'L\tno entry\n'
            fi
          done
          IFS=$_jc_old ;;
        *)
          case $_jc_x in
            @*)
              printf 'L\targfile\n'           # its lines name scratch paths: what they list counts, by name and bytes
              sed -e 's/^"//' -e 's/"$//' "${_jc_x#@}" | while IFS= read -r _jc_f; do
                if [ -f "$_jc_f" ]; then printf 'F\tsrc %s\t%s\n' "${_jc_f##*/}" "$_jc_f"; else printf 'L\tlisted %s\n' "$_jc_f"; fi
              done ;;
            *)
              if [ -f "$_jc_x" ]; then printf 'F\tsrc %s\t%s\n' "${_jc_x##*/}" "$_jc_x"
              else printf 'L\targ %s\n' "$_jc_x"
              fi ;;
          esac ;;
      esac
      case $_jc_x in
        -d) _jc_a=d ;;
        -cp|-classpath|--class-path|-sourcepath|--source-path) _jc_a=cp ;;
        *) _jc_a= ;;
      esac
    done
  } > "$_jc_w/manifest"
  awk -F '\t' '$1 == "F" { print $3 }' "$_jc_w/manifest" | tr '\n' '\0' | xargs -0 sh -c '
    if command -v sha256sum > /dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi' _ \
    | cut -c1-64 > "$_jc_w/sums" || return 1
  [ "$(grep -c '^F' "$_jc_w/manifest")" = "$(wc -l < "$_jc_w/sums" | tr -d ' ')" ] || return 1
  awk -F '\t' 'NR == FNR { h[NR] = $0; next } $1 == "F" { n++; print $2 " " h[n]; next } { print $2 }' \
    "$_jc_w/sums" "$_jc_w/manifest" | _jc_sum | cut -c1-64
}
