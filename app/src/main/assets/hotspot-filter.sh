#!/system/bin/sh
# Root-tem: servicio del hotspot (lo instala la app; se regenera desde ella)
D=/data/adb/roottem
mkdir -p "$D"
LOG="$D/log"
[ -f "$LOG" ] && [ "$(wc -c < "$LOG")" -gt 20000 ] && : > "$LOG"
NOW="$1"
P_CONF=""; P_NET=""; P_BLK=""

load() {
  IF=swlan0; USE_RATE=1; RATE=300; VPN_ON=0; VIF=tun0; VPN_KILL=1; VPN_TABLE=200
  DNS_BLOCK=1; BLOCK_DOT=0; REDIR_DNS=0; REDIR_PORT=5353; AGH_AUTO=0; AGH_DIR=""
  [ -f "$D/settings.conf" ] && . "$D/settings.conf"
}
sig() { cat "$@" 2>/dev/null | md5sum | cut -d' ' -f1; }
ipof() { grep "^$1 " "$D/ipmap" | head -1 | cut -d' ' -f2; }

probe() {
  ICASE=""; STR_OK=0
  iptables -N HSTEST 2>/dev/null; iptables -F HSTEST
  if iptables -A HSTEST -m string --algo bm --icase --hex-string '|00|' -j DROP 2>/dev/null; then ICASE="--icase"; STR_OK=1
  elif iptables -A HSTEST -m string --algo bm --hex-string '|00|' -j DROP 2>/dev/null; then STR_OK=1; fi
  iptables -F HSTEST; iptables -X HSTEST 2>/dev/null
}

hexdom() {
  out=""; OLDIFS=$IFS; IFS=.
  for l in $1; do out="$out|$(printf %02x ${#l})|$l"; done
  IFS=$OLDIFS
  echo "$out|00|"
}

# ---- contabilidad: lee y pone a cero los contadores por IP ----
read_acc() {
  iptables -L HSACC -n -v -x -Z 2>/dev/null | while read pk by tg pr op ii oo src dst rest; do
    case "$pk" in ''|*[!0-9]*) continue;; esac
    [ "$by" = "0" ] && continue
    if [ "$ii" = "$IF" ]; then
      m=$(grep " $src\$" "$D/ipmap" | head -1 | cut -d' ' -f1)
      [ -n "$m" ] && add_usage "$m" "$by" 0
    elif [ "$oo" = "$IF" ]; then
      m=$(grep " $dst\$" "$D/ipmap" | head -1 | cut -d' ' -f1)
      [ -n "$m" ] && add_usage "$m" 0 "$by"
    fi
  done
}
add_usage() {
  M=$1; U=$2; W=$3; cu=0; cw=0
  l=$(grep "^$M " "$D/usage.db" 2>/dev/null | head -1)
  if [ -n "$l" ]; then set -- $l; cu=$2; cw=$3; fi
  grep -v "^$M " "$D/usage.db" > "$D/usage.tmp" 2>/dev/null
  echo "$M $((cu+U)) $((cw+W))" >> "$D/usage.tmp"
  mv -f "$D/usage.tmp" "$D/usage.db"
}
resolve_ips() {
  : > "$D/ipmap.new"
  ip neigh show dev "$IF" 2>/dev/null | while read -r line; do
    set -- $line
    IPA=$1; MAC=""; ST=""
    while [ $# -gt 0 ]; do
      [ "$1" = "lladdr" ] && MAC=$2
      ST=$1; shift
    done
    case "$ST" in FAILED|INCOMPLETE) continue;; esac
    case "$IPA" in *:*) continue;; esac
    [ -n "$MAC" ] && echo "$MAC $IPA" >> "$D/ipmap.new"
  done
  mv -f "$D/ipmap.new" "$D/ipmap"
}
quota_check() {
  : > "$D/blocked.new"
  while read M R Q; do
    case "$Q" in ''|0) continue;; esac
    l=$(grep "^$M " "$D/usage.db" | head -1)
    [ -z "$l" ] && continue
    set -- $l
    [ $(( $2 + $3 )) -ge $(( Q * 1048576 )) ] && echo "$M" >> "$D/blocked.new"
  done < "$D/devices.conf"
  mv -f "$D/blocked.new" "$D/blocked"
}

# ---- construcción de reglas ----
build_filter() {
  for T in $TS; do
    $T -F HSFILTER
    while read M R Q; do [ -n "$M" ] && $T -A HSFILTER -m mac --mac-source "$M" -j RETURN; done < "$D/devices.conf"
    $T -A HSFILTER -j DROP
  done
}
build_rate() {
  iptables -F HSRATE; iptables -F HSACC
  n=0
  while read M R Q; do
    [ -z "$M" ] && continue
    ip=$(ipof "$M"); [ -z "$ip" ] && continue
    n=$((n+1))
    iptables -A HSACC -i "$IF" -s "$ip" -j RETURN
    iptables -A HSACC -o "$IF" -d "$ip" -j RETURN
    case "$R" in ''|0) continue;; esac
    iptables -A HSRATE -i "$IF" -s "$ip" -m hashlimit --hashlimit-name "hu$n" --hashlimit-mode srcip --hashlimit-above "${R}kb/s" --hashlimit-burst "${R}kb" -j DROP
    iptables -A HSRATE -o "$IF" -d "$ip" -m hashlimit --hashlimit-name "hd$n" --hashlimit-mode dstip --hashlimit-above "${R}kb/s" --hashlimit-burst "${R}kb" -j DROP
    iptables -A HSRATE -i "$IF" -s "$ip" -j RETURN
    iptables -A HSRATE -o "$IF" -d "$ip" -j RETURN
  done < "$D/devices.conf"
  if [ "$USE_RATE" = "1" ]; then
    iptables -A HSRATE -i "$IF" -m hashlimit --hashlimit-name gup --hashlimit-mode srcip --hashlimit-above "${RATE}kb/s" --hashlimit-burst "${RATE}kb" -j DROP
    iptables -A HSRATE -o "$IF" -m hashlimit --hashlimit-name gdn --hashlimit-mode dstip --hashlimit-above "${RATE}kb/s" --hashlimit-burst "${RATE}kb" -j DROP
  fi
}
build_blk() {
  iptables -F HSBLK
  while read M; do
    [ -z "$M" ] && continue
    iptables -A HSBLK -i "$IF" -m mac --mac-source "$M" -j DROP
    ip=$(ipof "$M"); [ -n "$ip" ] && iptables -A HSBLK -o "$IF" -d "$ip" -j DROP
  done < "$D/blocked"
}
build_dns() {
  iptables -F HSDNS
  if [ "$BLOCK_DOT" = "1" ]; then
    for p in tcp udp; do iptables -A HSDNS -i "$IF" -p $p --dport 853 -j DROP; done
  fi
  if [ "$DNS_BLOCK" = "1" ] && [ "$STR_OK" = "1" ]; then
    while read d; do
      case "$d" in ''|\#*) continue;; esac
      h=$(hexdom "$d")
      for p in udp tcp; do iptables -A HSDNS -i "$IF" -p $p --dport 53 -m string --algo bm $ICASE --hex-string "$h" -j DROP; done
    done < "$D/domains.conf"
  fi
  iptables -t nat -F HSDNSNAT
  if [ "$REDIR_DNS" = "1" ]; then
    for p in udp tcp; do iptables -t nat -A HSDNSNAT -i "$IF" -p $p --dport 53 -j REDIRECT --to-ports "$REDIR_PORT"; done
  fi
}
build_vpn_chain() {
  iptables -F HSVPN
  if [ "$VPN_ON" = "1" ] && [ "$VPN_KILL" = "1" ]; then
    iptables -A HSVPN -i "$IF" -o "$IF" -j RETURN
    iptables -A HSVPN -i "$IF" ! -o "$VIF" -j DROP
  fi
}
vpn_clean() {
  ip rule show | grep -q "^5000:" && ip rule del pref 5000 2>/dev/null
  while iptables -t nat -D POSTROUTING -o "$VIF" -j MASQUERADE 2>/dev/null; do :; done
  ip route flush table "$VPN_TABLE" 2>/dev/null
}
vpn_routes() {
  if [ "$VPN_ON" = "1" ]; then
    if ip link show "$VIF" >/dev/null 2>&1; then
      for f in all default "$IF" "$VIF"; do echo 0 > /proc/sys/net/ipv4/conf/$f/rp_filter 2>/dev/null; done
      ip route replace default dev "$VIF" table "$VPN_TABLE" 2>>"$LOG"
      ip rule show | grep -q "iif $IF lookup $VPN_TABLE" || ip rule add iif "$IF" lookup "$VPN_TABLE" pref 5000 2>>"$LOG"
      iptables -t nat -C POSTROUTING -o "$VIF" -j MASQUERADE 2>/dev/null || iptables -t nat -I POSTROUTING 1 -o "$VIF" -j MASQUERADE
    fi
  else
    vpn_clean
  fi
}

# ---- enganches en FORWARD / INPUT / nat ----
hooks_ok() {
  for c in HSDNS HSVPN HSBLK HSRATE HSACC; do iptables -C FORWARD -j $c 2>/dev/null || return 1; done
  iptables -C FORWARD -i "$IF" -j HSFILTER 2>/dev/null || return 1
  iptables -C INPUT -j HSDNS 2>/dev/null || return 1
  for T in $TS; do $T -C FORWARD -i "$IF" -j HSFILTER 2>/dev/null || return 1; done
  return 0
}
hook_all() {
  for c in HSDNS HSVPN HSBLK HSRATE HSACC; do while iptables -D FORWARD -j $c 2>/dev/null; do :; done; done
  while iptables -D INPUT -j HSDNS 2>/dev/null; do :; done
  for T in $TS; do
    while $T -D FORWARD -i "$IF" -j HSFILTER 2>/dev/null; do :; done
  done
  for c in HSACC HSRATE; do iptables -I FORWARD 1 -j $c; done
  for T in $TS; do $T -I FORWARD 1 -i "$IF" -j HSFILTER; done
  for c in HSBLK HSVPN HSDNS; do iptables -I FORWARD 1 -j $c; done
  iptables -I INPUT 1 -j HSDNS
}
agh_start() {
  [ "$AGH_AUTO" = "1" ] || return 0
  [ -x "$AGH_DIR/AdGuardHome" ] || return 0
  pgrep -f 'AdGuardHom[e]' >/dev/null 2>&1 && return 0
  (cd "$AGH_DIR" && nohup ./AdGuardHome -w "$AGH_DIR" >/dev/null 2>&1 &)
}

cycle() {
  for T in $TS; do $T -N HSFILTER 2>/dev/null; done
  for c in HSRATE HSACC HSBLK HSVPN HSDNS; do iptables -N $c 2>/dev/null; done
  iptables -t nat -N HSDNSNAT 2>/dev/null
  touch "$D/usage.db" "$D/ipmap" "$D/blocked" "$D/devices.conf" "$D/domains.conf"
  read_acc
  resolve_ips
  quota_check
  S_CONF=$(sig "$D/settings.conf" "$D/devices.conf" "$D/domains.conf")
  S_NET=$(sig "$D/ipmap" "$D/devices.conf" "$D/settings.conf")
  S_BLK=$(sig "$D/blocked" "$D/ipmap")
  FIX=""
  if ! hooks_ok; then FIX=1; P_CONF=""; P_NET=""; P_BLK=""; fi
  if [ "$S_CONF" != "$P_CONF" ]; then
    build_filter 2>>"$LOG"; build_dns 2>>"$LOG"; build_vpn_chain 2>>"$LOG"
    P_CONF="$S_CONF"; P_NET=""; P_BLK=""
  fi
  [ "$S_NET" != "$P_NET" ] && { build_rate 2>>"$LOG"; P_NET="$S_NET"; }
  [ "$S_BLK" != "$P_BLK" ] && { build_blk 2>>"$LOG"; P_BLK="$S_BLK"; }
  [ -n "$FIX" ] && hook_all 2>>"$LOG"
  iptables -t nat -C PREROUTING -j HSDNSNAT 2>/dev/null || iptables -t nat -I PREROUTING 1 -j HSDNSNAT 2>>"$LOG"
  vpn_routes
  agh_start
}

main() {
  while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 5; done
  [ "$NOW" = "now" ] || sleep 20
  TS=iptables
  ip6tables -S FORWARD >/dev/null 2>&1 && TS="iptables ip6tables"
  load
  probe
  while true; do
    load
    cycle
    sleep 10
  done
}
main >/dev/null 2>&1 &
