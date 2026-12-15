## Filesystem

Do not assume a filesystem implementation detail that you observed on one machine also holds on another.
ext4, btrfs, tmpfs, and xfs disagree.
A test or a probe that passes on one of them can fail on another for that reason alone.

The desktop is btrfs on `/` and `/home`, and tmpfs on `/tmp`.
GitHub-hosted Ubuntu runners keep the workspace on ext4.
Ubuntu 26.04 also mounts `/tmp` as tmpfs.
Gradle `Test` sets `java.io.tmpdir` to the project build directory, so a test's temp files are on the workspace
filesystem, not necessarily on `/tmp`.

### Do not assume

- `File.listFiles`, `java.nio.file.Files.list`, or `readdir` order.
  Order is not creation order on every filesystem, and trying both creation orders does not cover ext4.
  ext4 with `dir_index` lists a one-block directory in hash order.
  The hash seed belongs to that filesystem, so the order is stable on one disk image and different on another.
  btrfs on the desktop follows creation order.
  tmpfs on the desktop lists in reverse insertion order.
  If a test needs a child to be visited first, the code under test has to sort.
  Sorting the names in the test is not enough while the walk still follows `readdir`.
- Inode reuse after unlink.
  ext4 recycles an inode number as soon as the last name is gone.
  `BasicFileAttributes.fileKey` is device plus inode on Linux, so a replaced Unix socket or file can keep the same key.
  A reuse probe on the desktop's tmpfs did not recycle.
  The same probe on a GitHub runner did.
  Do not use `fileKey` as proof that a path was replaced.
- Directory-entry slot reuse, link-count timing, or timestamp granularity.
  Those differ by filesystem as well.

When a test depends on one of these, say so in the test, and make the code choose the order or the identity explicitly.
