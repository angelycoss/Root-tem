#!/system/bin/sh
D=/data/adb/roottem
for c in HSDNS HSDNSQ HSVPN HSBLK HSFILTER HSRATE HSSLOW HSACC HSDOM HSVPNA HSIN; do
  echo "== $c =="
  iptables -L $c -n -v 2>&1
  echo
done
echo "== nat HSDNSNAT =="
iptables -t nat -L HSDNSNAT -n -v 2>&1
echo
echo "== Registro de errores =="
tail -n 15 "$D/log" 2>&1
