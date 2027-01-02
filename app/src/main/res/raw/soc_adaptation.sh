#!/system/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Fixed diagnostic list. No caller paths, properties dump, task list, logs,
# configuration files, user data or uploads. Output is saved by MediaStore.
[ "$(id -u)" = 0 ] || exit 77
export PATH=/system/bin:/system/xbin:/vendor/bin
export LC_ALL=C
exec 2>/dev/null
printf '#SOCPKG 2\n'
for key in ro.product.brand ro.product.model ro.soc.model ro.board.platform ro.build.version.release ro.build.version.sdk; do
    printf '%s=' "$key"; getprop "$key" | tr -cd 'A-Za-z0-9 _.,+/-' | head -c 96; echo
done
printf 'kernel='; uname -r | cut -d- -f1 | tr -cd '0-9.' | head -c 32; echo
# Do not trust a length reported by sysfs/procfs. Only bounded reads of
# known telemetry. No command data, addresses or unrelated debug sections.
node(){
    local f=$1 kind=$2
    printf '\n[%s]\n' "$f"
    [ -e "$f" ] || { echo missing; return; }
    [ -f "$f" ] && [ -r "$f" ] || { echo unreadable; return; }
    case "$kind" in
      status) head -c 32768 "$f" | awk '/^\[(GPU +OPP|STACK +OPP|GPU +Segment|STACK +Segment|PPM +Ceiling|PPM +Floor|Power +State|MFGSYS +Config)\]/ && /Index:|WorkingOPPNum:|PowerCount:|DualBuck:/ {print substr($0,1,200); n++} END{if(!n)print "no-matching-row"}' ;;
      opp) head -c 32768 "$f" | awk '/^[ \t]*\[[ 0-9]+\].*freq[ \t]*[:=]/ {split($0,a,",");print substr(a[1],1,90); n++;if(n>=128)exit} END{if(!n)print "no-matching-row"}' ;;
      limit) head -c 16384 "$f" | awk 'NF && $0 ~ /^[A-Za-z0-9[:space:]_:.,=\[\]()+\/-]+$/ {print substr($0,1,200); n++;if(n>=80)exit} END{if(!n)print "no-matching-row"}' ;;
      *) head -c 4096 "$f" | awk 'NF && $0 ~ /^[0-9[:space:],+-]+$/ {print;n++} END{if(!n)print "empty-or-unrecognized"}' ;;
    esac
}
printf '\n=== GPU ===\n'
node /proc/gpufreqv2/gpufreq_status status
node /proc/gpufreqv2/limit_table limit
for f in /proc/gpufreqv2/stack_working_opp_table /proc/gpufreqv2/gpu_working_opp_table /proc/gpufreqv2/gpufreq_opp_dump /proc/gpufreq/gpufreq_opp_dump;do node "$f" opp;done
for f in /sys/kernel/ged/hal/current_freqency /sys/kernel/ged/hal/custom_upbound_gpu_freq /sys/module/ged/parameters/gpu_cust_upbound_freq /sys/kernel/gpu/gpu_max_clock /sys/class/kgsl/kgsl-3d0/{gpuclk,gpu_cur_freq,gpu_available_frequencies,max_gpuclk,max_pwrlevel};do node "$f" num;done
for f in /sys/class/kgsl/kgsl-3d0/{min_pwrlevel,default_pwrlevel,num_pwrlevels,min_clock_mhz,thermal_pwrlevel,gmu/dcvs/aggregated_max_gpuclk} /sys/module/ged/parameters/gpu_bottom_freq /sys/kernel/ged/hal/total_gpu_freq_level_count;do node "$f" num;done
printf '\n[/sys/kernel/ged/hal/custom_boost_gpu_freq]\n'
head -c 128 /sys/kernel/ged/hal/custom_boost_gpu_freq | awk 'NR==1 && /^[0-9]+$/ {print;seen=1} END{if(!seen)print "unavailable"}'
count=0
for d in /sys/class/devfreq/* /sys/class/kgsl/kgsl-3d0/devfreq /sys/class/misc/mali0/device/devfreq; do
    [ -d "$d" ] || continue
    case "${d##*/}" in *[!A-Za-z0-9,._-]*|*busmon*|*bwmon*|*memlat*) continue ;; *gpu*|*kgsl*|*mali*|*3d0*|*immortalis*|devfreq) ;; *) continue ;; esac
    count=$((count+1)); [ "$count" -le 8 ] || break
    for n in available_frequencies cur_freq max_freq min_freq;do node "$d/$n" num;done
done
printf '\n=== CPU ===\n'
for n in present online; do node /sys/devices/system/cpu/"$n" num;done
for d in /sys/devices/system/cpu/cpufreq/policy[0-9] /sys/devices/system/cpu/cpufreq/policy1[0-5];do
    [ -d "$d" ] || continue
    for n in related_cpus cpuinfo_min_freq scaling_min_freq scaling_cur_freq cpuinfo_max_freq scaling_max_freq scaling_available_frequencies;do node "$d/$n" num;done
done
for d in /sys/devices/system/cpu/cpu[0-9] /sys/devices/system/cpu/cpu1[0-5];do [ ! -d "$d" ] || node "$d/cpu_capacity" num;done
printf '\n#END SOCPKG 2\n'
