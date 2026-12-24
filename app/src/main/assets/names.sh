#!/system/bin/sh
echo "== Servicios relacionados =="
dumpsys -l 2>/dev/null | grep -iE 'network_stack|tether|softap|wifi' 
echo
echo "== Nombres encontrados (network_stack / tethering) =="
{ dumpsys network_stack 2>/dev/null; dumpsys tethering 2>/dev/null; } | head -c 400000 | grep -i 'hostname' | head -n 25
echo
echo "== Guardados por la app =="
cat /data/adb/roottem/names.db 2>/dev/null
