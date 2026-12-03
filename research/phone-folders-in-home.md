# Phone folders as the desktop's home folders

Checked 2026-12-02. Question: can the phone's `Documents`, `Download`,
`Pictures`, `Music` and `Movies` folders be the desktop user's `~/Documents`,
`~/Downloads`, ... in the Linux home, and what does that cost? If it is
possible, how do we guarantee that nothing in those folders is ever deleted,
whether the feature is turned off or the app is removed?

Status: **investigation, no device connected.** The mechanism, Android's
behaviour and the deletion paths are checked in this tree and in AOSP source.
The performance figures are the ones already measured on the OnePlus
(`research/burrow-vs-droiddeck.md`), not new measurements.

## Answer

- **Yes.** Android's shared storage is already bound into the guest as
  `/sdcard` when the app has all-files access (`Burrow.kt:55-62`). Pointing the
  desktop's XDG folders at the phone's folders is a small addition on top of
  that; the capability is already there, this is about convenience.
- **Recommended shape:** a per-folder **symlink** in the guest home
  (`~/Downloads -> /sdcard/Download`), created and removed by the app, behind a
  setting. Not a copy, and not a bind mount in v1. A bind works too (Burrow's
  `-b` table handles nested binds and already fakes the uid on that device),
  but it makes deleting the folder itself destructive; a symlink does not. See
  "Options".
- **Performance:** the cost is Android's FUSE storage, not the container.
  Metadata-heavy work is roughly an order of magnitude slower than app-private
  storage (one measured open on `/sdcard` was ~225 us against ~3-4 us
  internally). Large sequential reads/writes are much closer, and Plasma's
  startup, configs, caches and app data stay internal so they are unaffected.
  Burrow's own per-syscall tax (~1.1 us, `burrow/README.md:38-48`) is small next
  to FUSE.
- **Data safety:** the files live in Android's shared storage (MediaProvider),
  not in app-private storage. Uninstalling the app, clearing its data, revoking
  all-files access or reinstalling the rootfs cannot delete them: all of those
  only touch `/data/data/app.droidnux` (and `Android/data`, which we do not
  use). The deletion risk is entirely in our own code paths and in the user's
  own commands. Our recursive delete already does not follow symlinks
  (`Archive.kt:213-224`, `SymlinkSafetyTest.kt:54-60`). The rules below keep it
  that way.

## What exists today

| Piece | Where | What it does |
|---|---|---|
| `/sdcard` | `Burrow.kt:55-62` | Binds the whole shared volume (`/storage/emulated/0`) into the guest, but only when `Environment.isExternalStorageManager()`. |
| `~/Android` | `droidnux-session:275-278` | One symlink from the home to `/sdcard`, created once. This is what the README means by "the device's storage in the home folder" (`README.md:28`). |
| XDG folders | `droidnux-session:279-284` | `xdg-user-dirs-update` creates real `~/Documents`, `~/Downloads`, ... inside the rootfs. Firefox keeps its downloads in `$HOME/Downloads`. |
| Dolphin places | `droidnux-places:16-18`, `38-46` | Adds those XDG folders (and `xdg-user-dir`'s resolved, possibly localized, names) to the places sidebar. |
| Flatpak | `droidnux-session:339` | Already gives apps `--filesystem=home`, `/sdcard` and `/mnt/media_rw`, so Flatpak apps see the phone folders either way. |
| USB drives | `RemovableDrives.kt:81-96` | Precedent for a safe link manager: it removes only links whose `readlink` target is one of ours, never contents. |
| uid on shared storage | `burrow/src/trap.c:304-313` | Fakes the file owner for anything on the `/storage/emulated/0` device, so a nested link/bind under the home still looks like the user's own files to KIO. |

The current state is therefore: all of the phone is reachable at `/sdcard`, but
the everyday folders in the home are separate, empty, internal directories.

## Options

All three give the same I/O path and the same FUSE cost. They differ in what
`~/Documents` *is* and in what happens when someone deletes it.

| | Rewrite `user-dirs.dirs` | Symlink `~/Downloads -> /sdcard/Download` | Bind in Burrow (`-b`) |
|---|---|---|---|
| Apps that honour XDG | yes | yes | yes |
| Apps that hardcode `~/Downloads` | no, they still write internally | yes | yes |
| `realpath ~/Downloads` | `/sdcard/Download` | `/sdcard/Download` | `/home/droidnux/Downloads` |
| Backups of `$HOME` | include the phone files | archive the link, not the files | include the phone files |
| `rm ~/Downloads` | deletes the phone folder | deletes the link; the folder survives | deletes the phone folder |
| `rm -rf ~/Downloads/` | deletes the contents | deletes the contents | deletes the contents |
| Requires Burrow changes | no | no | yes (extra binds for the session) |
| A stale setting can silently write into the rootfs | only if we leave the path dangling (see below) | only if we leave a dangling link (see below) | yes: an empty internal folder takes over |

**Recommendation: symlink for v1.** It is the existing `~/Android` pattern, it
needs no Burrow or container API change, it can be applied/undone live, and the
most likely accident (deleting the folder in Dolphin) removes the link instead
of the user's phone documents. Add the bind later only if an app is found that
cannot cope with a symlinked home folder.

Two details that decide whether this is easy or fiddly:

1. **Use XDG's resolved names, not the English ones.** The session sets the
   locale from Android (`droidnux-session`), so an Italian or Dutch desktop has
   `~/Documenti` or `~/Documenten`. Resolve each key with `xdg-user-dir
   DOCUMENTS` (as `droidnux-places:39` already does) and link *that* path to
   `/sdcard/Documents`. Creating a second `~/Documents` next to `~/Documenten`
   would be confusing.
2. **Android's names differ.** The mapping is

   | XDG key | Phone folder |
   |---|---|
   | `DOCUMENTS` | `/sdcard/Documents` |
   | `DOWNLOAD` | `/sdcard/Download` (singular on Android) |
   | `PICTURES` | `/sdcard/Pictures` |
   | `MUSIC` | `/sdcard/Music` |
   | `VIDEOS` | `/sdcard/Movies` (Android's name; the place is still titled "Videos") |

   `DESKTOP` has no phone equivalent; leave it internal. `DCIM` is the camera
   roll and is better left to the camera apps; optionally add
   `~/Pictures/Camera -> /sdcard/DCIM/Camera` later.

The cleanest implementation is a small Kotlin `PhoneFolders` helper, called
from `DesktopEnvironment.prepare` (which already runs before every session)
with the desktop user and the setting. It reads `~/.config/user-dirs.dirs`,
creates or removes only links it recorded in
`~/.local/share/droidnux/phone-folders`, and reports per-folder status to the
UI. That keeps it unit-testable (temp rootfs home) and removes the need to
change `droidnux-session`. The session's `xdg-user-dirs-update` then simply
sees existing directories and leaves them alone.

## Data safety

### Who owns the data

| Location | Owner | App uninstall | Clear app data | Rootfs reinstall (no `keepHome`) | Revoke all-files |
|---|---|---|---|---|---|
| `/sdcard/Documents` etc. | MediaProvider / the user | kept | kept | kept | kept |
| `/data/data/app.droidnux/files/rootfs/home/...` | the app | deleted | deleted | deleted | kept |
| `/sdcard/Android/data/app.droidnux` | the app | deleted | deleted | kept | kept (no path access) |

So making the phone folders the home folders *increases* how much survives an
uninstall: today everything a user saves in `~/Documents` is inside the rootfs
and goes with it.

### The deletions we control

- `Archive.deleteRecursivelyForce` walks with `Files.walkFileTree` and no
  `FOLLOW_LINKS`: a symlinked home folder is unlinked, its target is not
  touched. `SymlinkSafetyTest.deleteDoesNotFollowSymlinks` already asserts
  exactly this.
- `RootfsInstaller.replace`/`moveHome` only rename and delete with that same
  helper (`RootfsInstaller.kt:74-93`), so a reinstall moves or drops the
  *link*, never the phone folder.
- `DesktopEnvironment.writeUserFile` refuses to write through a link out of the
  rootfs.
- `RemovableDrives.link` deletes only links whose target starts with its own
  `/run/droidnux-usb/` prefix (`RemovableDrives.kt:82-96`). The phone-folder
  helper must do the same: unlink only a link whose `readlink` is one of our
  five `/sdcard/...` targets, and record what it made.

### Rules to ship with

1. **Never copy or delete phone data on enable, disable or permission loss.**
   Turning the setting off removes links only. There is no "clean up the phone"
   action.
2. **Never hide existing content.** If `~/Documents` is a non-empty real
   directory, do not replace it with a link or bind over it. Leave it as it is,
   mark that folder as "not applied" in the UI, and explain. Hiding files is
   indistinguishable from losing them.
3. **Remove stale links on every session start.** If `/sdcard` is not bound
   (permission revoked), a link like `~/Downloads -> /sdcard/Download` is not
   merely dead: `mkdir -p ~/Downloads` would create a *real* `/sdcard` tree in
   the writable rootfs and write "phone" files into app-private storage, which
   a later rootfs reset would delete. The session must remove our links when
   `/sdcard` is absent, before any app runs; `xdg-user-dirs-update` then
   recreates real internal folders.
4. **Keep the rest of the home internal.** Never point `~/.config`,
   `~/.cache`, `~/.local`, `~/Desktop` or the Firefox/Flatpak profiles at
   FUSE. Config writes are latency-sensitive, and Android's FUSE lacks the
   permission and locking semantics those files expect.
5. **Keep `android:allowBackup="false"`** (already set,
   `AndroidManifest.xml:24-25`) so no backup agent ever walks a home folder that
   points at gigabytes of phone storage.
6. **On `EIO`/`ENOENT` (Android user switch, card removed), fail the folder,
   not the session.** The existing `/sdcard` behaviour is the model: the
   desktop starts without it.

### Risks that are not ours, but must be said in the UI

- A delete in `~/Downloads` is a real delete on the phone, visible to every
  Android app and to cloud sync (Google Drive/OneDrive desktop backups). There
  is no shared Android trash for arbitrary documents.
- Dolphin's "Move to Trash" on a FUSE folder cannot rename across filesystems,
  so KIO copies the file to `~/.local/share/Trash` (internal) and then removes
  the phone copy. Deleting a 10 GB video therefore needs 10 GB free internally
  first, and can fail halfway. Either accept that (and say so), or make delete
  in phone folders a confirmed permanent delete.
- OEM "storage cleaner" tools sometimes clear `Download` contents on their own.
  That happens with or without this feature; it is an argument for not treating
  phone storage as a backup.

## Performance

### What is measured

From `research/burrow-vs-droiddeck.md:66-71,88-101` on the OnePlus CPH2747:

- A 5000-file `lstat` + `open` walk under Burrow on **app-private** storage:
  43.5-43.9 ms (~8.7 us per file, including Burrow's trap).
- An `open` on `/sdcard`: about **225 us**. That test run was discarded from
  the container comparison because FUSE latency dominated it.
- Burrow's own trap: ~1.1 us, of which ~0.4 us is the `SIGSYS` round trip
  (`burrow/README.md:44-48`); the path walk adds ~1.5 us cached.

### What that means

- **One open on the phone costs ~60x one open internally**, and a 5000-file
  walk costs roughly `5000 x 225 us ~ 1.1 s` against 44 ms - about **25x**,
  because even the internal walk pays a `stat` per file.
- **The first pass pays; repeats are cheaper.** MediaProvider gives ordinary
  paths an effectively infinite dentry and attribute timeout
  (`FuseDaemon.cpp:508-522,700-701`), so a second `stat` of an unchanged file
  is a kernel cache hit. The first lookup of each file, and every `open()`
  (which always comes back to the daemon), are what cost. MediaProvider
  invalidates the cache when it changes something itself.
- **Readdir itself is not the problem.** One `opendir` plus batched entries is
  a few FUSE calls. What hurts is per-file work on a cold cache: the first
  Details listing, thumbnailers (open every image), `du`, `find`, `rsync`,
  backups and "recent files" scans. A 1,000-photo folder is ~0.2-0.3 s of extra
  latency on the first pass; 10,000 photos is seconds.
- **Streaming large files is much closer to internal.** Reads and writes go
  through the FUSE daemon but are sequential and page-cached; this is not
  measured here, and should be before quoting a number.
- **Nothing at startup changes** as long as configs, caches, the Plasma
  session, Firefox's profile and Flatpak's data stay in the rootfs. Plasma's
  ~90k trapped syscalls at startup are unaffected (`burrow/README.md:54`).
- **Burrow is not the bottleneck.** The same paths already pay the trap when
  reached through `/sdcard`; adding a link or bind in the home does not add
  per-operation work worth measuring next to 225 us.
- **No background indexer is installed** in the desktop package set: Debian
  trixie's `plasma-workspace` depends on `libkf6baloo6`, not on the
  `baloo-kf6` indexer, and the install uses `--no-install-recommends`. If that
  ever changes, exclude the phone folders in `baloofilerc`; otherwise the
  indexer will walk every photo through FUSE on first login.

### Does a symlink avoid the FUSE cost?

**No.** A symlink is only a name. The bytes still live on
`/storage/emulated/0`, whose kernel filesystem is MediaProvider's FUSE mount.
Burrow resolves `~/Downloads -> /sdcard/Download` and then the `/sdcard`
binding to `/storage/emulated/0/Download`; the kernel services the `stat`,
`open` and `read` on that same FUSE mount. A bind is identical. The only
difference between the two is Burrow's 1-2 us guest path walk, which is noise
next to 225 us.

It also cannot be inverted: symlinks *inside* `/sdcard` do not work at all
(the FUSE ops table has no `symlink`), so a link can only live on the ext4 side
and point at FUSE, never the other way round.

What the symlink does change is the **default**: apps that used to open
`~/Downloads` (ext4) now open a FUSE folder and pay FUSE there. That is the
whole cost, and it is exactly the cost of opening `/sdcard/Download` by hand.
The convenience does not create new I/O, it moves it.

The cost disappears only if the bytes are not on shared storage:

- **App-private storage** (the rootfs): fast, but it is not the phone's
  folders, and it lives and dies with the app/rootfs.
- **The FUSE lower filesystem** (`/data/media/0`): only MediaProvider and
  system processes may open it; an app cannot, with or without all-files
  access.
- **A mirror or cache** in app-private storage: fast reads, but doubles the
  space, needs a sync policy, and writes/conflicts become a new problem. Not
  transparent to arbitrary desktop apps; each app would have to be taught to
  use the copy.
- **Kernel FUSE passthrough** (Android 12+): lets the *data* path bypass the
  MediaProvider daemon after the open, so large reads and writes approach
  native speed. Metadata (`lookup`, `stat`, `open`) still goes through the
  daemon, and the app cannot enable it; it is a system property. Worth
  checking on the test device, but not a design lever.

So there is no free lunch: mapping the folders trades metadata latency for
convenience. Map only where that trade is worth it, and keep configs, caches,
indexes and any per-file-heavy work off the phone folders.

### Does a faster runtime help? (DroidDeck's native userland)

No, for the same reason. DroidDeck 0.7.11 removed proot by default: its
`NativeGuest` runs the guest's glibc loader on Android's kernel and an
`LD_PRELOAD` hook translates absolute paths, execs and blocked syscalls
(`runtime/NativeGuest.kt:9-11,96-118`). That removes proot's 40-64 us per path
syscall, and their release chart shows it: process launches 4.2x, `tar` 3.6x,
recursive listing 2.6x, `find` 2.4x, a Python stat walk 1.4x, a CPU-only hash
1.1x (`docs/releases/0.7.11.md:22`). Those are path and process workloads on
the runtime's own app-private rootfs; the chart has no `/sdcard` tree. The hook
still turns a guest path into a host path under `/storage/emulated/0`, and the
kernel still services it through the FUSE mount.

The arithmetic says the same: proot ~40-64 us per path syscall, Burrow ~1.1 us,
a native userland ~0, a `/sdcard` open ~225 us. Moving from proot to native
*on shared storage* would take ~265-290 us to ~225 us - tens of percent, not
the 2.4-3.6x those benchmarks show on ext4.

Their own notes confirm it. In 0.7.11 they still had to stop walking every game
folder on a memory card at session start - cold start plus launch fell from an
average of 104 s to 26 s by not walking it - and in 0.7.0 SD/USB libraries got
a directory cache for missing-file checks. That is caching metadata on a slow
mount: the workaround, not a faster userland. A userland can *hide* the latency
with a directory cache; it cannot remove the FUSE round trip.

DroidDeck-Bionic (the test build on Android's own libc, `docs/releases/0.7.11.md:20`)
changes the libc, not the filesystem: bionic issues the same syscalls and
reaches the same FUSE mount.

### Why the phone's own gallery does not pay this

It does not walk DCIM. It asks MediaStore, and MediaProvider is the other half
of the same system: when a gallery opens a `content://` image, the provider
opens the **lower** file directly and hands the caller that fd
(`MediaProvider.java:10032`); only redaction, transcoding, or a file already
open through FUSE send the caller to a FUSE fd (`:10018-10045`). So:

- album lists and counts: one SQLite query in MediaProvider;
- thumbnails: MediaProvider's thumbnail cache, generated from the lower fs;
- full image: one `content://` open, then native reads on the lower-fs fd.

The first media scan after boot or after a new file is also MediaProvider
walking `/data/media/0`, not the FUSE mount. The FUSE tax is paid by *path*
access, which is exactly what a Linux guest does. The gallery is fast on the
same bytes because it never opens `/storage/emulated/0/DCIM/...`; it asks the
provider. Linux apps cannot use `content://` URIs without a bridge, and a
bridge would need a mount, which is the same privileged wall.

### Could Burrow pass MediaStore fds to the guest?

The reading is correct: MediaProvider gives the caller a database and then a
lower-fs fd per file. In principle Burrow could intercept `openat()` under
`/sdcard`, ask the app to resolve the path through MediaStore and send back the
`ParcelFileDescriptor` over `SCM_RIGHTS`; the guest would then read and `mmap`
the lower file without FUSE.

It is a narrow win at best:

- The open still costs a MediaProvider round trip. `openFileCommon` queries
  the DB by URI, checks access and opens the lower file
  (`MediaProvider.java:9909-10037`); that is most of what the 225 us FUSE open
  spends. The bridge swaps the FUSE hop for a socket hop; it does not remove
  the provider's work. It needs measuring, but it is unlikely to be much
  faster.
- It does not help `readdir`, `stat`, `access` or `readlink`, which is where
  browsing a large DCIM spends its seconds. Serving those from the DB means
  Burrow has to hand out fake directory fds and emulate `getdents`, i.e.
  implement a filesystem in the guest. That is a large feature, not a path
  translation.
- Two views of one file (lower fd for reads, the FUSE path for writes) is the
  cache-coherence problem MediaProvider itself handles with
  `shouldOpenWithFuse` and `invalidateFuseDentry` (`:9987,10027-10060`).
  Burrow would need the same bookkeeping or reads and writes can disagree.
- Writes, renames, locks, inotify and the missing FUSE operations remain
  unsolved.

So the DB+fd model is real, but it is an app API, not a filesystem. Passing an
fd for `open` is a measurable experiment; passing the *directory* is writing a
VFS. Only the latter makes a Linux gallery browse DCIM the way the phone's
gallery does.

### What a file index buys

An index (MediaStore itself, a snapshot of it, or our own scan) gives the
metadata without FUSE: names, sizes, mtimes, media ids and thumbnails. It does
not hand that to arbitrary programs. `ls`, `stat`, Dolphin and Gwenview ask the
kernel, not our index, so something has to answer them:

- **In Burrow:** the index supplies the data, but Burrow must still hand out
  directory fds, emulate `getdents`/`stat`/`access` and pass an fd for `open`.
  That is the VFS from the previous section; the index is the easy half.
- **In a KIO worker** (`androidphone:/DCIM/Camera`): a small worker in the
  guest talks to the app over a Unix socket; the app answers list/stat from
  MediaStore, serves thumbnails from its cache and streams files through the
  provider. Dolphin and Gwenview then browse DCIM at database speed with no
  FUSE and no root. Firefox, LibreOffice and anything that needs a real path
  are not covered.
- **In our own UI:** a DroidNux gallery or file picker can use the index
  directly, with no desktop integration at all.

DroidDeck's directory cache is the first kind used narrowly: it answers its
launcher's own existence checks and stops re-walking game libraries, so a
session does not scan an SD card again. It does not make a terminal's `ls` on
that card fast, because `ls` still goes to the filesystem.

MediaStore already *is* a maintained index with thumbnails, so for DCIM there
is nothing to build; the work is the transport. For files it does not index
(dotfiles, source trees, `Documents`), our own index has to be fed by a scan,
and stale positive/negative answers become the problem.

### Would the VFS pay off?

Only for metadata-heavy, open-light work - and the measured bottleneck is the
open. For a 10,000-photo DCIM:

| Work | Without the VFS | With index + VFS |
|---|---|---|
| browse/`readdir` | FUSE `readdirplus` returns entries and attributes in batches: a few hundred round trips, tens of ms cold, cached afterwards | one index read, a few ms |
| `stat` per entry | served from the same `readdirplus` attributes and the kernel's infinite attr timeout; a miss is a FUSE lookup | index |
| `open` per image | ~225 us, always back to MediaProvider | a MediaProvider open plus a socket hop; roughly the same |
| decode per image | CPU/GPU | unchanged |
| thumbnail | open + decode every image | unchanged unless the thumbnailer asks the index for MediaProvider's thumbnail |

So the VFS removes the tens of milliseconds of listing, not the seconds of
opening and decoding. `readdirplus` is implemented (`FuseDaemon.cpp:2371`) and
modern kernels negotiate it, so a cold `ls -l` is batched, not one FUSE call
per file; the per-file `stat` is a cache hit after that. What stays is `open`,
and the fd bridge does not remove MediaProvider's per-open work.

Real but narrow wins: `find`, `du`, `rsync --dry-run` or a build tool's
existence checks over a huge tree on a cold cache, where the index answers
"missing" without a syscall. Those are also the workloads where a stale index
is most damaging.

The cost is disproportionate: Burrow would need per-process directory-fd state,
`getdents`/`seekdir`/`telldir`, `openat(dirfd)`, `..`, `O_PATH`, `fstat`,
`fchdir`, `renameat`/`unlinkat` against synthetic nodes, plus invalidation and
coherence with the real FUSE view - in a freestanding static binary with no
libc. Writes, xattrs, symlinks and `exec` remain broken either way.

Verdict: not worth it for DCIM. A KIO worker gets the listing, the thumbnails
and the fast provider fds for the UI people actually browse, at a fraction of
the surface. Revisit the VFS only if a device trace shows a POSIX workload
spending most of its time in `stat`/lookup rather than in `open` or decode.

### Can we pre-warm the cache?

Technically yes. MediaProvider's dentry and attribute timeouts are effectively
infinite (`FuseDaemon.cpp:508-522,700-701`), the caches live on the shared
`/storage/emulated/0` superblock, and Burrow uses the same mount, so a walk
from the app warms them for the guest. Walking a directory through FUSE once -
at session start or in the background - makes later `stat`s cache hits.

It mostly moves cost rather than removing it:

- `readdirplus` is implemented (`:2371`) and returns attributes with the
  listing, so the first listing already warms what it needs. Pre-walking does
  not save that listing; it does the same round trips earlier. Whether a given
  `ls` uses `readdirplus` depends on what the kernel negotiates, so this needs a
  measurement, not an assumption.
- It does not warm `open`. Fds are per-process and ephemeral, and the ~225 us
  open is the measured bottleneck: every thumbnail and full-size view pays it
  again. Holding thousands of fds open is not an option.
- Reading image contents to warm the page cache is not free, is evicted under
  pressure, and still leaves the open. It may not even share cache with the
  FUSE inode unless passthrough is active.
- MediaProvider invalidates entries when files change, and a camera writing a
  photo invalidates the parent/entry, so a long-lived warm cache is
  best-effort.
- A MediaStore query does not populate the dentry cache; only path operations
  through FUSE do.

The pre-warm that pays is **thumbnails**: have MediaProvider generate them (or
have the KIO worker ask for them), so the viewer does not open and decode every
original. That is the app-level route again, not a path-cache trick.

### How to measure it on a device

Run the same tree in three places - `~/Documents` (phone), `~/Desktop`
(internal), and a copy in `~/.local/share` (internal) - with a static binary as
in the earlier benchmark. If that is not at hand, `perl` is in the image and is
good enough to show the ratio (its own overhead is a floor for the internal
case, while FUSE's 225 us dominates the phone case):

```perl
# phone-bench.pl DIR
use Time::HiRes qw(time);
my $d = shift;
my $t = time;
opendir my $h, $d or die $!;
my @f = grep { !/^\.\.?$/ } readdir $h;
my ($n, $bytes) = (0, 0);
for my $f (@f) {
    my $p = "$d/$f";
    my @s = lstat $p or next;
    next unless -f _;
    open my $fh, '<', $p or next;
    $bytes += $s[7]; $n++;
}
printf "%s: %d files, %.1f ms, %.1f MB/s\n", $d, $n, 1000 * (time - $t), $bytes / 1e6 / (time - $t);
```

Then check the real workloads: Dolphin's Details view on `~/Pictures`, a
Gwenview thumbnail pass, `git clone` into `~/Downloads`, `tar xf` of an archive
containing a symlink, and `cp -a ~/Pictures /tmp/` (which is `EXDEV` and turns
into copy + delete).

## The other direction: the Linux home on the phone

Question: can Android apps see the desktop user's folders while the container
is stopped?

Not as a normal path, unless the files are on shared storage. App-private
files (`/data/data/app.droidnux/...`) are protected by SELinux from every other
app whatever their mode, and Android has no unprivileged bind mount or symlink
that gives another app a POSIX path into them. There are two real options:

- **Put the folders on shared storage** (the mapping above, or an explicit
  export). Then any app - Files, Gallery, an editor - sees them as ordinary
  files, the container does not need to be running, and they survive an
  uninstall. The price is the FUSE cost and the FUSE semantics described
  above.
- **A `DocumentsProvider` (SAF)** in the app, rooted at selected folders in
  the rootfs home. Android's Files app and any SAF picker can browse, open and
  create files; the provider runs in the app process, so the desktop and
  container do not need to be up (the system cold-starts the app; a
  force-stopped app cannot serve). I/O stays on app-private storage and keeps
  internal speed: `openDocument` hands the consumer an fd to the real file, so
  no FUSE is involved.

Limits of the provider: it is a `content://` tree, not a path. MediaStore,
Gallery apps and anything that scans folders will not index it, and only
SAF-aware apps use it. It also cannot be the answer for photos unless the
app also exports them into shared storage.

Either way, expose an allowlist (`Documents`, `Download`, `Pictures`, `Music`,
`Videos`), never the whole home: `~/.ssh`, `~/.config`, browser profiles,
keyrings and Flatpak data are secrets. A provider must canonicalize and stay
inside its root, and must not follow the phone-folder links back into
`/sdcard` unless that is intended.

The combination that works: home internal for speed, a SAF root for the Files
app, and an explicit "export to phone" for the few things the gallery must
index. A normal Android path with internal-storage speed needs root or a
MediaProvider change.

## What FUSE does not do

This is Android's MediaProvider FUSE (Android 11+), and it is deliberately not
POSIX. From `MediaProvider/jni/FuseDaemon.cpp` (`main`):

| Operation | Behaviour | Consequence for a phone-backed home folder |
|---|---|---|
| `symlink` | not in the ops table (`:2349`) | `ln -s`, git checkouts with symlinks, `tar xf` of archives with symlinks fail. |
| `link` | not in the ops table (`:2351`) | no hard links; Burrow's link2symlink fallback also needs `symlinkat`, so it fails too. `cp -al`, `rsync -H` fail. |
| `chmod`/`chown` | "should NEVER be implemented" (`:1111-1112`); mode is ignored and success returned | `chmod +x` "works" but the mode never changes. |
| xattr | all four ops commented out (`:2357-2360`) | `cp --preserve=xattr`, ACLs, capabilities and some archivers warn or fail. |
| `exec` | FUSE is mounted `MS_NOEXEC`; `X_OK` returns `EACCES` (`:2197-2199`) | nothing in `~/Downloads` can be run directly; `~/.local/bin` and AppImages must stay internal. |
| `O_DIRECT` | stripped (`:1537-1545`) | ignored; harmless. |
| locking | `flock`/POSIX-lock ops are not forwarded | kernel-local locking only; SQLite and most editors are fine, cross-process locks are not shared with Android. |

So the phone folders are fine for documents, photos, music, video and archives,
but not a place for a source tree, an installed app, a database or anything
that relies on Unix permissions. That is another reason to keep only the five
content folders mapped and leave the rest of `$HOME` alone.

Not verified: whether inotify on the FUSE mount sees changes that MediaProvider
makes on the lower filesystem itself (for example a system-trashed photo).
Changes made by Android apps go through the same FUSE mount and should notify
normally. Dolphin's auto-refresh needs a device check.

## Limitations of this investigation

- No device was attached, so no new measurements. The FUSE figure is a single
  data point from another session, on another device and Android version.
- The AOSP source read is `main`, not the exact MediaProvider build on the
  test phone. OEMs can change details, though the missing ops are policy, not
  configuration.
- Debian trixie's Dolphin/KIO trash and preview behaviour on FUSE is reasoned
  from KIO's cross-device handling, not observed here.
- Multi-user Android (`/storage/emulated/10`) and SD-card-backed folders are
  not covered. Note that Burrow's owner fix keys on `/storage/emulated/0`
  (`trap.c:309`), so a secondary Android user would need that path fixed too.
- The "existing non-empty folder" policy is a product decision, not resolved
  here. The safe default (leave it, report it) means some users will not get
  the feature until they move their files themselves.

## Recommendation and next steps

1. Add `phoneFolders: Boolean` to `DesktopSettings` (default on when all-files
   access is granted), with a warning that these are the phone's real folders,
   shared with Android apps and cloud sync, and that deleting here deletes
   there.
2. Add `PhoneFolders` (Kotlin, in `container/`) that resolves the XDG names
   from `user-dirs.dirs`, links empty/missing folders to the phone, records the
   links it made, and removes only those links when off or when `/sdcard` is
   absent. Call it from `DesktopEnvironment.prepare`.
3. Add tests next to `RootfsReplaceTest`/`SymlinkSafetyTest`: rootfs reset with
   a phone link keeps the target; "off" removes only our links; a non-empty
   folder is left alone; a link is not created when `/sdcard` is missing.
4. Write `user-dirs.dirs` as usual; no Dolphin place changes are needed, since
   the place titles already follow the resolved XDG paths. Drop or keep the
   `~/Android` link - with the five folders mapped it becomes a second view of
   the same storage.
5. Measure on a phone with the script above and with Dolphin Details view on a
   large `~/Pictures`; if picture browsing is too slow, make the five folders
   individually optional and leave `~/Pictures` internal by default.
6. Decide the trash story before shipping: confirmed permanent delete, or
   KIO's copy-to-internal-trash with its space cost.
