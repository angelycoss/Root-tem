#!/system/bin/sh
D=/data/adb/roottem
IF=swlan0; VIF=tun0; VPN_TABLE=200
[ -f "$D/settings.conf" ] && . "$D/settings.conf"
pkill -f 'hotspot-[f]ilter'
pkill -f 'roottem.Daemo[n]'
pkill -f 'roottem.Porta[l]'
while iptables -t mangle -D FORWARD -i "$IF" -j HSSNI 2>/dev/null; do :; done
iptables -t mangle -F HSSNI 2>/dev/null; iptables -t mangle -X HSSNI 2>/dev/null
while iptables -t nat -D PREROUTING -j HSPORTAL 2>/dev/null; do :; done
iptables -t nat -F HSPORTAL 2>/dev/null; iptables -t nat -X HSPORTAL 2>/dev/null
while iptables -D FORWARD -j HSPORTF 2>/dev/null; do :; done
iptables -F HSPORTF 2>/dev/null; iptables -X HSPORTF 2>/dev/null
rm -f /data/adb/roottem/portal.on /data/adb/roottem/portal.test
rm -f /data/adb/roottem/daemon.beat
rm -f /data/adb/service.d/hotspot-filter.sh
for c in HSDNS HSDNSQ HSVPN HSBLK HSRATE HSSLOW HSACC HSDOM HSVPNA; do
  while iptables -D FORWARD -j $c 2>/dev/null; do :; done
done
while iptables -D INPUT -j HSDNS 2>/dev/null; do :; done
while iptables -D INPUT -j HSIN 2>/dev/null; do :; done
while iptables -t nat -D PREROUTING -j HSDNSNAT 2>/dev/null; do :; done
while iptables -t nat -D POSTROUTING -o "$VIF" -j MASQUERADE 2>/dev/null; do :; done
for T in iptables ip6tables; do
  while $T -D FORWARD -i "$IF" -j HSFILTER 2>/dev/null; do :; done
  $T -F HSFILTER 2>/dev/null; $T -X HSFILTER 2>/dev/null
done
for c in HSDNS HSDNSQ HSVPN HSBLK HSRATE HSSLOW HSACC HSDOM HSVPNA HSIN; do iptables -F $c 2>/dev/null; iptables -X $c 2>/dev/null; done
while iptables -D INPUT -j HSMOB 2>/dev/null; do :; done
iptables -F HSMOB 2>/dev/null; iptables -X HSMOB 2>/dev/null
while iptables -D OUTPUT -j HSLOCK 2>/dev/null; do :; done
while iptables -D FORWARD -j HSLOCK 2>/dev/null; do :; done
iptables -F HSLOCK 2>/dev/null; iptables -X HSLOCK 2>/dev/null
rm -f /data/adb/roottem/wifinets.conf /data/adb/roottem/lockdown.conf /data/adb/roottem/lockdown.ips
rm -f /data/adb/roottem/sigcycle.conf /data/adb/roottem/sigcycle.state /data/adb/roottem/wifi.state
rm -f /data/adb/roottem/smartover.conf /data/adb/roottem/smartlive.conf /data/adb/roottem/smartprev.db
svc data enable 2>/dev/null
iptables -t nat -F HSDNSNAT 2>/dev/null; iptables -t nat -X HSDNSNAT 2>/dev/null
ip rule show | grep -q "^5000:" && ip rule del pref 5000 2>/dev/null
ip rule show | grep -q "^4999:" && ip rule del pref 4999 2>/dev/null
while iptables -t mangle -D FORWARD -o "$VIF" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
ip route flush table 201 2>/dev/null
while ip rule del pref 4990 2>/dev/null; do :; done
while ip rule del pref 4980 2>/dev/null; do :; done
while ip rule del pref 4975 2>/dev/null; do :; done
ip route flush table 202 2>/dev/null
ip route flush table "$VPN_TABLE" 2>/dev/null
echo OK
