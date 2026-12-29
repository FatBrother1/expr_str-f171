# ExprStr f171 APK

**Real-device result (2026-12-30)**: clean boot + Shizuku shell — **root in 0.6 s**, `context=u:r:ksu:s0`,
`ksuhook` and `kernelsu` modules live, script exit 0. Screenshot: `../docs/real-device-0.6s.jpg`.

Pixel-style (KLDA) Android app that runs the adapted **expr_str tracefs histogram overflow** chain on
HONOR Magic7 Pro PTP-AN70 (`6.6.118-android15-8-gf17133276a57-abogki518694926-4k`) and loads
KernelSU v3.3.2 official332 bundle (`manager.ko` + `ksuhook.ko` + `ksud`) under SELinux Enforcing.

## Build

```sh
# Linux, Android SDK 36 (platforms/android-36, build-tools/36.0.0), JDK 17+
./build.sh          # -> dist/ExprStr-f171-v1.0.apk
```

Raw javac/d8/aapt2/apksigner pipeline (no Gradle). Shizuku client libraries (`api/provider/aidl/shared`
13.1.5, `annotation` 1.3.0) are bundled in `libs/` and dexed into the APK.

## How it works

1. **Shizuku shell domain**: app declares `rikka.shizuku.ShizukuProvider` and requests
   `moe.shizuku.manager.permission.API_V23`; after authorization it spawns a shell-domain process via
   `Shizuku.newProcess` reflection (uid 2000, `u:r:shell:s0`).
2. **Assets**: `assets/route/expr_opt` (63,624 B, adapted engine) and `assets/route/bundle/`
   (`manager.ko`, `syms.txt`, `kopatch`, `meta`, `ksuhook.ko`, `ksud`, official332) are extracted to
   the app's external files dir and copied by the shell script to `/data/local/tmp/exprf171`.
3. **Chain**: `expr_opt --enfroute --bundle ... --out ... --xko-params allow_shell=1` performs the two
   overflow rounds (cred + AVC flip), `init_module` of the kopatch-patched `manager.ko`, ksuhook load,
   `ksud install` + feature setup, launcher spawn.
4. **Verify**: shell script waits for `.launched`, polls `/system/bin/su -c 'id; cat /sys/fs/selinux/enforce'`
   for `uid=0`, prints module list. Success requires exit 0 and `SU_CHECK OK`.

## Requirements / caveats

- **Clean boot**: the chain must start from the shell domain on a boot where KernelSU has not yet been
  loaded (script aborts with exit 9 if `/sys/module/kernelsu` exists). After success the device is rooted
  for the current boot only; reboot restores stock state.
- **Shizuku** (`moe.shizuku.privileged.api`) must be running (wireless debugging / ADB) and the app
  granted permission. Without it the app only reports `Shizuku 未连接`.
- Only for the f171 kernel above; device must be your own with backups. KernelSU manager
  (`me.weishu.kernelsu`) is not bundled in this APK — install your own copy to manage modules/su.
- UI: dark/light KLDA-style pixel theme, Ark Pixel font (OFL), live temperature/memory cards, route &
  manager pickers, environment check, run log with copy/expand, success dialog with elapsed time and
  "打开管理器".

## Deliverable

- `out/ExprStr-f171-v1.0.apk` / `/sdcard/cccodroid/ExprStr-f171-v1.0.apk`
- 5,219,574 bytes, sha256 `90fca2dfd261ec061990e189c4e5ff3fe4f5028b016484ddc5bb11742eca6dae`
- Signed with `tools/keystore.jks` (alias `dwroot`, v3 scheme); package `com.fatbrother1.exprstr`,
  versionCode 1, versionName 1.0, minSdk 31 targetSdk 36.
