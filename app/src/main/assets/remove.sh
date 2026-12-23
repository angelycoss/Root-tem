#!/system/bin/sh
# $1 = interfaz del hotspot
IF="$1"
pkill -f 'hotspot-[f]ilter'
rm -f /data/adb/service.d/hotspot-filter.sh
for T in iptables ip6tables; do
  while $T -D FORWARD -i $IF -j HSFILTER 2>/dev/null; do :; done
  while $T -D FORWARD -j HSRATE 2>/dev/null; do :; done
  $T -F HSFILTER 2>/dev/null; $T -X HSFILTER 2>/dev/null
  $T -F HSRATE 2>/dev/null; $T -X HSRATE 2>/dev/null
done
echo OK
