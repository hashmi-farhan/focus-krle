#!/bin/sh
# Gradle start up script for POSIX generated for focuskrle

APP_HOME=$(cd "$(dirname "$0")" && pwd -P)
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ ! -f "$CLASSPATH" ]; then
  echo "gradle-wrapper.jar not found. Run 'gradle wrapper' or use system gradle."
  exec gradle "$@"
fi

exec "${JAVA_HOME:-/usr}/bin/java" -Xmx64m -Xms64m -classpath "$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@"
