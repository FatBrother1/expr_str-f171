#!/system/bin/sh
# expr_str hist 全链 f171（全程 Enforcing=1，不写 selinux_state/enforce）。
# 必须在 shell 域（uid 2000, u:r:shell:s0）运行，例如 Shizuku rish：
#   rish -c 'sh /storage/emulated/0/cccodroid/expr-f171/run_enf_cold.sh'
set -u
S=${EXPRF171_DIR:-/storage/emulated/0/cccodroid/expr-f171}
D=${EXPRF171_TMP:-/data/local/tmp/exprf171}
OUT=$D/out
mkdir -p "$D/bundle" "$OUT"
cp "$S/expr_opt" "$D/expr_opt" && chmod 755 "$D/expr_opt"
for f in manager.ko syms.txt kopatch meta ksuhook.ko ksud; do
    cp "$S/bundle/$f" "$D/bundle/$f" || { echo "missing bundle/$f"; exit 1; }
done
chmod 755 "$D/bundle/kopatch" "$D/bundle/ksud"
chmod 644 "$D/bundle/manager.ko" "$D/bundle/syms.txt" "$D/bundle/meta" "$D/bundle/ksuhook.ko"
rm -f "$OUT/.launched" "$OUT/.launch_comp" "$OUT/fd.out" "$OUT/fd.rc" \
      "$OUT/engine.log" "$OUT/ksu-install.log" "$OUT/ksu-features.log"
"$D/expr_opt" --enfroute --bundle "$D/bundle" --out "$OUT" --xko-params allow_shell=1 > "$OUT/engine.log" 2>&1
rc=$?
echo "engine rc=$rc"
grep -E "slide=|stage0:|stage1:|cred=|r1_|r2_|enf |init_module|post-load|ksuhook|ksud|launcher|has_kernelsu|enforce=|cleanup: trigger|cleanup: enable|total " "$OUT/engine.log" | tail -80
i=0
while [ ! -f "$OUT/.launched" ] && [ $i -lt 400 ]; do sleep 0.005; i=$((i+1)); done
if [ -f "$OUT/fd.out" ]; then
    echo "kfd: $(cat "$OUT/fd.out") rc=$(cat "$OUT/fd.rc" 2>/dev/null)"
else
    echo "kfd: no fd.out"
fi
if [ -f "$OUT/.launched" ]; then
    echo "launched: $(cat "$OUT/.launched")"
fi
# wait for async ksud install/features children, then verify su under Enforcing
ok=0; i=0; sout=""
while [ $i -lt 60 ]; do
    sout=$(timeout 3 /system/bin/su -c 'id; cat /sys/fs/selinux/enforce' 2>&1)
    case "$sout" in
        *"uid=0"*) ok=1; break;;
    esac
    sleep 0.05; i=$((i+1))
done
if [ $ok = 1 ]; then
    echo "SU_CHECK OK: $(printf '%s' "$sout" | tr '\n' ' ')"
else
    echo "SU_CHECK FAILED: $(printf '%s' "$sout" | tr '\n' ' ')"
fi
echo "modules: $(grep -E '^(kernelsu|ksuhook) ' /proc/modules 2>/dev/null | tr '\n' ' ')"
exit $rc
