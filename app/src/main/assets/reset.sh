#!/system/bin/sh
D=/data/adb/roottem
touch "$D/usage.db"
if [ "$1" = "all" ]; then : > "$D/usage.db"; else grep -v "^$1 " "$D/usage.db" > "$D/usage.tmp"; mv -f "$D/usage.tmp" "$D/usage.db"; fi
echo OK
