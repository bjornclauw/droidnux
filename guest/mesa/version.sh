# Mesa release the component is built from (SHA-256 from its release notes)
# and DroidNux's revision of it: bump the revision when patches or options
# change without a new Mesa release.
MESA_VERSION=26.3.1
MESA_SHA256=4e4e438eac7b840a9383988cbb7c08dad8041da544b9319fc26d319fa7348961
DROIDNUX_REVISION=1

# Mesa 26.3's Wayland WSI needs the color-management-v1 protocol from
# wayland-protocols 1.49. Its "frozen" attributes need wayland-scanner 1.25;
# Debian trixie has 1.44/1.23 and the Freedesktop SDK 1.48/1.24, so build.sh
# builds both (SHA-256 from their release pages).
WAYLAND_VERSION=1.25.0
WAYLAND_SHA256=c065f040afdff3177680600f249727e41a1afc22fccf27222f15f5306faa1f03
WAYLAND_PROTOCOLS_VERSION=1.49
WAYLAND_PROTOCOLS_SHA256=ec4c8f74942d6dff7ace8b4ce4764f0ef9ff618a935d974ea77edee2ad240b14
