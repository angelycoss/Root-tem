#!/system/bin/sh
# $1 = archivo generado por la app
SRC="$1"
D=/data/adb/service.d
sh -n "$SRC" || { echo "ERROR: sintaxis invalida"; exit 2; }
mkdir -p $D
pkill -f 'hotspot-[f]ilter'
cp "$SRC" $D/hotspot-filter.sh || { echo "ERROR: no se pudo copiar"; exit 1; }
chmod 755 $D/hotspot-filter.sh
sh $D/hotspot-filter.sh now
sleep 3
echo OK
