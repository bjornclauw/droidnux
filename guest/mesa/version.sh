# Mesa release the component is built from (SHA-256 from its release notes)
# and DroidNux's revision of it: bump the revision when patches or options
# change without a new Mesa release.
MESA_VERSION=26.3.1
MESA_SHA256=4e4e438eac7b840a9383988cbb7c08dad8041da544b9319fc26d319fa7348961
DROIDNUX_REVISION=1

# Mesa 26.3's Wayland WSI needs the color-management-v1 protocol from
# wayland-protocols 1.49; Debian trixie has 1.44 and the Freedesktop SDK 1.48,
# so build.sh builds this copy (SHA-256 from its release page).
WAYLAND_PROTOCOLS_VERSION=1.49
WAYLAND_PROTOCOLS_SHA256=ec4c8f74942d6dff7ace8b4ce4764f0ef9ff618a935d974ea77edee2ad240b14
