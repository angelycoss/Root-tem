#!/system/bin/sh
# $1 = interfaz del hotspot, $2 = interfaz de la VPN
IF="$1"; VIF="$2"
D=/data/adb/roottem
echo ROOT=$(id -u)
ip link show "$IF" >/dev/null 2>&1 && echo HS=1 || echo HS=0
iptables -C FORWARD -i "$IF" -j HSFILTER 2>/dev/null && echo F=1 || echo F=0
iptables -C FORWARD -j HSRATE 2>/dev/null && echo R=1 || echo R=0
iptables -S HSRATE 2>/dev/null | grep -q hashlimit && echo L=1 || echo L=0
[ -f /data/adb/service.d/hotspot-filter.sh ] && echo P=1 || echo P=0
ip6tables -S FORWARD >/dev/null 2>&1 && echo V6=1 || echo V6=0
pgrep -f 'hotspot-[f]ilter' >/dev/null 2>&1 && echo SVC=1 || echo SVC=0
pgrep -f 'AdGuardHom[e]' >/dev/null 2>&1 && echo AGH=1 || echo AGH=0
ip link show "$VIF" >/dev/null 2>&1 && echo VUP=1 || echo VUP=0
ip rule show 2>/dev/null | grep -q "^5000:" && echo VRT=1 || echo VRT=0
iptables -N HSTEST2 2>/dev/null; iptables -F HSTEST2
iptables -A HSTEST2 -m string --algo bm --hex-string '|00|' -j DROP 2>/dev/null && echo STR=1 || echo STR=0
iptables -F HSTEST2; iptables -X HSTEST2 2>/dev/null
iptables -S HSDNS 2>/dev/null | grep -c string | sed 's/^/DNSR=/'
B=$(cat "$D/daemon.beat" 2>/dev/null)
[ -n "$B" ] && [ $(( $(date +%s) - B )) -lt 30 ] && echo DAEMON=1 || echo DAEMON=0
