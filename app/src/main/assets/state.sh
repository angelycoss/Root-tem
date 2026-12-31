#!/system/bin/sh
D=/data/adb/roottem
echo "##NEIGH"
ip neigh show dev "$1" 2>&1
echo "##USAGE"
cat "$D/usage.db" 2>/dev/null
echo "##BLOCKED"
cat "$D/blocked" 2>/dev/null
echo "##NAMES"
cat "$D/names.db" 2>/dev/null
echo "##SEEN"
cat "$D/seen.db" 2>/dev/null
echo "##NETDAY"
tail -n 35 "$D/netday.db" 2>/dev/null
echo "##DIAG"
cat "$D/diag.now" 2>/dev/null
echo "##ERRLOG"
tail -n 80 "$D/errors.log" 2>/dev/null
echo "##PORTAL"
[ -f "$D/portal.on" ] && echo 1 || echo 0
echo "##NETSTATE"
cat "$D/wifi.state" 2>/dev/null
echo "##END"
