#!/bin/sh
# Starts the JAR built by "mvn clean package", whatever its version

set -- backend/target/morningdeck-server-*.jar

if [ $# -ne 1 ] || [ ! -f "$1" ]; then
  echo "Expected exactly one backend/target/morningdeck-server-*.jar, found: $*" >&2
  echo "Build it with: cd backend && mvn clean package" >&2
  exit 1
fi

java -jar "$1"
