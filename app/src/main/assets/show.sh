#!/system/bin/sh
echo "== HSFILTER (lista blanca) =="
iptables -L HSFILTER -n -v 2>&1
echo
echo "== HSRATE (limite de velocidad) =="
iptables -L HSRATE -n -v 2>&1
echo
echo "== Conectados =="
IF="$1"
ip neigh show dev $IF 2>&1
