#!/system/bin/sh
# maxclients.sh N: sube el maximo de aparatos del Mobile Hotspot (hay que reiniciar el telefono)
N="$1"
D=/data/adb/roottem
mkdir -p "$D"
FOUND=0
for F in /data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml /data/misc/wifi/WifiConfigStoreSoftAp.xml /data/misc/apexdata/com.android.wifi.apex/WifiConfigStoreSoftAp.xml; do
  [ -f "$F" ] || continue
  FOUND=1
  echo "Archivo: $F"
  cp "$F" "$D/softap.bak" 2>/dev/null
  grep -o 'name="MaxNumberOfClients" value="[0-9]*"' "$F" | sed 's/^/Antes: /'
  if grep -q 'name="MaxNumberOfClients"' "$F"; then
    sed "s/name=\"MaxNumberOfClients\" value=\"[0-9]*\"/name=\"MaxNumberOfClients\" value=\"$N\"/" "$F" > "$D/softap.new"
  else
    sed "s/<SoftAp>/<SoftAp>\n<int name=\"MaxNumberOfClients\" value=\"$N\" \/>/" "$F" > "$D/softap.new"
  fi
  if [ -s "$D/softap.new" ]; then
    cat "$D/softap.new" > "$F"
    grep -o 'name="MaxNumberOfClients" value="[0-9]*"' "$F" | sed 's/^/Ahora: /'
  fi
  rm -f "$D/softap.new"
done
[ "$FOUND" = "0" ] && echo "NOFILE"
echo OK
