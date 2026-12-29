# expr_str-f171 — HONOR Magic7 Pro (PTP-AN70 / f171) 临时 root 移植

把 [AOKAOKA/expr_str-hist-overflow](https://github.com/AOKAOKA/expr_str-hist-overflow) 的 tracefs histogram
`expr_str()` 溢出漏洞移植到 **HONOR Magic7 Pro PTP-AN70** /
`6.6.118-android15-8-gf17133276a57-abogki518694926-4k`，并提供**像素风安卓 App**（内置引擎与 KernelSU
official332 bundle，经 Shizuku shell 域一键运行）。

> **真机实测通过（2026-12-30）**：干净重启 + Shizuku 授权，点击「一键提权」**0.6 秒**完成，
> 日志 `SU_CHECK OK: uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0`，
> `ksuhook` / `kernelsu` 模块 Live，脚本退出码 0。全程 SELinux Enforcing、不写分区、重启恢复。
> 证据截图：`docs/real-device-0.6s.jpg`（另见 `docs/ui-dark.png`、`docs/ui-light.png`）。

> 漏洞无 CVE（上游修于 6.6.163）。仅适配上述 f171 内核，设备须为本人所有并已备份。

## 目录

| 路径 | 内容 |
|---|---|
| `apk/` | Android 工程（`com.fatbrother1.exprstr`，PixelUI 像素风界面 + Shizuku API 13.1.5），`build.sh` 无 Gradle 构建；Release 提供成品 APK |
| `port/src/expr_opt.c` | 适配 f171 的漏洞引擎源码（基于 6.6.139 port，新增 f171 常量、official332 bundle、ksuhook/ksud/launcher） |
| `port/expr_opt` | 预编译引擎（63,624 B，aarch64） |
| `port/bundle/` | KernelSU v3.3.2 official332 bundle：`manager.ko` `syms.txt` `kopatch` `meta` `ksuhook.ko` `ksud` |
| `port/scripts/run_enf_cold.sh` | 纯 shell 运行脚本（无 APK 时可用：`rish -c 'sh .../run_enf_cold.sh'`） |
| `docs/` | 真机成功截图 + 深/浅主题界面截图 |

## 快速开始

### 方式 A：APK（推荐）

1. 下载 Release 中的 `ExprStr-f171-v1.0.apk`（5,219,574 B，sha256
   `90fca2dfd261ec061990e189c4e5ff3fe4f5028b016484ddc5bb11742eca6dae`）。
2. 设备已安装并启动 **Shizuku**（无线调试 / ADB），先**重启一次手机**（保证干净 boot，未加载过 KernelSU）。
3. 安装并打开 App → 点「一键提权」→ 首次弹出 Shizuku 授权，允许。
4. 成功后弹窗显示路线与耗时，可点「打开管理器」打开 KernelSU（`me.weishu.kernelsu`）。
5. 验证：`/system/bin/su -c 'id; cat /sys/fs/selinux/enforce'` 应返回 `uid=0(root)` 与 `1`。

App 流程：提取内置资产到外部私有目录 → 通过 `Shizuku.newProcess`（shell 域 uid 2000）执行脚本 →
复制到 `/data/local/tmp/exprf171` → 运行 `expr_opt --enfroute --bundle ... --out ... --xko-params allow_shell=1` →
轮询 `/system/bin/su` 验证 → 打印模块列表。当前 boot 已加载过 KernelSU 时脚本以退出码 9 停止并提示重启。

### 方式 B：shell 脚本

```sh
# 干净 boot + Shizuku shell 域
rish -c 'sh /storage/emulated/0/cccodroid/expr-f171/run_enf_cold.sh'
```

## 原理简述

- tracefs histogram `expr_str()`/`expr_field_str()` 对变量名无界 `strcat` 到 256B kmalloc；
  278 字节变量名溢出 26 字节到相邻 kmalloc-256 的 `perf_buffer`（refcount 置 `0x01010101`、`nr_pages=51`）。
- Round1：`PERF_SAMPLE_REGS_USER` 采样经 `data_pages[2]` 写相邻对象，覆盖 `cred`（uid/euid=2、fsuid=0、caps 全开、security=tsec）。
- Round2：写 `avc_node` 翻转 (shell,shell,CAPABILITY bit16) 与 (shell,shell,SYSTEM module_load bit5) 的 allowed 位，
  在 Enforcing 下允许 `init_module` 加载 kopatch 修补后的 `manager.ko`。
- KernelSU late-load 将任务切入 `u:r:ksu:s0`，随后加载 `ksuhook.ko`、`ksud install` + features、拉起管理器。
- 引擎读取 bundle `meta`（PKG/FLAVOR/ksuhook/ksud 等），按 f171 运行 `kopatch --no-honor-abi --no-verify --no-track --flavor kernelsu`
  生成 387,983 B 修补 KO（`PATCHED=242 MISSING=0 FALLBACK=0`）。

## f171 常量（vmlinux 符号+反汇编推导，BTF 结构与真机校验）

| 常量 | 调用点 | 静态地址 | low21 |
|---|---|---|---|
| `CS_CRED` | `prepare_creds+0x20` | `0xffffffc0802536a0` | `0x0536a0` |
| `CS_INOTIFY` | `fsnotify_alloc_group` kmalloc_trace(216) ret | `0xffffffc08079a024` | `0x19a024` |
| `CS_TIMERFD` | `__arm64_sys_timerfd_create` kmalloc_trace(224) ret | `0xffffffc08047b888` | `0x07b888` |
| `CS_AVC_NEW` | `avc_compute_av` kmem_cache_alloc(72) ret | `0xffffffc080089974` | `0x089974` |
| `CS_AVC_UPD` | `avc_denied` kmem_cache_alloc(72) ret | `0xffffffc080089fa4` | `0x089fa4` |
| `CS_RBALLOC` | `rb_alloc` `__kmalloc_node`(248) ret | `0xffffffc0809e21dc` | `0x1e21dc` |

`PREPARE_CREDS_CS_STATIC = 0xffffffc0802536a0` 为 KASLR 锚点（实测 slide=`0x149da00000`，2MB 对齐）。
BTF：`perf_buffer` 240B（nr_pages@0x18, data_pages@0xF0）、`cred` 184B、`avc_node` 72B（ae@0/avd@12）、
`task_security_struct` 24B、`fsnotify_group` 216B，与 6.6.139 port 一致。

## 已完成的验证

- 本机 root 演练（安全模式）：`--slide`（CS_CRED 命中、slide 正确）、`--probe`（perf_event_open）、
  `--groomtest`（timerfree/inotify 三元组）、`--rbcheck`（CS_RBALLOC 命中）、`--avccheck`（CS_AVC_NEW 命中）、
  完整 `--enfroute`（Round1/Round2、kopatch 387,983 B、cleanup 干净、Enforcing=1）。
- 真机干净 boot + Shizuku shell：**0.6 秒跑通**，`u:r:ksu:s0`，`su -c id` uid=0，`ksuhook`/`kernelsu` 模块 Live。
- APK 界面冒烟：安装冷启动、深/浅主题、环境检查、Shizuku 未连接提示、成功弹窗（路线/耗时/打开管理器）。

## 构建 APK

Linux + Android SDK 36（`platforms/android-36`、`build-tools/36.0.0`）+ JDK 17+，在 `apk/` 下执行：

```sh
./build.sh    # javac -> d8 -> aapt2 -> zipalign -> apksigner；输出 dist/ExprStr-f171-v1.0.apk
```

## 资产哈希

| 文件 | 大小 | sha256 |
|---|---|---|
| `ExprStr-f171-v1.0.apk` (Release) | 5,219,574 | `90fca2dfd261ec061990e189c4e5ff3fe4f5028b016484ddc5bb11742eca6dae` |
| `port/expr_opt` | 63,624 | `bf873f72fe793a098a7c16ecee9e0c75c843b827bd6339184e951c17a06ebca2` |
| `bundle/manager.ko` | 387,560 | `37f33047c4574ecf376757897a1abc043bc1525344c259b5b865d37c7e2accb3` |
| `bundle/kopatch` | 585,752 | `9a104e400b53f5767ffc360ccc8604b2a34d5316e1257384543e634316291f5e` |
| `bundle/ksud` | 5,427,408 | `08f891d2a58e530458d9ee0554734a351449a9b9b5929fe30287fc728b133bc4` |
| `bundle/ksuhook.ko` | 205,548 | `39ebf1a9ef1adbe16d74f04068095aeac73553d4cb9792b6da1dcad8e57da4b8` |
| `bundle/syms.txt` | 1,578,656 | `f9ba11b405f9d1ebafa1058394b533191274d4715fe65b2a63ccf3ed0450320c` |

## 风险与前提

- 仅适配 HONOR Magic7 Pro PTP-AN70 f171（`6.6.118-android15-8-gf17133276a57-abogki518694926-4k`），其他内核/机型不适用。
- 需要 Shizuku 服务运行并授权（shell 域 uid 2000）；需要**干净 boot**（本 boot 未加载过 KernelSU）。
- 不写分区、不持久化，重启恢复；成功当前 boot 为 KernelSU 越狱模式，KernelSU 管理器 APK 需自行安装。
- 本仓库仅供安全研究与本人设备使用；使用前请备份并自行承担风险。

## 致谢与许可

- 漏洞与原始引擎：[AOKAOKA/expr_str-hist-overflow](https://github.com/AOKAOKA/expr_str-hist-overflow)（MIT，见 `LICENSE-UPSTREAM`）。
- 6.6.139 端口参考（MIT，见 `LICENSE`）；本仓库为其 f171 移植与 APK 封装。
- KernelSU（GPL-2.0）official332 bundle 资产、Shizuku API（Apache-2.0）、Ark Pixel 字体（OFL-1.1）。
