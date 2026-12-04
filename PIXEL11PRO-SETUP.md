# Pixel 11 Pro (grizzly) — Temporary Root Setup

## Overview

This guide covers obtaining **temporary root** on a carrier-locked US Mobile Pixel 11 Pro
using CVE-2026-43499 (GhostLock) + ReSukiSU/KernelSU. The exploit provides kernel-level
root that does **not** survive a reboot. The bootloader stays locked; the carrier lock is
untouched.

**Target build:** `CD1A.260618.001.C2`
**Kernel:** `6.12.69-android16-6-gcdc3e5d4075f-ab15730085-4k`
**KMI:** `android16-6.12`

> ⚠ The exploit payload is build-specific. If the phone has been updated past
> CD1A.260618.001.C2, the offsets will not match and the exploit will fail or crash.
> A locked bootloader + rollback protection makes downgrading unlikely.

---

## Prerequisites

| Item | Why |
|------|-----|
| USB debugging enabled | ADB access for Shizuku setup |
| Shizuku (adb start) | Provides uid 2000 shell context the exploit runs in |
| ReSukiSU Manager APK | Manages root grants after KernelSU loads |
| Root My Pixel v1.5 APK | Wraps the exploit + KernelSU installer |
| ADB + platform-tools on PC | For Shizuku authorization and device identification |

---

## Step 0 — Identify the installed build

Before anything else, confirm the phone's build:

```sh
adb shell getprop ro.product.device        # expect: grizzly
adb shell getprop ro.build.display.id       # expect: CD1A.260618.001.C2
adb shell getprop ro.build.version.security_patch
adb shell uname -r                          # expect: 6.12.69-android16-6-g...
adb shell getprop ro.bootloader
```

If `ro.build.display.id` is **not** `CD1A.260618.001.C2`, the payload will not work
for this build. See "Build mismatch" below.

---

## Step 1 — Enable USB debugging

1. Settings → About phone → tap "Build number" 7 times
2. Settings → System → Developer options → USB debugging → ON
3. Connect USB, authorize the PC's RSA key on the phone

---

## Step 2 — Install Shizuku

1. Install Shizuku from Play Store or sideload the APK
2. Open Shizuku on the phone
3. From the PC:
   ```sh
   adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh
   ```
   If that prints nothing useful, first launch Shizuku on the phone, then retry.
4. Shizuku's status should show "Running" with uid 2000

---

## Step 3 — Install the APKs

```sh
# Root My Pixel v1.5 (includes grizzly payload)
adb install releases/app-debug.apk

# ReSukiSU Manager (download latest from GitHub)
# https://github.com/nickmrepo/ReSukiSU/releases
adb install resukisu-manager.apk
```

---

## Step 4 — Run the exploit

1. Open Root My Pixel on the phone
2. It should auto-detect: `grizzly / 6.12.69-android16-6 → grizzly-CD1A.260618.001.C2`
3. Grant Shizuku permission when prompted
4. Tap **Install**

The exploit flow:
1. Payloads extracted to `/data/local/tmp/`
2. GhostLock futex PI stack UAF → kernel R/W
3. KASLR bypass via KernelSnitch
4. Credential + SELinux patching → root
5. `call_usermodehelper` spawns su daemon on Unix socket
6. `ksud late-load --kmi android16-6.12` loads KernelSU module
7. UAPI verification confirms active KernelSU

The process takes 30-120 seconds. Watch the log for `[+] KernelSU verified`.

---

## Step 5 — Verify root

```sh
adb shell su -c id
# Should output: uid=0(root) gid=0(root) ...
```

Or install a root checker app.

---

## What you get

- **Temporary root** via KernelSU (ReSukiSU)
- Root grants managed through ReSukiSU Manager
- SELinux set to permissive for the session
- Root su binary at `/data/local/tmp/su`
- Daemon socket at `/data/local/tmp/temp_su.sock`

## What you do NOT get

- Permanent root (lost on reboot)
- Bootloader unlock
- Carrier/SIM unlock
- Modified boot image
- Survival across OTA updates

After every reboot, re-run the exploit from Root My Pixel.

---

## Build mismatch

If the phone is on a **newer** build (e.g. CP4A.261105.040 or CP4A.261205.008):

- **Downgrading is blocked** by AVB rollback protection on a locked bootloader
- OTA sideloading an older package via recovery also fails (timestamp check)
- A new payload would need to be created for the newer kernel:
  1. Extract `boot.img` from the factory image
  2. Run `kallsyms-finder` on the kernel Image
  3. Extract BTF struct offsets
  4. Create a new `src/targets/grizzly-<build>/target.h`
  5. Rebuild with `make TARGET=grizzly-<build>`
  6. The CVE itself may or may not be patched in the newer kernel

**Check whether Google's December security bulletin patches CVE-2026-43499 before
attempting to port the payload to a newer build.**

---

## Building from source

```sh
# Set NDK path (r28c installed at C:\android-ndk\android-ndk-r28c)
export ANDROID_NDK_HOME=/c/android-ndk/android-ndk-r28c

# On Windows, the Makefile's uname detection fails. Build directly:
NDK_CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android35-clang"
TARGET="grizzly-CD1A.260618.001.C2"
mkdir -p build/$TARGET

# Debug .so (for testing)
$NDK_CC -DAPP_PAYLOAD=1 -fPIC -O2 -g0 -Wall -Wextra \
  -Wno-unused-parameter -Wno-sign-compare \
  -Isrc/612 -Isrc \
  -DTARGET_HEADER='"targets/$TARGET/target.h"' \
  -DTARGET_CONFIG_H='"targets/$TARGET/target.h"' \
  src/612/main.c src/612/util.c src/612/slide612.c \
  src/612/fops.c src/612/pipe.c src/612/root.c src/612/preload.c \
  -shared -pthread -o build/$TARGET/cve-2026-43499-app.so

# Release .so (stripped, optimized)
$NDK_CC -DAPP_PAYLOAD=1 -fPIC -Oz -g0 \
  -fno-unwind-tables -fno-asynchronous-unwind-tables \
  -ffunction-sections -fdata-sections \
  -Wall -Wextra -Wno-unused-parameter -Wno-sign-compare \
  -Isrc/612 -Isrc \
  -DTARGET_HEADER='"targets/$TARGET/target.h"' \
  -DTARGET_CONFIG_H='"targets/$TARGET/target.h"' \
  src/612/main.c src/612/util.c src/612/slide612.c \
  src/612/fops.c src/612/pipe.c src/612/root.c src/612/preload.c \
  -shared -pthread \
  -Wl,--gc-sections -Wl,--icf=all -s -o build/$TARGET/cve-2026-43499-app.release.so

# Root helper binary (su daemon)
$NDK_CC -fPIE -pie -O2 -g0 -Wall -Wextra \
  src/su_daemon.c -ldl -o build/$TARGET/cve-2026-43499-root
```

---

## Files in this repo

| Path | Description |
|------|-------------|
| `src/612/` | 6.12 kernel exploit chain (GhostLock data-only route) |
| `src/targets/grizzly-CD1A.260618.001.C2/target.h` | Pixel 11 Pro offset definitions |
| `releases/app-debug.apk` | Root My Pixel v1.5 (pre-built, gitignored) |
| `images/` | Factory/OTA images (gitignored, large) |
| `build/` | Compiled payloads (gitignored) |

## Upstream repos

- **App:** https://github.com/alex193a/Root-My-Pixel
- **Payloads:** https://github.com/alex193a/Root-My-Pixel-Payloads
- **Exploit:** https://github.com/NebuSec/CyberMeowfia (IonStack / GhostLock)
- **KernelSU:** ReSukiSU (fork of KernelSU)

## Option 3 — SIM-lock bypass (separate from root)

The maintained Pixel Device Setup bypass restricts `com.google.android.apps.work.oobconfig`
to prevent SIM-lock enforcement. It provides **SIM-lock bypass only** — not OEM/bootloader
unlock.

See research notes for current status and Pixel 11 compatibility.
