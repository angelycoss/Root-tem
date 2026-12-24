#!/system/bin/sh
# kick.sh MAC [segundos]: desconecta al aparato del hotspot (si el telefono lo permite)
# y, si segundos > 0, lo mantiene bloqueado ese tiempo.
D=/data/adb/roottem
M=$(echo "$1" | tr 'A-Z' 'a-z')
SEC=${2:-0}
mkdir -p "$D"
IFN=swlan0
[ -f "$D/settings.conf" ] && . "$D/settings.conf" && IFN="$IF"
if [ "$SEC" -gt 0 ]; then
  grep -v "^$M " "$D/kick.db" > "$D/kick.tmp" 2>/dev/null
  echo "$M $(( $(date +%s) + SEC ))" >> "$D/kick.tmp"
  mv -f "$D/kick.tmp" "$D/kick.db"
fi
METHOD=none
for HC in /vendor/bin/hostapd_cli /system/bin/hostapd_cli /vendor/bin/hw/hostapd_cli /system/xbin/hostapd_cli hostapd_cli; do
  case "$HC" in /*) [ -x "$HC" ] || continue;; *) command -v hostapd_cli >/dev/null 2>&1 || continue;; esac
  for CD in /data/vendor/wifi/hostapd/ctrl /data/misc/wifi/hostapd /data/vendor/wifi/hostapd /data/misc/wifi/sockets /data/vendor/wifi/hostapd/ctrl_"$IFN"; do
    [ -d "$CD" ] || continue
    R=$("$HC" -i "$IFN" -p "$CD" deauthenticate "$M" 2>&1)
    case "$R" in *OK*) METHOD=hostapd_cli;; esac
    "$HC" -i "$IFN" -p "$CD" disassociate "$M" >/dev/null 2>&1
    [ "$METHOD" = none ] || break 2
  done
done
if [ "$METHOD" = none ] && command -v iw >/dev/null 2>&1; then
  iw dev "$IFN" station del "$M" >/dev/null 2>&1 && METHOD=iw
fi
ip neigh del dev "$IFN" lladdr "$M" >/dev/null 2>&1
echo "METHOD=$METHOD"
echo OK
