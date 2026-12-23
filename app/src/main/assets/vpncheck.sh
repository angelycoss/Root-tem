#!/system/bin/sh
# $1 = interfaz VPN, $2 = interfaz hotspot, $3 = tabla
echo "== Interfaz $1 =="; ip -br addr show "$1" 2>&1
echo; echo "== Regla de ruta del hotspot =="; ip rule show | grep "iif $2"
echo; echo "== Tabla $3 =="; ip route show table "$3" 2>&1
echo; echo "== NAT por la VPN =="; iptables -t nat -S POSTROUTING | grep -- "-o $1"
echo; echo "== Kill switch (HSVPN) =="; iptables -S HSVPN 2>&1
echo; echo "== Ping por la VPN =="; ping -I "$1" -c 2 -W 3 1.1.1.1 2>&1 | tail -n 3
