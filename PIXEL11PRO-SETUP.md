# Pixel 11 Pro (grizzly) — Root Setup

## Overview

This guide covers obtaining root on a carrier-locked US Mobile Pixel 11 Pro
using CVE-2026-43499 (GhostLock) + ReSukiSU/KernelSU LKM late-load.

**Two modes:**
- **Temporary (locked bootloader):** Exploit → LKM late-load. Lost on reboot.
- **Persistent (unlocked bootloader):** Exploit once → `ksud boot-patch --flash` →
  KernelSU in boot image. Survives reboot and OTA (with slot patching).

**Target build:** `CD1A.260618.001.C2`
**Kernel:** `6.12.69-android16-6-gcdc3e5d4075f-ab15730085-4k`
**KMI:** `android16-6.12`

> ⚠ **DISABLE AUTO-UPDATE IMMEDIATELY.** CVE-2026-43499 was patched in the
> **November 2026** Android security bulletin (patch level 2026-11-05). Any OTA
> from November onward closes the vulnerability. The exploit works ONLY on builds
> with the June–October patch level.
>
> Settings → System → Software updates → Auto-update system → OFF
> Also: Settings → System → Developer options → Automatic system updates → OFF
>
> The exploit payload is also build-specific. If the phone has been updated past
> CD1A.260618.001.C2, the kernel offsets will not match and the exploit will fail.
> A locked bootloader + AVB rollback protection makes downgrading impossible.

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

> ⚠ **Wi-Fi MUST be connected before running the exploit.** The KASLR bypass
> ("slide") uses TCP OOB on localhost. SELinux blocks loopback packets when no
> network is active (`unlabeled` packet class denied for `shell` domain). Without
> Wi-Fi, every slide attempt fails with `errno=111` (ECONNREFUSED) and the exploit
> exhausts all retries. Confirmed 2026-12-04: 40+ slide failures on attempt 2/3,
> all due to `avc: denied { send } tcontext=u:object_r:unlabeled:s0 tclass=packet`.

The exploit flow:
1. Payloads extracted to `/data/local/tmp/`
2. GhostLock futex PI stack UAF → kernel R/W
3. KASLR bypass via TCP OOB slide (requires network — see warning above)
4. Credential + SELinux patching → root
5. `call_usermodehelper` spawns su daemon on Unix socket
6. `ksud late-load --allow-shell --kmi android16-6.12` loads KernelSU module
7. `ksud debug info` verification confirms active KernelSU (patched — see below)
8. Manager signature verified and registered via `ksud kernel dynamic-manager set`
9. RIL service call 151 attempted for carrier unlock

The process takes 30-120 seconds. Watch the log for `[+] KernelSU LKM verified`.

> **SECCOMP fix (commit e3c2824):** The original `verifyKernelSuLoaded` calls
> `NativeProbe.getKernelSuInfoNative()` which makes a custom syscall. Android 17's
> SECCOMP policy (Tensor G6) kills the calling thread with SIGSYS (signal 31,
> syscall 142) before `registerManager` runs. The patched app verifies via
> `ksud debug info` through the temp root helper instead.

---

## Step 5 — Verify root and enable adb root

```sh
# 1. Check KernelSU driver is loaded
adb shell /data/local/tmp/ksud-pixel debug info
# Should output: lkm: true, late_load: true, runtime_mode: late-load

# 2. Verify root shell works
adb shell 'echo "id" | /data/local/tmp/ksud-pixel debug su'
# Should output: uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0

# 3. Enable adb root via KSU adb_root feature + libadbroot.so
# Build libadbroot.so from KernelSU source (manager/app/src/main/cpp/adbroot.cc):
#   aarch64-linux-android35-clang++ -shared -fPIC -O2 -std=c++17 \
#     -static-libstdc++ -ldl -Wl,-soname,libadbroot.so -fvisibility=hidden \
#     -o libadbroot.so adbroot.cc
# Push and install:
adb push libadbroot.so /data/local/tmp/libadbroot.so
adb shell 'echo "
cp /data/local/tmp/libadbroot.so /data/adb/ksu/lib/libadbroot.so
chmod 644 /data/adb/ksu/lib/libadbroot.so
/data/local/tmp/ksud-pixel feature set adb_root 1
" | /data/local/tmp/ksud-pixel debug su'

# Restart adbd (WARNING: set up a watchdog first — see safety notes below)
adb shell 'echo "setprop ctl.restart adbd" | /data/local/tmp/ksud-pixel debug su'
# Wait 3-5s for reconnection:
adb root
# Should output: adbd is already running as root

# 4. Check ReSukiSU Manager shows "Working"
# Open the Manager app — it should show:
#   Working  [LKM]  [Jailbreak mode]
#   Active Manager: UID: <uid> (ReSukiSU)
```

### How libadbroot.so works

The KSU kernel module's `adb_root` feature hooks adbd's `execve` syscall. When
adbd starts, the kernel:
1. Checks `/data/adb/ksu/lib/libadbroot.so` exists
2. Injects `LD_PRELOAD=libadbroot.so` into adbd's environment
3. Sets adbd's credentials to root at kernel level

The library then hooks `__system_property_find` and `__system_property_read_callback`
so adbd reads `service.adb.root=1`, and hooks `__android_log_is_debuggable()` to return 1.
This prevents adbd from dropping privileges. It also no-ops `selinux_android_setcon`
to prevent SELinux context transition, and cleans up `LD_PRELOAD`/`LD_LIBRARY_PATH`
from the environment.

### adbd restart safety

Before restarting adbd, launch a detached root watchdog that will recover connectivity
if adbd fails to come back:

```sh
adb shell 'echo "setsid sh -c \"/data/local/tmp/adb_watchdog_v2.sh\" </dev/null >/dev/null 2>/dev/null &" | /data/local/tmp/ksud-pixel debug su'
# Wait 1s for watchdog to start, then trigger restart:
adb shell 'echo "setprop ctl.restart adbd" | /data/local/tmp/ksud-pixel debug su'
```

The watchdog monitors for 45s. If adbd doesn't come back, it disables `adb_root`,
removes the LD_PRELOAD hook, and forces USB reconfiguration.

---

## Step 6 — Persistent root (requires bootloader unlock)

> This step converts temporary root into permanent root that survives reboot.
> Requires: an unlocked bootloader. See "Bootloader unlock path" below.

```sh
# 1. From root shell, patch the boot image in-place
adb shell 'echo "/data/local/tmp/ksud-pixel boot-patch --kmi android16-6.12 --flash" | /data/local/tmp/ksud-pixel debug su'
# This extracts the current boot image, patches it with KernelSU, and flashes
# the patched image back to the boot partition.

# 2. Reboot — KernelSU is now in the boot image
adb reboot

# 3. After reboot, verify
adb shell /data/local/tmp/ksud-pixel debug info
adb shell su -c id
```

### OTA survival

After installing an OTA (without rebooting), use ReSukiSU Manager's "Install to
inactive slot" to patch the new boot image before rebooting. The new kernel must
be KMI-compatible (android16-6.12).

---

## Bootloader unlock path

The bootloader must be unlocked to flash a patched boot image. On carrier-locked
Pixels, this requires removing the carrier lock first.

```sh
# 1. From root shell, enable OEM unlock and attempt carrier unlock
adb shell 'echo "settings put global oem_unlock_allowed 1; setprop persist.sys.oem_unlock_allowed 1; service call phone 151 i32 1 i32 0 i32 0 i32 1 i32 0 i32 1 i32 0 i32 0 i32 0" | /data/local/tmp/ksud-pixel debug su'

# 2. Reboot and check if OEM unlock toggle appeared in Developer Options
adb reboot
# Settings → System → Developer options → OEM unlocking (should now be visible/enabled)

# 3. If OEM unlock is available, unlock the bootloader
adb reboot bootloader
fastboot flashing unlock
# WARNING: This wipes all data on the device!
# After unlock, re-setup and re-run the exploit, then do Step 6.
```

---

## Quickstart (fastest path to root from a clean phone)

1. Enable USB debugging, connect USB
2. Install Shizuku, start it via `adb shell sh /storage/.../start.sh`
3. Install Root My Pixel + ReSukiSU Manager APKs
4. Connect Wi-Fi (required for KASLR bypass)
5. Open Root My Pixel, grant Shizuku, tap Install
6. Wait 30-120s for `[+] KernelSU LKM verified`
7. Build and install libadbroot.so (see Step 5 for build command):
   ```sh
   adb push libadbroot.so /data/local/tmp/libadbroot.so
   adb shell 'echo "cp /data/local/tmp/libadbroot.so /data/adb/ksu/lib/libadbroot.so; chmod 644 /data/adb/ksu/lib/libadbroot.so; /data/local/tmp/ksud-pixel feature set adb_root 1; setprop ctl.restart adbd" | /data/local/tmp/ksud-pixel debug su'
   ```
8. Wait 3-5s, `adb root` → "adbd is already running as root"
9. For persistent root: unlock bootloader (Step 6), then `ksud boot-patch --flash`
   (currently blocked by carrier lock — see Bootloader unlock path)

---

## Status table (LKM late-load on Android 17 / Tensor G6)

| Feature | Status | Notes |
|---------|--------|-------|
| KernelSU LKM loaded | Working | Module loaded via `call_usermodehelper` |
| ReSukiSU Manager | Working | Shows "Working", Active Manager set |
| Root via `ksud debug su` | Working | uid=0(root) context=u:r:ksu:s0 |
| `adb root` / `adb shell` as root | **Working** | KSU `adb_root` feature + libadbroot.so LD_PRELOAD hook |
| Root grant to apps | Working | Manager registered; apps request root normally |
| `su_compat` (traditional su) | NOT_SUPPORTED | LKM compile-time; use `ksud debug su` instead |
| `adb_root` (kernel feature) | **Working** | `ksud feature set adb_root 1` + libadbroot.so at `/data/adb/ksu/lib/` |
| SELinux | Enforcing | Exploit sets permissive during run only |
| RIL 151 carrier unlock | Inconclusive | Returned success; SIM effect unverified |
| Persistent root | Requires BL unlock | `ksud boot-patch --flash` after bootloader unlock |
| OEM/bootloader unlock | **Blocked** | Carrier crypto sig required (VendorLockAidl HAL + TEE) |

### Using root from ADB shell

```sh
# Via ksud debug su (always works after exploit)
echo 'id' | /data/local/tmp/ksud-pixel debug su
echo 'whoami; getenforce; mount | grep tmpfs' | /data/local/tmp/ksud-pixel debug su

# Via adb root (after resetprop setup — standard adb shell is root)
adb root
adb shell id    # uid=0(root)

# Multiple commands via script pipe
echo 'cat /proc/version; ls -la /data/adb/' | /data/local/tmp/ksud-pixel debug su
```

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

**CVE-2026-43499 was patched in the November 2026 bulletin (2026-11-05 patch level).**
Any build from November onward is immune. Only June–October builds remain exploitable.
Porting the payload to a December build is pointless — the vulnerability is closed.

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

## SIM-Lock Bypass Options (separate from root)

### Option A — oobconfig AppOps bypass (ADB only, no root needed)

Restricts `com.google.android.apps.work.oobconfig` to prevent carrier lock enforcement.
Confirmed working on Android 17 (Pixel 6a CP2A.260705.006); **untested on Pixel 11 Pro
specifically** but targets the same package present on all Pixels.

**Requires:** factory reset + offline initial setup (no SIM, no Wi-Fi during OOBE).

```sh
adb shell cmd appops set com.google.android.apps.work.oobconfig WAKE_LOCK deny
adb shell cmd appops set com.google.android.apps.work.oobconfig RUN_IN_BACKGROUND deny
adb shell cmd appops set com.google.android.apps.work.oobconfig RUN_ANY_IN_BACKGROUND deny
adb shell cmd appops set com.google.android.apps.work.oobconfig START_FOREGROUND deny
adb shell cmd appops set com.google.android.apps.work.oobconfig ACCESS_RESTRICTED_SETTINGS deny
```

**Caveats:**
- Physical SIM only — eSIM does not reliably work
- **Not persistent across reboots.** Each reboot: airplane mode → reboot → clear Device
  Setup cache → disable background data → disable airplane mode
- Requires the initial setup to be done offline (skip Wi-Fi, skip SIM)

### Option B — RIL service call (requires temp root)

A Pixel 8a user published a working carrier unlock via direct RIL call that **survived OTA**:

```sh
# Via ksud debug su (the working root shell)
echo 'service call phone 151 i32 1 i32 0 i32 0 i32 1 i32 0 i32 1 i32 0 i32 0 i32 0' | /data/local/tmp/ksud-pixel debug su
```

Ref: github.com/vakxden/Carrier-Unlock-Pixel8a

**Pixel 11 Pro test result (2026-12-04):**
- From ksud root shell: `Result: Parcel(00000000 00000000)` — **returned success**
- From app install flow (kernel context, pre-lateload): also returned success (binder call
  allowed under permissive SELinux)
- SIM state: still `NOT_READY` after both calls + airplane toggle — unclear whether the
  unlock took effect or the SIM needs reinsertion / reboot to reinitialize. The `service
  call phone 150` (carrier restriction query) count changed from 35 to 36 entries.
- **Verdict: inconclusive.** The call succeeded at the AIDL level but the practical
  carrier unlock effect is unverified. Insert a different-carrier SIM to test.

**Caveats:**
- Only confirmed on Pixel 8a (Tensor G3) — Pixel 11 Pro result above is inconclusive
- Must use `ksud debug su` root shell, not the app's `runHelper` (SELinux blocks
  `/system/bin/service` from kernel context after late-load restores enforcing)
- Test carefully; wrong service call arguments could brick the modem config

### Option C — Wait for US Mobile carrier unlock

US Mobile Black Friday unlock policy (from Reddit r/USMobile, inconsistent support answers):
- **Activate within 15 days of purchase → unlock after 60 days of service**
- Activate after 15 days → locked for 12 months from purchase date
- No confirmed early-unlock exception exists

**If you bought on Nov 27 and activated promptly, carrier unlock arrives ~late January 2027.**

### Summary

| Method | Pixel 11 confirmed? | Persistent? | Needs root? | Risk |
|--------|---------------------|-------------|-------------|------|
| oobconfig AppOps | No (yes on 6a/A17) | No (redo per reboot) | No (ADB) | Low |
| RIL service call 151 | No (8a only) | Yes (survived OTA) | Yes | Medium |
| US Mobile unlock | N/A | Yes | No | None |

**Recommendation:** Try the oobconfig bypass first (zero risk, ADB-only). If persistent
unlock is needed and you have temp root, attempt the service call 151 — but test carefully
on this Tensor G6 device. Carrier unlock is the safest path if the 60-day window applies.
