#!/system/bin/sh
# $1 = carpeta de la app con settings.conf, devices.conf, domains.conf y hotspot-filter.sh
S="$1"
D=/data/adb/roottem
SD=/data/adb/service.d
sh -n "$S/hotspot-filter.sh" || { echo "ERROR: sintaxis invalida"; exit 2; }
mkdir -p "$D" "$SD"
OLDIF=swlan0
[ -f "$D/settings.conf" ] && . "$D/settings.conf" && OLDIF="$IF"
pkill -f 'hotspot-[f]ilter'
pkill -f 'roottem.Daemo[n]'
for T in iptables ip6tables; do
  while $T -D FORWARD -i "$OLDIF" -j HSFILTER 2>/dev/null; do :; done
done
for f in settings.conf devices.conf domains.conf devdom.conf allow.conf allowrate.conf bypass.conf slow.conf slowd.conf sniblock.conf wifinets.conf lockdown.conf sigcycle.conf smartover.conf; do
  cp "$S/$f" "$D/$f" || { echo "ERROR: no se pudo copiar $f"; exit 1; }
done
touch "$D/usage.db"
cp "$S/kick.sh" "$D/kick.sh" && chmod 755 "$D/kick.sh"
cp "$S/hotspot-filter.sh" "$SD/hotspot-filter.sh" || { echo "ERROR: no se pudo instalar"; exit 1; }
chmod 755 "$SD/hotspot-filter.sh"
sh "$SD/hotspot-filter.sh" now
sleep 4
echo OK
