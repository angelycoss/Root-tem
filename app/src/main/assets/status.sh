#!/system/bin/sh
# $1 = interfaz del hotspot
IF="$1"
echo ROOT=$(id -u)
ip link show $IF >/dev/null 2>&1 && echo HS=1 || echo HS=0
iptables -C FORWARD -i $IF -j HSFILTER 2>/dev/null && echo F=1 || echo F=0
iptables -C FORWARD -j HSRATE 2>/dev/null && echo R=1 || echo R=0
iptables -S HSRATE 2>/dev/null | grep -q hashlimit && echo L=1 || echo L=0
[ -f /data/adb/service.d/hotspot-filter.sh ] && echo P=1 || echo P=0
ip6tables -S FORWARD >/dev/null 2>&1 && echo V6=1 || echo V6=0
