#!/bin/sh
set -e
cd "$(dirname "$0")"
mkdir -p build
swiftc -O Sources/Filter.swift Sources/main.swift -o build/kantodo-guard
swiftc -O Sources/Filter.swift bypass-test/main.swift -o build/bypass-test
echo "built: $(pwd)/build"
