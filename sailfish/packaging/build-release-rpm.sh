#!/bin/sh
# Build an aarch64 release RPM from the cross-built Sailfish artefacts.
#
# The packaging step runs the *aarch64* rpmbuild of the Sailfish SDK target
# rootfs, executed through qemu-user (binfmt_misc) inside a private user and
# mount namespace. That produces a package whose format, payload compressor
# and dependency tags match what OBS/Chum emit, without requiring podman or a
# second full SDK for packaging.
#
# Inputs (must exist, see README.md for how to build them):
#   harbour-codacom                              cross-built aarch64 binary
#   qml/                                         QML sources
#   translations/harbour-codacom-en.qm           compiled translation
#   harbour-codacom.desktop, icons/*/            desktop entry and icons
#
# Output: harbour-codacom-<version>-<release>.aarch64.rpm and its .sha256 in the
# project dir, ready to attach to a GitHub/GitLab release.
#
# Environment:
#   SAILFISH_TARGET_ROOTFS   aarch64 SDK target rootfs (default ~/SailfishTargets/aarch64-rootfs)

set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$root"

spec=rpm/harbour-codacom.spec
version=$(sed -n 's/^Version:[[:space:]]*//p' "$spec")
release=$(sed -n 's/^Release:[[:space:]]*//p' "$spec")
target=${SAILFISH_TARGET_ROOTFS:-$HOME/SailfishTargets/aarch64-rootfs}

fail() { echo "error: $*" >&2; exit 1; }

[ -x harbour-codacom ] || fail "harbour-codacom binary missing: build the app first"
[ -f translations/harbour-codacom-en.qm ] || fail "translation missing: run lrelease first"
[ -x "$target/usr/bin/rpmbuild" ] || fail "no aarch64 rpmbuild in $target"
[ -e /proc/sys/fs/binfmt_misc/qemu-aarch64 ] || fail "qemu-aarch64 binfmt_misc not registered"

# Private working directory (tmpfs, mode 0700).
work=$(mktemp -d -p /dev/shm)
chmod 700 "$work"
trap 'rm -rf "$work"' EXIT INT TERM

# ---------------------------------------------------------------- payload ---
pkg=$work/harbour-codacom-$version
mkdir -p "$pkg/usr/bin" \
         "$pkg/usr/share/harbour-codacom/qml" \
         "$pkg/usr/share/harbour-codacom/translations" \
         "$pkg/usr/share/applications" \
         "$pkg/usr/share/icons/hicolor"

# The cross-built binary still carries debug info. llvm-strip handles foreign
# architectures, the SDK rootfs has no binutils of its own.
install -m 755 harbour-codacom "$pkg/usr/bin/harbour-codacom"
if command -v llvm-strip >/dev/null 2>&1; then
    llvm-strip --strip-unneeded "$pkg/usr/bin/harbour-codacom"
fi

cp -a qml/. "$pkg/usr/share/harbour-codacom/qml/"
install -m 644 translations/*.qm "$pkg/usr/share/harbour-codacom/translations/"
install -m 644 harbour-codacom.desktop "$pkg/usr/share/applications/"

for icon in icons/*/harbour-codacom.png; do
    size=$(basename "$(dirname "$icon")")
    mkdir -p "$pkg/usr/share/icons/hicolor/$size/apps"
    install -m 644 "$icon" "$pkg/usr/share/icons/hicolor/$size/apps/"
done

install -m 644 ../LICENSE "$pkg/LICENSE"

# ---------------------------------------------------------------- rpmbuild ---
rmb="$work/rpmbuild"
mkdir -p "$rmb/SOURCES" "$rmb/SPECS" "$rmb/BUILD" "$rmb/RPMS" "$rmb/SRPMS"
tar -C "$work" -czf "$rmb/SOURCES/harbour-codacom-$version.tar.gz" "harbour-codacom-$version"
install -m 644 packaging/harbour-codacom-bin.spec "$rmb/SPECS/harbour-codacom.spec"

# Executed inside the chroot, as aarch64.
cat > "$rmb/inside.sh" <<'EOF'
set -eu
export LC_ALL=C
unset LD_PRELOAD
# Neutral Build Host tag: the real hostname stays out of the published package.
rpmbuild -bb \
    --define "_topdir /tmp/codacom-rpm" \
    --define "_buildhost codacom.invalid" \
    --define "_binary_payload w2.xzdio" \
    /tmp/codacom-rpm/SPECS/harbour-codacom.spec
EOF

LD_PRELOAD= unshare -r -m sh -eu -c '
    target=$1
    work=$2
    mkdir -p "$target/tmp/codacom-rpm"
    mount --bind "$work/rpmbuild" "$target/tmp/codacom-rpm"
    # devtmpfs cannot be mounted in a user namespace, and device nodes cannot
    # be created there either: mount a tmpfs and bind the handful of device
    # files rpmbuild scripts need.
    mount -t tmpfs tmpfs "$target/dev"
    for node in null zero full random urandom tty; do
        : > "$target/dev/$node"
        mount --bind "/dev/$node" "$target/dev/$node"
    done
    exec chroot "$target" /bin/sh /tmp/codacom-rpm/inside.sh
' sh "$target" "$work"

rpmfile=$(ls "$work"/rpmbuild/RPMS/*/harbour-codacom-"$version"-"$release"*.rpm | head -1)
install -m 644 "$rpmfile" "$root/"
sha256sum "$root/$(basename "$rpmfile")" |
    sed "s| .*/| |" > "$root/$(basename "$rpmfile").sha256"

echo
rpm -qip "$root/$(basename "$rpmfile")" 2>/dev/null || true
echo
ls -lh "$root/$(basename "$rpmfile")"
