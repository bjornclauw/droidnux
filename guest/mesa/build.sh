#!/bin/sh
# Builds the DroidNux Mesa component: Turnip (Vulkan on Adreno through KGSL,
# the GPU interface Android exposes), Zink (OpenGL on top of Vulkan) and the
# VA-API driver (guest/va, video decoding by the app), for the Debian release
# the app installs. Runs on an arm64 Debian of that release:
# in CI (.github/workflows/mesa.yml) or inside the container itself.
#
#   guest/mesa/build.sh <work dir> <output dir>
#
# Output: droidnux-mesa-<version>-arm64.tar.xz, the contents of $PREFIX, and its .sha256
# (XZ because the app unpacks it in plain Java).
# The tree goes to /opt/droidnux/mesa, so it never replaces the distro's Mesa
# (llvmpipe stays as the fallback). The GL vendor libraries are named
# "droidnux" (libGLX_droidnux, libEGL_droidnux) for the same reason; the app's
# session selects them.
#
# Under flatpak-builder (FLATPAK_DEST set, guest/mesa/flatpak.sh) it builds the
# Flatpak GL extension org.freedesktop.Platform.GL.droidnux instead: installed
# straight into FLATPAK_DEST with the layout of the runtime's GL extensions, no
# VA driver (its socket is in the session's /tmp, which Flatpak's sandbox does
# not share) and no archive. Names stay "droidnux", apart from the runtime's
# GL.default, which stays enabled as the software fallback.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
. "$HERE/version.sh"
WORK=$(mkdir -p "$1" && cd "$1" && pwd)
OUT=$(mkdir -p "$2" && cd "$2" && pwd)
if [ -n "${FLATPAK_DEST:-}" ]; then
    PREFIX=$FLATPAK_DEST LIBDIR=lib
else
    PREFIX=/opt/droidnux/mesa LIBDIR=lib/aarch64-linux-gnu
fi
SRC=$WORK/mesa-$MESA_VERSION
TARBALL=$WORK/mesa-$MESA_VERSION.tar.xz

if [ "${DROIDNUX_MESA_DEPS:-}" = install ]; then
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -q
    apt-get install -y -q --no-install-recommends \
        ca-certificates curl xz-utils patch \
        gcc g++ meson ninja-build pkg-config bison flex glslang-tools \
        python3-mako python3-yaml python3-packaging \
        libdrm-dev libexpat1-dev zlib1g-dev libzstd-dev libelf-dev libglvnd-dev \
        libx11-dev libx11-xcb-dev libxext-dev libxfixes-dev libxrandr-dev libxxf86vm-dev libxshmfence-dev \
        libxcb1-dev libxcb-dri3-dev libxcb-present-dev libxcb-randr0-dev libxcb-shm0-dev libxcb-sync-dev \
        libxcb-xfixes0-dev libxcb-glx0-dev libwayland-dev libwayland-egl-backend-dev wayland-protocols \
        libva-dev
fi

if [ ! -f "$TARBALL" ]; then
    curl -fL --retry 3 -o "$TARBALL.part" "https://archive.mesa3d.org/mesa-$MESA_VERSION.tar.xz"
    mv "$TARBALL.part" "$TARBALL"
fi
echo "$MESA_SHA256  $TARBALL" | sha256sum -c -

rm -rf "$SRC"
tar -xJf "$TARBALL" -C "$WORK"
for p in "$HERE"/patches/*.patch; do
    [ -e "$p" ] || continue
    echo "applying $(basename "$p")"
    patch -d "$SRC" -p1 --no-backup-if-mismatch < "$p"
done

# Mesa 26.3's Wayland WSI uses the color-management-v1 protocol, so it needs
# wayland-protocols 1.49; its "frozen" attributes also need wayland-scanner
# 1.25, while Debian trixie has 1.44/1.23 and the Freedesktop SDK 1.48/1.24.
# Build private copies rather than require a newer distro or runtime.
if ! pkg-config --atleast-version="$WAYLAND_PROTOCOLS_VERSION" wayland-protocols; then
    WL_SRC=$WORK/wayland-$WAYLAND_VERSION
    WL_PREFIX=$WORK/wayland
    WL_TARBALL=$WORK/wayland-$WAYLAND_VERSION.tar.xz
    if [ ! -f "$WL_TARBALL" ]; then
        curl -fL --retry 3 -o "$WL_TARBALL.part" \
            "https://gitlab.freedesktop.org/wayland/wayland/-/releases/$WAYLAND_VERSION/downloads/wayland-$WAYLAND_VERSION.tar.xz"
        mv "$WL_TARBALL.part" "$WL_TARBALL"
    fi
    echo "$WAYLAND_SHA256  $WL_TARBALL" | sha256sum -c -
    rm -rf "$WL_SRC" "$WL_PREFIX"
    tar -xJf "$WL_TARBALL" -C "$WORK"
    # Only the scanner: Mesa links against the runtime's libwayland.
    meson setup "$WL_SRC/build" "$WL_SRC" \
        --prefix="$WL_PREFIX" --libdir=lib --buildtype=release \
        -Dlibraries=false -Dscanner=true -Dtests=false \
        -Ddocumentation=false -Ddtd_validation=false
    ninja -C "$WL_SRC/build"
    meson install -C "$WL_SRC/build" --no-rebuild --quiet
    # wayland-protocols generates enum headers for every protocol when it can
    # find a scanner, so both builds must use the new one.
    PATH=$WL_PREFIX/bin:$PATH
    PKG_CONFIG_PATH=$WL_PREFIX/lib/pkgconfig${PKG_CONFIG_PATH:+:$PKG_CONFIG_PATH}
    export PATH PKG_CONFIG_PATH
    WP_SRC=$WORK/wayland-protocols-$WAYLAND_PROTOCOLS_VERSION
    WP_PREFIX=$WORK/wayland-protocols
    WP_TARBALL=$WORK/wayland-protocols-$WAYLAND_PROTOCOLS_VERSION.tar.xz
    if [ ! -f "$WP_TARBALL" ]; then
        curl -fL --retry 3 -o "$WP_TARBALL.part" \
            "https://gitlab.freedesktop.org/wayland/wayland-protocols/-/releases/$WAYLAND_PROTOCOLS_VERSION/downloads/wayland-protocols-$WAYLAND_PROTOCOLS_VERSION.tar.xz"
        mv "$WP_TARBALL.part" "$WP_TARBALL"
    fi
    echo "$WAYLAND_PROTOCOLS_SHA256  $WP_TARBALL" | sha256sum -c -
    rm -rf "$WP_SRC" "$WP_PREFIX"
    tar -xJf "$WP_TARBALL" -C "$WORK"
    meson setup "$WP_SRC/build" "$WP_SRC" \
        --prefix="$WP_PREFIX" --libdir=lib --buildtype=release -Dtests=false
    ninja -C "$WP_SRC/build"
    meson install -C "$WP_SRC/build" --no-rebuild --quiet
    PKG_CONFIG_PATH=$WP_PREFIX/lib/pkgconfig:$WP_PREFIX/share/pkgconfig:$PKG_CONFIG_PATH
    export PKG_CONFIG_PATH
fi

# Turnip also gets the msm (DRM) backend: a KGSL-only build drops libdrm, and
# with it the WSI's DRM image path that X11 presentation through DRI3 needs
# (Turnip still picks KGSL at run time, as there is no /dev/dri).
# Desktop GL through Zink only: no LLVM (llvmpipe comes from the distro), no
# video, and only system libraries (no wrap
# fallbacks: freedreno would pull libarchive and libxml2 for its debug tools).
# GBM (and EGL on it) for nested compositors such as KWin on the Wayland front-end.
meson setup "$SRC/build" "$SRC" \
    --prefix="$PREFIX" --libdir="$LIBDIR" \
    --buildtype=release -Db_ndebug=true -Dstrip=true --wrap-mode=nofallback \
    -Dplatforms=x11,wayland \
    -Dvulkan-drivers=freedreno -Dfreedreno-kmds=msm,kgsl \
    -Dgallium-drivers=zink \
    -Dopengl=true -Dglx=dri -Degl=enabled -Dgles1=disabled -Dgles2=enabled \
    -Dglvnd=enabled -Dglvnd-vendor-name=droidnux \
    -Dgbm=enabled -Dllvm=disabled -Dvalgrind=disabled -Dlibunwind=disabled \
    -Dvideo-codecs= -Dtools= -Dvulkan-layers= -Dbuild-tests=false
ninja -C "$SRC/build"

if [ -n "${FLATPAK_DEST:-}" ]; then
    meson install -C "$SRC/build" --no-rebuild --quiet
    # Where the runtime's merge-dirs look (as org.freedesktop.Platform.GL.default has them).
    mkdir -p "$PREFIX/vulkan"
    ln -s ../share/vulkan/icd.d "$PREFIX/vulkan/icd.d"
    # GL.default has a freedreno_icd too (Turnip without KGSL): merged, one would hide the other.
    mv "$PREFIX/share/vulkan/icd.d/freedreno_icd.aarch64.json" "$PREFIX/share/vulkan/icd.d/droidnux_icd.aarch64.json"
    ln -s share/glvnd "$PREFIX/glvnd"
    rm -rf "$PREFIX/include" "$PREFIX/lib/pkgconfig"
    echo "$MESA_VERSION-dn$DROIDNUX_REVISION" > "$PREFIX/droidnux-mesa.version"
    exit 0
fi

STAGE=$WORK/stage
rm -rf "$STAGE"
DESTDIR=$STAGE meson install -C "$SRC/build" --no-rebuild --quiet
# The session points LIBVA_DRIVERS_PATH here.
mkdir -p "$STAGE$PREFIX/lib/aarch64-linux-gnu/dri"
gcc -O2 -fPIC -shared -s -Wall -Wextra -Werror -fvisibility=hidden \
    -I "$HERE/../../display/src/main/cpp/core" \
    -o"$STAGE$PREFIX/lib/aarch64-linux-gnu/dri/droidnux_drv_video.so" "$HERE/../va/droidnux_drv_video.c" -lpthread
# Headers and pkg-config files are for building against Mesa, not running it.
rm -rf "$STAGE$PREFIX/include" "$STAGE$PREFIX/lib/aarch64-linux-gnu/pkgconfig"
cat > "$STAGE$PREFIX/droidnux-mesa.version" <<EOF
$MESA_VERSION-dn$DROIDNUX_REVISION
EOF

NAME=droidnux-mesa-$MESA_VERSION-dn$DROIDNUX_REVISION-arm64.tar.xz
tar -C "$STAGE$PREFIX" --owner=0 --group=0 --numeric-owner -cf - . | xz -9e -T0 > "$OUT/$NAME"
(cd "$OUT" && sha256sum "$NAME" > "$NAME.sha256")
echo "built $OUT/$NAME ($(du -h "$OUT/$NAME" | cut -f1))"
