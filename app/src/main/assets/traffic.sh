#!/system/bin/sh
D=/data/adb/roottem
case "$1" in
  show) tail -c 3000000 "$D/traffic.tsv" 2>/dev/null ;;
  log) tail -n 300 "$D/dnslog.txt" 2>/dev/null; echo; echo "== Registro del servicio =="; tail -n 10 "$D/daemon.log" 2>/dev/null; tail -n 5 "$D/daemon.out" 2>/dev/null ;;
  reset) touch "$D/traffic.reset"; rm -f "$D/traffic.tsv" "$D/dnslog.txt"; echo OK ;;
esac
