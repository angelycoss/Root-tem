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
echo "##END"
