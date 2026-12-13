#!/usr/bin/env bash
# Refresh the vendored gateway contract snapshot from hermes-agent (#1374).
# Usage: scripts/sync-gateway-contract.sh [ref]   (default: main)
set -euo pipefail

REF="${1:-main}"
REPO="NousResearch/hermes-agent"
CONTRACT_PATH="apps/shared/src/gateway-contract.openrpc.json"
PARITY_PATH="apps/docs/content/en/developer-guide/gateway-command-parity.md"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/app/src/test/resources/gateway-contract"

SHA="$(gh api "repos/$REPO/commits/$REF" --jq .sha)"
DATE="$(gh api "repos/$REPO/commits/$SHA" --jq .commit.committer.date)"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

gh api "repos/$REPO/tarball/$SHA" > "$TMP/upstream.tar.gz"
tar -xzf "$TMP/upstream.tar.gz" -C "$TMP"
UPSTREAM_DIR="$(find "$TMP" -mindepth 1 -maxdepth 1 -type d | head -n 1)"

mkdir -p "$DEST"
cp "$UPSTREAM_DIR/$CONTRACT_PATH" "$DEST/openrpc.json"
jq -e '.methods | length > 0' "$DEST/openrpc.json" > /dev/null

cp "$UPSTREAM_DIR/$PARITY_PATH" "$DEST/command-parity.md"
test "$(grep -c '^| `/' "$DEST/command-parity.md")" -ge 50

python3 "$ROOT/scripts/extract-gateway-contract-surfaces.py" "$UPSTREAM_DIR" "$DEST"

printf 'repo: %s\nref: %s\nsha: %s\ndate: %s\npath: %s\ncommand_parity_path: %s\nrest_routes: rest-routes.json\nauthority_ws_methods: authority-ws-methods.json\n' \
  "$REPO" "$REF" "$SHA" "${DATE%%T*}" "$CONTRACT_PATH" "$PARITY_PATH" > "$DEST/SOURCE"
echo "Vendored $REPO@$SHA. Run ./gradlew testDebugUnitTest --tests '*Gateway*ContractTest' --tests '*GatewayAuthoritySurfaceTest' and review the diff."
