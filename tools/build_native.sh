#!/bin/sh
set -eu

# Build pinned ttfx for the Thor's ARM64 Linux kernel as a static executable.
source_dir=$(realpath "${1:?path to the ttfx v0.5.1 sources}")
zig=$(realpath "${2:?path to the zig executable}")
project=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
wrappers="$source_dir/target/thor-linker"
mkdir -p "$wrappers"

printf '#!/bin/sh\nexec "%s" cc -target x86_64-linux-gnu.2.39 "$@"\n' "$zig" > "$wrappers/host"
chmod +x "$wrappers/host"
export CARGO_TARGET_X86_64_UNKNOWN_LINUX_GNU_LINKER="$wrappers/host"
export CARGO_TARGET_DIR="$source_dir/target"

cd "$source_dir"
"${CARGO:-cargo}" rustc --locked --release --target aarch64-unknown-linux-musl --bin ttfx \
    -- -C linker=rust-lld -C linker-flavor=ld.lld
mkdir -p "$project/native/arm64-v8a"
cp "$CARGO_TARGET_DIR/aarch64-unknown-linux-musl/release/ttfx" "$project/native/arm64-v8a/libttfx.so"
