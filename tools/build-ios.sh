#!/bin/sh
set -eu
cd "$SRCROOT/.."
./gradlew :embedAndSignAppleFrameworkForXcode \
  "-Pcompose.ios.resources.platform=$PLATFORM_NAME" \
  "-Pcompose.ios.resources.archs=${ARCHS:-arm64}"
