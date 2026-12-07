#!/bin/sh
# Usage: entrypoint.sh /src/<relative/path/File.java>
#
# stdout : SpotBugs XML (-xml:withMessages), or a <ReviewBenchStatus .../> marker when the file could not be analyzed.
# stderr : diagnostics only.
# exit   : 0   analyzed; stdout is a SpotBugs <BugCollection> (zero <BugInstance> means the tool found nothing)
#          3   NOT ANALYZED (file does not compile standalone, or produced no classes); stdout is the marker.
#              The caller must NOT score this as a clean pass.
#          64  usage error, 66 missing input, anything else: the tool itself failed.
set -u

if [ "$#" -ne 1 ]; then
  echo "usage: entrypoint.sh <java source file>" >&2
  exit 64
fi
FILE="$1"
case "$FILE" in
  /src/*) ;;
  *) echo "refusing path outside /src: $FILE" >&2; exit 64 ;;
esac
case "$FILE" in
  *..*) echo "refusing path with '..': $FILE" >&2; exit 64 ;;
esac
if [ ! -f "$FILE" ]; then
  echo "no such file: $FILE" >&2
  exit 66
fi

WORK="$(mktemp -d /tmp/rb.XXXXXX)" || exit 70
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/classes"

not_analyzed() {
  echo "NOT ANALYZED: $1" >&2
  printf '<?xml version="1.0" encoding="UTF-8"?>\n<ReviewBenchStatus status="NOT_ANALYZED" reason="%s"/>\n' "$2"
  exit 3
}

# Bytecode is required. Compile with plain javac and NO classpath: if the file references types that are not
# available it fails, and we say so instead of guessing. (ECJ -proceedOnError was rejected: it replaces every
# method that touches an unresolved type with `throw new Error("Unresolved compilation problem")`, so the tool
# would see hollow bytecode and report a false "clean".) -proc:none: never run annotation processors.
if ! javac -J-Xmx256m -proc:none -nowarn -g -encoding UTF-8 -d "$WORK/classes" "$FILE" 2>"$WORK/javac.err"; then
  head -c 1500 "$WORK/javac.err" >&2
  not_analyzed "javac could not compile the file standalone" "compile_failed"
fi
if [ -z "$(find "$WORK/classes" -name '*.class' -print -quit)" ]; then
  not_analyzed "compilation produced no class files" "no_classes"
fi

# Default report threshold (medium+), effort max: inputs are single small files so the extra analysis is cheap.
java -Xmx300m -cp "/opt/spotbugs/lib/*" edu.umd.cs.findbugs.FindBugs2 \
  -quiet -effort:max -xml:withMessages \
  -pluginList /opt/spotbugs/plugins/findsecbugs-plugin-1.14.0.jar \
  -sourcepath "$(dirname "$FILE")" \
  "$WORK/classes" >"$WORK/out.xml" 2>"$WORK/sb.err"
rc=$?
if [ "$rc" -ne 0 ]; then
  head -c 1500 "$WORK/sb.err" >&2
  echo "spotbugs failed with exit code $rc" >&2
  exit "$rc"
fi
head -c 1500 "$WORK/sb.err" >&2
cat "$WORK/out.xml"
exit 0
