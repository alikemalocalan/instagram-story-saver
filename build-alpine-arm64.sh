#!/bin/bash
set -e

echo "🚀 Building static Linux/OpenWrt ARM64 (musl) Scala Native binary with Docker..."
DOCKER_BUILDKIT=1 docker build \
  --platform linux/arm64 \
  --file Dockerfile.alpine-arm64 \
  --output type=local,dest=. \
  .

chmod +x instastorysaver-linux-musl-arm64/instastorysaver

echo "✅ Successfully built: instastorysaver-linux-musl-arm64/instastorysaver"
echo "👉 Run directly on any Linux ARM64 / OpenWrt (musl) system:"
echo "   ./instastorysaver-linux-musl-arm64/instastorysaver --destination-folder /path/to/stories ..."
