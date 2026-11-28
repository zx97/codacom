#!/bin/sh
# Produce the two files an OBS package needs, ready for `osc add`:
#
#   harbour-codacom.spec     spec built from source (derived from rpm/)
#   codacom-<version>.tar.gz whole repository, top-level codacom-<version>/
#
# Usage: ./packaging/obs/make-obs-package.sh [OUTDIR]
#        (default OUTDIR: /dev/shm/opencode/codacom-obs-<version>)
#
# The spec is derived from rpm/harbour-codacom.spec so the two cannot drift:
# only the source layout (Source0, %setup, `cd sailfish`) differs, because the
# repository root is not the qmake project root.
set -eu

here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
# sailfish/ is the qmake project; its parent is the repository root.
sailfish=$(CDPATH= cd -- "$here/../.." && pwd)
repo=$(CDPATH= cd -- "$sailfish/.." && pwd)

base=$sailfish/rpm/harbour-codacom.spec
version=$(sed -n 's/^Version:[[:space:]]*//p' "$base")
name=harbour-codacom
tarball=codacom-$version.tar.gz

out=${1:-/dev/shm/opencode/codacom-obs-$version}
mkdir -p "$out"
chmod 700 "$out"

# ------------------------------------------------------------ source tree ---
# git archive honours .gitignore and produces a clean, reproducible tree.
if git -C "$repo" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    git -C "$repo" archive --format=tar.gz --prefix="codacom-$version/" \
        -o "$out/$tarball" HEAD
else
    echo "warning: $repo is not a git work tree; falling back to tar" >&2
    # Same exclusions as the .gitignore files, spelled out.
    tar -C "$repo" -czf "$out/$tarball" \
        --exclude=.git --exclude=.gradle --exclude=.kotlin --exclude=.idea \
        --exclude=.opencode --exclude=build --exclude=app/build \
        --exclude='*.o' --exclude='*.iml' --exclude='*.hprof' \
        --exclude='moc_*' --exclude='qrc_*.cpp' --exclude='*.moc' \
        --exclude=Makefile --exclude='.qmake.stash' --exclude=target_wrapper.sh \
        --exclude=sailfish/harbour-codacom --exclude=sailfish/tst_codacom \
        --exclude='*.rpm' \
        --exclude=local.properties --exclude=keystore.properties \
        --exclude='*.jks' --exclude='*.keystore' \
        --exclude=app/src/main/assets/LICENSE \
        --transform "s,^\.,codacom-$version," .
fi

# ------------------------------------------------------------------- spec ---
sed -e "s|^Source0:.*|Source0:        codacom-%{version}.tar.gz|" \
    -e "s|^%autosetup .*|%setup -q -n codacom-%{version}|" \
    -e "s|^%qmake5$|cd sailfish\n%qmake5|" \
    -e "s|^%qmake5_install$|cd sailfish\n%qmake5_install|" \
    "$base" > "$out/$name.spec"

# The sed above must have changed both build sections.
grep -q '^cd sailfish$' "$out/$name.spec" ||
    { echo "error: %qmake5 transformation failed" >&2; exit 1; }

echo "package directory: $out"
ls -l "$out"

cat <<EOF

Next steps (Chum / sailfishos:chum):

  1. ask for a SailfishOS-OBS account on forum.sailfishos.org (user @lbt)
  2. osc -A https://build.sailfishos.org checkout home:<user>
  3. osc mkpac $name && cd $name
  4. cp $out/{$name.spec,$tarball} .
  5. osc add $name.spec $tarball && osc commit -m "codacom $version"
  6. once the build is green for aarch64/armv7hl, submit it:
     osc sr home:<user> $name sailfishos:chum:testing
EOF
