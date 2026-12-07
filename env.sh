# Source this to use the project-local JDK 21 + Maven: `source env.sh`
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export JAVA_HOME="$(ls -d "$ROOT"/.tools/jdk-21* | head -1)"
export PATH="$JAVA_HOME/bin:$ROOT/.tools/apache-maven-3.9.9/bin:$PATH"
