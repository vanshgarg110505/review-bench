#!/bin/sh
# Usage: entrypoint.sh /src/<relative/path/File.java>
# stdout: Checkstyle XML only. stderr: diagnostics. Exit 0 = tool ran (findings or not); non-zero = tool failure.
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
java -Xmx256m -cp "/opt/checkstyle/lib/*" com.puppycrawl.tools.checkstyle.Main \
  -c /opt/checkstyle/checkstyle.xml -f xml "$FILE"
rc=$?
# Checkstyle exits with the number of violations at severity ERROR (none are configured) and 
# non-zero for configuration/IO failures or files it cannot parse. Treat any non-zero as a tool failure.
exit $rc
