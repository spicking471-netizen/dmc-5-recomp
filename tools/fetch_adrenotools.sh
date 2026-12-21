#!/bin/sh
# libadrenotools (BSD-2-Clause) is built by app/src/main/cpp/CMakeLists.txt from app/src/main/cpp/adrenotools.
# That folder was committed empty (only a stray empty file "txt"), so the CMake configure step failed with
# "The source directory .../adrenotools does not contain a CMakeLists.txt file". Fetch the real sources here.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DEST=$ROOT/app/src/main/cpp/adrenotools
REPO=https://github.com/Pipetto-crypto/libadrenotools.git
# Optional: pin a commit/tag with ADRENOTOOLS_REF=<ref>
REF=${ADRENOTOOLS_REF:-}

if [ -f "$DEST/CMakeLists.txt" ] && [ -f "$DEST/include/adrenotools/driver.h" ]; then
  echo "libadrenotools already present"
  exit 0
fi

rm -rf "$DEST"
git clone -q --recursive "$REPO" "$DEST"
if [ -n "$REF" ]; then
  git -C "$DEST" checkout -q "$REF"
  git -C "$DEST" submodule update -q --init --recursive
fi
rm -rf "$DEST/.git"

test -f "$DEST/CMakeLists.txt" || { echo "libadrenotools: CMakeLists.txt missing" >&2; exit 1; }
test -f "$DEST/include/adrenotools/driver.h" || { echo "libadrenotools: driver.h missing" >&2; exit 1; }
echo "libadrenotools ready"
