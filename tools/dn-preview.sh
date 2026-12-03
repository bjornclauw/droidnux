#!/bin/sh
# Opens the debug build's installer preview: the first-run screens with a
# simulated installation, so nothing is downloaded or installed.
#
#   tools/dn-preview.sh
set -e
ADB=${ADB:-adb}
"$ADB" shell am start -W -n ${DN_PKG:-app.droidnux.debug}/app.droidnux.InstallerPreviewActivity
