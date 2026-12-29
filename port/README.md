# expr_str hist-overflow — f171 移植（HONOR PTP-AN70 / 6.6.118-gf171）

基于 [AOKAOKA/expr_str-hist-overflow](https://github.com/AOKAOKA/expr_str-hist-overflow) 与
`ports/honor-magic7-pro-6.6.139-g160`，移植到本机 f171：
`6.6.118-android15-8-gf17133276a57-abogki518694926-4k`（arm64, 4K 页, Android 16）。

- 漏洞：tracefs histogram `expr_str()` / `expr_field_str()` 无界字符串溢出（无 CVE；上游修于 6.6.163）。
- 起点：shell 域（uid 2000, `u:r:shell:s0`，Shizuku rish / adb shell）。
- 全程 SELinux Enforcing=1，不提权切换 enforcing 状态；不改分区，不持久化，重启恢复。
- 收尾加载官方 KernelSU v3.3.2（official332 bundle：`manager.ko` + `ksuhook.ko` + `ksud`）。

> **真机实测通过（2026-12-30）**：干净重启后由 Shizuku shell 域运行，全程 Selinux Enforcing，
> **0.6 秒** 完成：`SU_CHECK OK: uid=0(root) gid=0(root) groups=0(root) context=u:r:ksu:s0`，
> `ksuhook` / `kernelsu` 均 Live，脚本退出码 0。截图见 `../docs/real-device-0.6s.jpg`。

## f171 常量（由 `f171-99235/vmlinux-f171.elf` 符号+反汇编推导并实测）

| 常量 | 静态调用点 | low21 |
|---|---|---|
| `CS_CRED` | `prepare_creds+0x20` (`0xffffffc0802536a0`) | `0x0536a0` |
| `CS_INOTIFY` | `fsnotify_alloc_group` kmalloc_trace(216) ret `0xffffffc08079a024` | `0x19a024` |
| `CS_TIMERFD` | `__arm64_sys_timerfd_create` kmalloc_trace(224) ret `0xffffffc08047b888` | `0x07b888` |
| `CS_AVC_NEW` | `avc_compute_av` kmem_cache_alloc(72) ret `0xffffffc080089974` | `0x089974` |
| `CS_AVC_UPD` | `avc_denied` kmem_cache_alloc(72) ret `0xffffffc080089fa4` | `0x089fa4` |
| `CS_RBALLOC` | `rb_alloc` `__kmalloc_node`(248) ret `0xffffffc0809e21dc` | `0x1e21dc` |

`PREPARE_CREDS_CS_STATIC = 0xffffffc0802536a0`（KASLR 锚点；实测 slide=`0x149da00000`，2MB 对齐）。

结构校验（f171 BTF）：`perf_buffer`(240, nr_pages@0x18, data_pages@0xF0)、`cred`(184, 偏移同上游)、
`avc_node`(72, ae@0/avd@12)、`task_security_struct`(24)、`fsnotify_group`(216) 均与 6.6.139 port 一致。

## 已在本机完成的验证（当前 boot，root 演练）

- `--slide`：CS_CRED 命中、cred/tsec 泄露、slide 计算正确、cleanup 干净。
- `--probe`：perf_event_open(mask 0x7fff/0x1) 正常。
- `--groomtest`：timerfd burner + inotify 三元组（kmalloc-256）命中。
- `--rbcheck`：perf mmap 分配 req=248 low=0x1e21dc 命中 CS_RBALLOC。
- `--avccheck`：init_module(tiny) 触发 72B avc_node 分配 low=0x89974 命中 CS_AVC_NEW。
- 完整 `--enfroute`（root 域演练，module 已加载走 EEXIST）：Round1 cred 写成功（uid=2/euid=2）、
  Round2 成功、kopatch 387,983 B、init_module 返回 EEXIST、cleanup 干净、Enforcing=1，引擎内部 37 ms。

## 真机全链路（干净 boot + Shizuku shell）

```sh
# 重启后启动 Shizuku，然后在 shell 域（uid 2000）执行：
rish -c 'sh /storage/emulated/0/cccodroid/expr-f171/run_enf_cold.sh'
```

脚本把 `expr_opt` 和 `bundle/`（official332：manager.ko / syms.txt / kopatch / meta / ksuhook.ko / ksud）
拷到 `/data/local/tmp/exprf171`，以 `--enfroute` 运行引擎；引擎把 kernel 配置成 ksu 域、加载 ksuhook、
启动 manager 并异步执行 `ksud install` + features；脚本随后验证 `[ksu_driver]` fd 与 `/system/bin/su`。

主程序：`src/expr_opt.c`（基于 port 引擎，新增 f171 常量、bundle meta 读取、official332 包名/组件、
ksuhook 加载、ksud install/features 子进程及诊断模式）。
