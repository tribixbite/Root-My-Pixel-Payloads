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

## Current investigation — backups first (2026-12-04)

Live USB inspection found **CD1A.260618.001.A7**, fingerprint
`google/grizzly/grizzly:17/CD1A.260618.001.A7/15768489:user/release-keys`,
slot `_a`, and the **exact kernel above**. The target directory is named C2;
that name does not establish which firmware is installed. The user clarified the installation command was
`C:/platform-tools/adb.exe sideload ./grizzly-ota.zip` from platform-tools.
That ZIP's metadata declares this exact A7 fingerprint and June 5 patch level;
the installed split fingerprints are consistently A7. This confirms the selected
OTA target, not every installed partition byte.

Root is currently active (`uid=0`, `u:r:ksu:s0`); bootloader is locked with
verified boot green. Both SIM slots report `NOT_READY`. Named getter diagnostics
returned unrestricted carrier rules (empty lists, default 1, restriction status
1), while OEM carrier permission and user/device permission are **both false**.
This establishes the reported rules and separate OEM barrier, not working
cellular service or persistence across reboot.

Backup evidence: `backups/20261204T162730Z/manifest.json`, `verification.txt`, and
`lock-diagnostics.txt`. Independently verified **55 artifacts / 1,286,279,379
bytes**, including 31 partition images and six raw files with matching expected
sizes and source-before/host/source-after SHA-256. Both live tar archives parse
(14 and 103 members). Modem firmware A/B, userdata, super, and hardware-backed
secrets were not backed up. The temporary diagnostics JAR was removed; checkout
was verified FREE at 16:40:47 UTC. No reboot or modem/settings writes occurred.

The local `images/grizzly-ota-cd1a.260618.001.c2.zip` is an **OTA**, not a fastboot
factory-image bundle. Its metadata targets C2/15765200 with June 5 patch and
timestamp 1782890869, earlier than A7's 1782930237. Do not assume recovery will
accept that older timestamp. There is no current evidence that switching to C2
would fix carrier OEM permission. Keep A7 while investigating. Separately,
`C:/platform-tools/grizzly-ota2.zip` targets **December CP4A.261205.008.B2**, not
C2; do not mistake it for the June image.

Keep this root session: no reboot, update, flash, factory reset, rerun of the
installer, carrier-rule write, or airplane-mode cycle while collecting backups.
Check `/sdcard/agent-sharing.md` before device use; acquire and verify checkout,
then check in even on failure. Stop at a lock screen.

### SIM, setup notification, and OEM permissions (read-only follow-up)

User confirmed **never activated / no carrier eSIM**. The current `NOT_READY`
state is explained by the absence of an active cellular profile; it is not
independent evidence of a carrier lock or setup failure. Telephony exposes one
nonremovable built-in eUICC with two ports, empty ICCIDs, zero applications and
no active subscriptions. `mUiccApplicationsEnabled=true`; the profile log says
`NOT_READY because mUiccApplication is null`. Only disabled Bootstrap/Skylo
profiles appear in the stored subscription records. Do not describe this as
someone disabling UICC applications or assume a physical SIM slot is available.

Evidence: `backups/20261204T170159Z-sim-investigation/` contains hashed device
reports, the exact oobconfig APK and OEM HAL, and `lock-diagnostics.txt`.
All 29 distinct manifest artifacts were independently rehashed without a
mismatch. Checkout was verified FREE at 17:06:45 UTC, the temporary helper JAR
was removed, and root/launcher state was preserved.
`notifications.txt:230` identifies `com.google.android.setupwizard`, title
"Finish setting up your device", text "Copy data from another device".
`provisioning.txt:1` records `device_provisioned=1` and `user_setup_complete=1`.
The reminder is a transfer/setup-personalization flow, not evidence that core
setup is incomplete. No notification was canceled and no setup component was
disabled or bypassed.

The individual OEM getters still return carrier=false and user/device=false;
`getLockName=01.01`. Vendor init/VINTF identify
`/vendor/bin/hw/android.hardware.oemlock-service.citadel`. User 0 also has the
base `no_oem_unlock` restriction, with no device-policy restrictions. Removing
that base restriction would not by itself change either protected HAL flag.
The user/device getter is a separate HAL permission, not the base user restriction.

The installed oobconfig app (Device Setup, version 1.0.909815892) is distinct
from SetupWizard. Its privileges, SIM-lock components and APK code establish
participation in modem and OEM provisioning:

- `oobconfig-smali/com/google/android/apps/work/oobconfig/DeviceRestrictionsTask.smali:831`
  reads `DeviceProvisioningConfig.enableOemUnlockBlob_` and passes its bytes to
  `OemLockManager.setOemUnlockAllowedByCarrier(true, blob)` at line 883.
- `oobconfig-smali/com/google/android/apps/work/oobconfig/simlock/SimLockTask.smali:1771`
  calls `setCarrierRestrictionRules`. The app can apply later configuration;
  current unrestricted rules are not proof its backend considers this phone
  permanently unlocked.
- R8-merged cleanup code in
  `oobconfig-smali/com/google/firebase/encoders/proto/ProtobufEncoder.smali:3774`
  clears the legacy `no_oem_unlock` user restriction. This is code presence,
  not evidence that this cleanup ran on the phone.

Wi-Fi is enabled but disconnected, airplane mode is off, and there is no active
default network. Oobconfig's scheduled network job is waiting for CONNECTIVITY;
its UID is not netpolicy-blocked. No connection was changed or job forced.
Thus the current state has not tested the app's online provisioning response.
Disabling oobconfig could prevent its legitimate authorization update as well
as any carrier-rule update; do not blanket-disable it to fix the transfer reminder.

**Permanence is unproven.** No before/after carrier write was performed in these
rounds, no carrier eSIM was tested, and no reboot/persistence test was run. The
current modem-rule state could reflect previous installer actions or a state
before carrier provisioning. Keep those possibilities separate from official
carrier unlock eligibility.

Public source context:
[carrier-rule semantics](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/telephony/java/android/telephony/CarrierRestrictionRules.java),
[framework OEM service](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/oemlock/OemLockService.java),
[vendor AIDL adapter](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/oemlock/VendorLockAidl.java).
The [public historical Citadel code](https://android.googlesource.com/platform/external/nos/host/android/+/refs/heads/main/hals/oemlock/OemLock.cpp)
uses separate AVB CARRIER/DEVICE locks and an authorization token for carrier
unlock. It is older HIDL/name 01, not an exact implementation match for this
phone's AIDL/name 01.01; do not present it as a complete audit of the installed HAL.

### Public root-to-bootloader research (reviewed 2026-12-04)

No reviewed source demonstrates a reproducible temporary-root → protected OEM
carrier authorization → bootloader unlock on grizzly A7/C2. This is a scoped
research result, not proof that a future vulnerability cannot exist. No scripts
were installed/run and no phone actions were performed during this review.

Candidate checked: **CVE-2025-36907 / A-418774137** is a heap overflow in the
bootloader's `draw_surface_image()`. The [Google-assigned CVE record](https://github.com/CVEProject/cvelistV5/blob/main/cves/2025/36xxx/CVE-2025-36907.json)
describes USB fastboot exploitation **after bootloader unlock**, so its published
path cannot supply our initial unlock. The [September 2025 Pixel bulletin](https://source.android.com/docs/security/bulletin/pixel/2025-09-01)
lists the fix at patch level 2025-09-05. Installed A7 has 2026-06-05 SPL and is
expected to include it; the exact bootloader fix was not independently audited.
No applicable locked-grizzly PoC was found and no device test was attempted.

| Source | Evidence and applicability |
|--------|----------------------------|
| [Pixel 7 GhostLock research, article section 6](https://github.com/1998lixin/Root_panther-BP4A.251205.006/blob/main/ARTICLE.md) | Closest analogue: author reports temporary root on panther BP4A.251205.006 and a persistent device-side HAL flag change, but explicitly did not achieve permanent bootloader unlock because carrier authorization remained blocked. Its unsigned CarrierLock/owner-key suggestions are unfinished hypotheses, not successes. |
| [DirtyPipe Pixel 6 issue #1](https://github.com/polygraphene/DirtyPipe-Android/issues/1#issuecomment-1078930117) | A rooted Verizon Pixel 6 user asked the same question in 2022. Maintainer identified the signature-protected carrier setter; discussion does not demonstrate a root-only unlock. A separate commenter reports normal carrier-authorized Sprint/T-Mobile unlocking, not an exploit. |
| [vakxden Pixel 8a SIM workflow](https://github.com/vakxden/Carrier-Unlock-Pixel8a/blob/main/scripts/unlock_sim.sh) | Clears modem rules, modifies oobconfig package state, cycles airplane mode, reboots and queries rules. No protected OEM carrier-token acquisition or bootloader unlock. Current profiles cover akita CP2A.260805.005 / CP3A.261005.005, not grizzly. |
| [Android-SIM-Unlock](https://github.com/tomgly/Android-SIM-Unlock) and [issue #3](https://github.com/tomgly/Android-SIM-Unlock/issues/3#issuecomment-3308304643) | README explicitly excludes OEM/bootloader unlocking. Pixel 8a Android 16 commenter reports SIM use while OEM toggle remains grey. eSIM support is not guaranteed. |
| [pixel-ksu-root](https://github.com/JingMatrix/pixel-ksu-root) / [Root-My-Pixel](https://github.com/alex193a/Root-My-Pixel) | Temporary runtime root with locked bootloader. Successful root/KernelSU loading is not a carrier-authorization bypass. |
| [capntrips/OemLock](https://github.com/capntrips/OemLock) | Existing HAL-name/carrier/device diagnostic client, not an unlock exploit. |
| [android-preprovision-escape](https://github.com/Majorjayyy1/android-preprovision-escape) | Setup escape / claimed SIM circumvention; author says bootloader stayed locked. Requires both setup flags 0. Pixel 11 Pro Fold entry establishes a setup-escape report, not grizzly OEM unlock. Our setup flags are already 1. |

The [SecTrollz/OEM_Unlock script](https://github.com/SecTrollz/OEM_Unlock/blob/main/oem_unlock.js)
was also inspected: its generated unlock-token function concatenates a timestamp
and `Math.random()` text while changing response flags. That is not a valid
cryptographic carrier authorization by itself; no applicable protected-flag
transition or completed grizzly unlock was verified. A log saying a response was
modified is not bootloader evidence.

One concrete unresolved lead is the public [NOS AVB RPC schema](https://android.googlesource.com/platform/external/nos/host/generic/+/refs/heads/main/nugget/proto/nugget/app/avb/avb.proto):
`CarrierLockRequest` has `locked`/`device_data`, whereas `CarrierUnlockRequest`
uses a version/nonce/signature token. A schema lacking a signature field does not
prove the secure implementation accepts an unlock in production. The public
historical HAL routes unlocking through the token API; the corresponding secure
RPC handler was not found/audited, and the installed AIDL 01.01 may differ.
This is a static-analysis lead, not an executable verified bypass.

Historical success exists on different hardware: [dePixel8 enabled unlocking on
2016 Verizon Pixel/Pixel XL](https://www.droid-life.com/2016/10/28/sunshine-allows-verizon-pixel-bootloader-unlocking/).
Do not extrapolate that old device-specific bypass to the current Citadel AIDL
implementation. Likewise, do not infer a solution from a repo's untested ideas,
an OEM toggle becoming clickable, or a device-side flag changing alone.

For this phone, the supported path still needs accepted carrier authorization
before user/device permission and the normal fastboot unlock flow. An alternative
would need a separately demonstrated flaw in that authorization/bootloader/secure
implementation; kernel root alone is not such a demonstration. Preserve the
current root and backups. The useful remaining research is exact installed
authorization/token validation and backend eligibility, not another blind modem
rule clear or firmware switch. Do not execute speculative Citadel writes.

### Backup acceptance criteria

Private evidence belongs under `/backups/` (gitignored), with an off-phone copy.
Record commands, exit status, installed identity, kernel, slot, partition map,
block sizes, mounts, and each source/host SHA-256. Stream binary output without
PowerShell text conversion; verify byte counts against `blockdev --getsize64`.
Never treat an empty or failed stream as a backup.

Save both slots of boot/init_boot/vendor_boot/dtbo/vbmeta where present, raw
package-restrictions state and oobconfig package/appops/data, plus device-specific
modem configuration/calibration. On this phone `/vendor/etc/fstab.modem_data`
identifies `protect_f`, `protect_s`, `nvdata`, and `nvram`; preserve that fstab and
the actual map rather than assuming Qualcomm partition names. Also preserve
identified persist/manufacturing/security-state partitions as documented by the
collector. Mounted writable partitions are **live, non-atomic copies**: even a
matching hash is not a guarantee of filesystem or cross-partition consistency.
These are investigation backups, not a tested full-device restore or user-data
backup; a factory image cannot replace device-specific state.

### Handoff baseline

App handoff `638d5b8` lives in the sibling Root-My-Pixel repository on
`worktree-pixel11-adbroot-automation`. Its C2 and SIM-readiness assumptions are
superseded by the A7 and eSIM findings above. Its modem restart hypothesis was
not verified on grizzly.

The checkout at 19:12 UTC confirmed the same boot session, A7, and an already
rooted adbd (PID 22202, UID 0, KSU context, feature value 1). The installed
2,497,912-byte library differs from the 317,552-byte branch asset. This verifies
the running setup only. Branch source review also found that the watchdog can
exit on seeing the old adbd process, and a restart can be requested even when
the watchdog was not armed.

Evidence is in `backups/20261204T191245Z-handoff-baseline/`. All 16 manifest
artifacts verified, including the installed APK, library and watchdog backup.
Named getters again reported unrestricted modem rules and OEM carrier/user
false/false, with lock name 01.01. Checkout is FREE. No installer, exploit,
restart or modem change was performed in this round.

### Trace map: OEM-lock control and ADB root

The two trees describe the A7 session captured in
`backups/20261204T191245Z-handoff-baseline/`. **Observed** means measured on
that phone. **Source** means a path identified in the installed APK or public
Android code. The secure firmware and bootloader internals were not traced.

```text
OEM locking
├── Carrier authorization [installed Device Setup APK]
│   └── Provisioning configuration
│       └── DeviceRestrictionsTask passes OEM authorization blob to OemLockManager
│           └── system_server / OemLockService [framework]
│               └── VendorLockAidl → IOemLock/default → Citadel service
│                   └── Carrier permission = false [observed]
├── User authorization [Android Settings / framework]
│   └── Developer options → OEM unlocking
│       └── Framework checks administrator, policy and carrier permission
│           └── Citadel device-side permission = false [observed readback]
├── Framework state [separate checks]
│   ├── User 0 base restriction no_oem_unlock present [observed]
│   ├── Device policy restrictions empty [observed]
│   └── Combined OEM getter can sync the persistent data block [AOSP]
│       └── Diagnostics use the two individual permission getters
├── Bootloader [separate execution stage]
│   ├── Running OS reports flash.locked=1 and verified boot green [observed]
│   └── Normal unlock requires bootloader eligibility and physical confirmation
│       └── Fastboot eligibility was not measured in this session
└── SIM policy [separate service]
    └── ITelephony.getAllowedCarriers() → unrestricted rules [observed]
        └── No active carrier eSIM, so network service and persistence are untested
```

The carrier and user branches converge on the installed Citadel AIDL service,
which reports lock name `01.01`. The AOSP adapter passes carrier authorization
through to the vendor HAL and handles missing or invalid signatures. The
installed APK shows where the blob is submitted. It does not show whether the
backend will authorize this device or how the installed secure firmware validates
that authorization. Neither the Setup Wizard transfer reminder nor Android
root is part of the documented carrier authorization flow.

[AOSP OEM-lock service](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/oemlock/OemLockService.java) ·
[Vendor AIDL adapter](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/oemlock/VendorLockAidl.java) ·
[Android bootloader requirements](https://source.android.com/docs/core/architecture/bootloader/locking_unlocking)

```text
ADB root on the running Android system
├── Workstation → USB ADB → device daemon (adbd)
│   └── Shell child reports UID 0, context u:r:ksu:s0 [observed]
├── Runtime support [observed]
│   ├── KernelSU active, adb_root feature value 1
│   ├── adbd PID 22202, parent PID 1, all four UID fields 0
│   └── libadbroot.so present in adbd environment and mapped in daemon memory
├── Privilege retention [implementation model]
│   └── KernelSU supplies privileged daemon startup
│       └── Loaded library affects adbd's startup privilege checks
│           └── Exact startup sequence was not traced on this boot
└── Handoff app automation [source review only]
    ├── Bundles an ADB-root library and a restart watchdog
    ├── Branch library differs from the installed library by size and SHA-256
    └── Watchdog can mistake the old daemon for a successful restart
        └── Fresh activation and recovery were not tested
```

The daemon UID, mapped library and feature value establish the current runtime
state. They do not establish that the handoff APK created that state. The OEM
permission readings stayed false while ADB was already root, so an ADB shell's
UID is not a measure of bootloader eligibility.

Local evidence: `lock-diagnostics.txt`, `adbd-state.txt`,
`adb-root-feature.txt` and `branch-lib-comparison.txt` in the baseline folder.
The installed APK and HAL trace evidence are in
`backups/20261204T170159Z-sim-investigation/`.

### Resume after reboot

The user rebooted after the last live baseline and reported that Android's
device-to-device eSIM transfer said the carrier prevented the move. The
previous unrestricted rules and OEM permission readings are pre-reboot
evidence. The transfer message alone does not identify a SIM lock or prove
that modem rules changed. Current root, rules, and OEM permissions are unknown.

Wireless ADB pairing failed and the subsequent connection timed out. Resume
over USB or use the current connection endpoint shown on the main Wireless
debugging screen. Verify the target is grizzly and follow the device checkout
rule before reading device state. Record the boot ID, build, SIM/subscription
state, and whether the shell already has root. If the existing diagnostics are
accessible, read the carrier rules and individual OEM permission getters again.
If a getter is unavailable, record that rather than assuming a value.

For a US Mobile line, use the carrier's
[Change Device eSIM flow](https://www.usmobile.com/help/docs/managing-lines/transfer-phone-line).
Keep the old profile until the new line works. If the carrier refuses to issue
or install the profile, capture the error category and have the carrier verify
destination eligibility. Keep pairing details, activation codes, and device
identifiers out of Git. Evidence folders under `backups/` are local only and
must be transferred separately if needed.

### Open work

- Compare saved boot hashes with the A7 OTA payload if byte-level provenance
  is needed; preserve the current build meanwhile.
- The isolated app branch `codex/pixel11-handoff-testing` (commit `d9d0331`)
  passed all 28 debug unit tests and removes the automatic
  carrier write and airplane-mode cycle introduced in the handoff branch.
  Keep this change separate from modem and OEM provisioning. The original
  worktree remains checked out on its original branch.
- When the user chooses to activate a carrier eSIM/connect for provisioning,
  capture the same carrier/OEM getter baseline before and after. No carrier eSIM
  has ever been activated; installing one and sending provisioning requests were
  not performed in this investigation. Online provisioning may change the rules.
- After a usable eSIM exists, test a different carrier with Wi-Fi off, cellular
  data and voice/SMS where supported; a separately authorized reboot is needed
  to establish persistence. Preserve the current root session meanwhile.
- Check bootloader eligibility separately, after root-session tests and an
  authorized reboot. Never flash patched boot images on a locked bootloader.

### Read-only lock diagnostics

The helper invokes the installed `ITelephony` and `IOemLockService` getters by
name, reports the lock implementation name, prints transaction metadata, and
never invokes a setter. It accepts
the no-argument and single-calling-package variants of `getAllowedCarriers`;
other signatures fail explicitly. The OEM user permission is the framework's
device-side permission; both it and carrier permission matter.

Build with a JDK and Android SDK (PowerShell; output is gitignored):

```powershell
$env:JAVA_HOME = 'C:/Program Files/Eclipse Adoptium/jdk-17.0.16.8-hotspot'
New-Item -ItemType Directory -Force build/diagnostics/classes,build/diagnostics/dex
javac --release 8 -Xlint:all -Werror -d build/diagnostics/classes tools/LockDiagnostics.java
& C:/Android/Sdk/build-tools/36.0.0/d8.bat --min-api 26 --lib C:/Android/Sdk/platforms/android-37.0/android.jar --output build/diagnostics/dex build/diagnostics/classes/LockDiagnostics.class
jar cf build/diagnostics/lock-diagnostics.jar -C build/diagnostics/dex classes.dex
```

After acquiring checkout and completing backups, push the JAR to a unique
`/data/local/tmp/` path, then execute as the already-root shell:

```sh
CLASSPATH=/data/local/tmp/lock-diagnostics.jar app_process /system/bin LockDiagnostics
```

Preserve stdout/stderr and exit status in private evidence. Exit 1 means a
query failed or returned null; exit 0 means getters returned, not that either
lock is cleared. The installed proxy supplies Parcel layout and transaction
numbers; raw `service call phone 151/152` is not a substitute for mapping.

Live A7 mapping verified: `setAllowedCarriers(CarrierRestrictionRules)` = 151;
`getAllowedCarriers()` = 152 with **zero arguments**. OEM getters are transactions
3 (carrier) and 5 (user). The helper uses named proxies rather than these numbers.
JDK compilation with all lint warnings treated as errors, D8 conversion, and live
execution all passed; diagnostics exited 0 with both false flags returned. Avoid
adding the combined `isOemUnlockAllowed()` getter: AOSP synchronizes the
persistent-data-block OEM bit inside that call. The individual getters used
here do not invoke that synchronization.

Acquisition lesson: `adb exec-out` can mix remote stderr into binary stdout.
Initial tar warnings corrupted the archive headers; recollecting with `tar -C /`
and relative paths removed the warning, and archive parsing verified the result.
Do not rely on a zero exit code alone for binary archive validation.

References: [ITelephony](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/telephony/java/com/android/internal/telephony/ITelephony.aidl),
[OEM-lock HAL](https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/oemlock/aidl/android/hardware/oemlock/IOemLock.aidl),
[bootloader locking/unlocking](https://source.android.com/docs/core/architecture/bootloader/locking_unlocking).

> ⚠ **DISABLE AUTO-UPDATE IMMEDIATELY.** CVE-2026-43499 was patched in the
> **November 2026** Android security bulletin (patch level 2026-11-05). Any OTA
> from November onward closes the vulnerability. The exploit works ONLY on builds
> with the June–October patch level.
>
> Settings → System → Software updates → Auto-update system → OFF
> Also: Settings → System → Developer options → Automatic system updates → OFF
>
> The exploit payload is kernel-specific. Compare the full installed kernel,
> not just the target directory or build ID. A7 currently matches; compatibility
> with another kernel must be established separately. Rollback protection may
> block older firmware, including an OTA with an earlier build timestamp.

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

Record both the build ID and the full kernel string. The current A7 installation
has the target kernel despite the C2 target-directory name. Other build IDs
require verification; do not infer compatibility from bootloader/baseband alone.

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
> Requires: an actually unlocked bootloader and verified device-specific backups.
> A successful exploit, SIM unlock, or settings/property write is insufficient.
> Do not run `boot-patch --flash` while `ro.boot.flash.locked=1`.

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

SIM restrictions and bootloader permission are separate. Query OEM-lock carrier
and user/device permissions through the helper above. Writing
`oem_unlock_allowed` settings/properties is not proof that either flag changed.
The vendor HAL can require a carrier signature; root does not supply one.

Only after backups, temporary-root tests, and specific reboot authorization:

```sh
adb reboot bootloader
fastboot flashing get_unlock_ability
# 0: stop; persistent boot-image patching remains blocked.
# 1: eligible for the normal unlock flow, but still locked until unlocked.
```

`fastboot flashing unlock` erases device data and requires separate authorization.

---

## Quickstart (fastest path to root from a clean phone)

1. Enable USB debugging, connect USB
2. Install Shizuku, start it via `adb shell sh /storage/.../start.sh`
3. Install Root My Pixel + ReSukiSU Manager APKs
4. Connect Wi-Fi (required for KASLR bypass)
5. Open Root My Pixel, grant Shizuku, tap Install
6. Wait 30-120s for `[+] KernelSU LKM verified`
7. `adb root` → "adbd is already running as root" (automated — the app bundles
   `libadbroot.so` and sets up adb_root automatically after KernelSU loads)
8. The local app source automatically writes carrier rules; the old guide's
   airplane-cycle claim was not found there. Do not rerun it for diagnosis.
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
| SIM unlock | Permanence/service unproven | Rules unrestricted; no carrier eSIM activated, NOT_READY expected |
| Persistent root | Requires BL unlock | `ksud boot-patch --flash` after bootloader unlock |
| OEM/bootloader unlock | **Blocked** | Named getters return carrier=false and user=false |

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

### Option B — Carrier-rule investigation (requires temporary root)

The earlier guide copied Pixel 8a `service call phone 151/152` commands and
claimed airplane mode ensured persistence. Those claims are not established on
this grizzly installation. These numbers are Binder transaction IDs, not universal
RIL commands. Do not replay them until the installed signatures and argument
layout are verified; use the named read-only helper above for the baseline.

Historical observation: a previous write returned `Parcel(00000000 00000000)`.
That response alone does not establish that the intended method was called,
that restrictions cleared, that the SIM registered, or that state persisted.
A missing airplane cycle is a hypothesis to test, not a confirmed cause of
`NOT_READY`. Local installer source performs the write automatically; its claimed
airplane cycle was not found. Rerunning root changes modem state until separated.

Do not edit `package-restrictions.xml` or disable oobconfig before saving its
original binary file, package data, PackageManager state and appops. On the live
A7 baseline, `pm list packages -d` returned no oobconfig entry (not disabled),
and its WAKE_LOCK appop was allow.

Read-only package checks:

```sh
adb shell pm list packages -d --user 0 com.google.android.apps.work.oobconfig
adb shell pm list packages -e --user 0 com.google.android.apps.work.oobconfig
adb shell dumpsys package com.google.android.apps.work.oobconfig
adb shell cmd appops get com.google.android.apps.work.oobconfig
```

A plain `pm list packages` does not distinguish enabled from disabled packages.
An empty disabled-only query does not mean the package is absent; compare the
enabled query and package dump.

After backups, mapping, and an explicit controlled change, record carrier rules
before/after, then after an airplane cycle. Test a different-carrier SIM with
Wi-Fi off, voice/SMS and cellular data. Persistence remains unproven until a
separately authorized reboot and repeat test. Query OEM-lock permissions
independently; successful SIM registration does not establish unlock eligibility.

External hypothesis source: https://github.com/vakxden/Carrier-Unlock-Pixel8a
Its reported results on another model are not grizzly verification.

### Option C — Wait for US Mobile carrier unlock

US Mobile Black Friday unlock policy (from Reddit r/USMobile, inconsistent support answers):
- **Activate within 15 days of purchase → unlock after 60 days of service**
- Activate after 15 days → locked for 12 months from purchase date
- No confirmed early-unlock exception exists

**If you bought on Nov 27 and activated promptly, carrier unlock arrives ~late January 2027.**

### Next decision

Preserve the current firmware and verified device-specific backups. Investigate
SIM readiness and separate the app's automatic write before choosing another
modem experiment. Carrier support remains a separate unlock route; the
historical policy/timing above has not been reverified for this device/account.
