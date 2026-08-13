#!/usr/bin/env bash
# Maven wrapper for git-bash (MSYS2) on Windows — hmdp-plus
export JAVA_HOME="C:/Users/xsp99/tools/jdk"
export M2_HOME="C:/Users/xsp99/tools/maven/apache-maven-3.9.6"
CLASSWORLDS_JAR="$M2_HOME/boot/plexus-classworlds-2.7.0.jar"
M2_CONF="$M2_HOME/bin/m2.conf"
PRJDIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

"$JAVA_HOME/bin/java" \
  -classpath "$CLASSWORLDS_JAR" \
  -Dclassworlds.conf="$M2_CONF" \
  -Dmaven.home="$M2_HOME" \
  -Dmaven.multiModuleProjectDirectory="$PRJDIR" \
  -Dfile.encoding=UTF-8 \
  org.codehaus.plexus.classworlds.launcher.Launcher \
  "$@"
