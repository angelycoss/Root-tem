#!/system/bin/sh
# Root-tem: servicio del hotspot (lo instala la app; se regenera desde ella)
D=/data/adb/roottem
mkdir -p "$D"
LOG="$D/log"
[ -f "$LOG" ] && [ "$(wc -c < "$LOG")" -gt 20000 ] && : > "$LOG"
NOW="$1"
P_CONF=""; P_NET=""; P_BLK=""; P_ALLOW=""; P_BYP=""; P_IN=""; P_NAT=""; CNT=0

load() {
  IF=swlan0; USE_RATE=1; RATE=300; VPN_ON=0; VIF=tun0; VPN_KILL=1; VPN_TABLE=200
  DNS_BLOCK=1; BLOCK_DOT=0; REDIR_DNS=0; REDIR_PORT=5353; AGH_AUTO=0; AGH_DIR=""
  SCHED_ON=0; SCHED_START=480; SCHED_END=1320; SCHED_DAYS=127; STRICT=0
  TRAFFIC_LOG=0; TRAF_PORT=5354; TRAF_UP=1.1.1.1; ALLOW_RATE=0; PORTAL=1; BLOCK_QUIC=0; SNI_BLOCK=1
  PWIFI_ON=0; MOB_FALLBACK=0; MOB_MODE=auto; SIG_MODE=0; SIG_SEC=3; MOB_DOWN_KB=0
  LOCKDOWN_ON=0; LOCKDOWN_RATE=300; SMART_ON=0; SMART_POOL_KB=2500
  [ -f "$D/settings.conf" ] && . "$D/settings.conf"
}
# aritmetica de 64 bits (el shell del telefono usa 32 bits y desborda a los 2 GB)
ex() { r=$(expr "$@" 2>/dev/null); echo "${r:-0}"; }
fix64() { case "$1" in -*) ex 4294967296 - "${1#-}";; '') echo 0;; *) echo "$1";; esac; }
sig() { cat "$@" 2>/dev/null | md5sum | cut -d' ' -f1; }
ipof() { grep "^$1 " "$D/ipmap" | head -1 | cut -d' ' -f2; }

probe() {
  ICASE=""; STR_OK=0
  iptables -N HSTEST 2>/dev/null; iptables -F HSTEST
  if iptables -A HSTEST -m string --algo bm --icase --hex-string '|00|' -j DROP 2>/dev/null; then ICASE="--icase"; STR_OK=1
  elif iptables -A HSTEST -m string --algo bm --hex-string '|00|' -j DROP 2>/dev/null; then STR_OK=1; fi
  iptables -F HSTEST; iptables -X HSTEST 2>/dev/null
  CM_OK=0
  iptables -t mangle -N HSTESTM 2>/dev/null; iptables -t mangle -F HSTESTM
  if iptables -t mangle -A HSTESTM -p tcp --dport 443 -m length --length 120:1500 -m string --algo bm --string "x.y" --from 0 --to 1500 -j CONNMARK --set-xmark 0x01000000/0xff000000 2>/dev/null; then
    iptables -N HSTEST 2>/dev/null; iptables -F HSTEST
    iptables -A HSTEST -m connmark --mark 0x01000000/0xff000000 -j RETURN 2>/dev/null && CM_OK=1
    iptables -F HSTEST; iptables -X HSTEST 2>/dev/null
  fi
  iptables -t mangle -F HSTESTM; iptables -t mangle -X HSTESTM 2>/dev/null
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
  cu=$(fix64 "$cu"); cw=$(fix64 "$cw")
  grep -v "^$M " "$D/usage.db" > "$D/usage.tmp" 2>/dev/null
  echo "$M $(ex $cu + $U) $(ex $cw + $W)" >> "$D/usage.tmp"
  mv -f "$D/usage.tmp" "$D/usage.db"
}
record_seen() {
  while read m a; do
    [ -n "$m" ] && { grep -q "^$m\$" "$D/seen.db" 2>/dev/null || echo "$m" >> "$D/seen.db"; }
  done < "$D/ipmap"
}
net_sample() {
  NS=$(date +%s)
  WR=0; WT=0; MR=0; MT=0
  while read l; do
    case "$l" in *:*) ;; *) continue;; esac
    n=${l%%:*}; n=${n##* }
    set -- ${l#*:}
    case "$n" in
      wlan0) WR=$1; WT=$9;;
      ccmni*|rmnet_data*|rmnet[0-9]*|seth_*) MR=$(ex $MR + $1); MT=$(ex $MT + $9);;
    esac
  done < /proc/net/dev
  LT=0
  [ -f "$D/netlast" ] && read LT LWR LWT LMR LMT < "$D/netlast"
  echo "$NS $WR $WT $MR $MT" > "$D/netlast"
  [ "${LT:-0}" -gt 0 ] || return 0
  dwr=$(ex $WR - ${LWR:-0}); case "$dwr" in -*) dwr=$WR;; esac
  dwt=$(ex $WT - ${LWT:-0}); case "$dwt" in -*) dwt=$WT;; esac
  dmr=$(ex $MR - ${LMR:-0}); case "$dmr" in -*) dmr=$MR;; esac
  dmt=$(ex $MT - ${LMT:-0}); case "$dmt" in -*) dmt=$MT;; esac
  dt=$((NS-LT))
  [ $dt -ge 1 ] || return 0
  dd=$(ex $dwr + $dmr); du=$(ex $dwt + $dmt)
  act=0; ad=0; au=0; md=0; mu=0
  if [ $dt -le 120 ]; then
    sd=$(ex $dd / $dt); su=$(ex $du / $dt)
    if [ "$(ex $sd + $su)" -gt 2048 ]; then act=$dt; ad=$dd; au=$du; fi
    md=$sd; mu=$su
  fi
  DAY=$(date +%Y%m%d)
  : > "$D/netday.new"; FOUND=0
  while read dy a b c e f g h i j; do
    [ -z "$dy" ] && continue
    a=$(fix64 "$a"); b=$(fix64 "$b"); c=$(fix64 "$c"); e=$(fix64 "$e"); g=$(fix64 "$g"); h=$(fix64 "$h")
    if [ "$dy" = "$DAY" ]; then
      FOUND=1
      a=$(ex $a + $dwr); b=$(ex $b + $dwt); c=$(ex $c + $dmr); e=$(ex $e + $dmt); f=$((f+act)); g=$(ex $g + $ad); h=$(ex $h + $au)
      [ "$md" -gt "${i:-0}" ] && i=$md
      [ "$mu" -gt "${j:-0}" ] && j=$mu
    fi
    echo "$dy $a $b $c $e $f $g $h $i $j" >> "$D/netday.new"
  done < "$D/netday.db"
  [ $FOUND = 0 ] && echo "$DAY $dwr $dwt $dmr $dmt $act $ad $au $md $mu" >> "$D/netday.new"
  tail -n 100 "$D/netday.new" > "$D/netday.db"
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

# ---- IP de listas de dominios (permitidos sin acceso / fuera de la VPN), cada 5 min ----
# $1 = archivo de dominios, $2 = archivo de IP resultante, $3 = maximo de lineas
resolve_list() {
  C="$D/$1"; O="$D/$2"; N=${3:-80}
  rm -f "$O.new"
  if [ -s "$C" ]; then
    while read d; do
      case "$d" in ''|\#*) continue;; esac
      case "$d" in
        [0-9]*.[0-9]*.[0-9]*.[0-9]*) echo "$d $d" >> "$O.new"; continue;;
      esac
      for h in "$d" "www.$d"; do
        l=$(ping -c 1 -W 2 "$h" 2>/dev/null | head -1)
        a=${l#*\(}; a=${a%%\)*}
        case "$a" in [0-9]*.[0-9]*.[0-9]*.[0-9]*) echo "$d $a" >> "$O.new";; esac
      done
    done < "$C"
  fi
  cat "$O" "$O.new" 2>/dev/null | grep -v '^$' | sort -u > "$O.m"
  : > "$O.t"
  while read d a; do
    grep -qx "$d" "$C" 2>/dev/null && echo "$d $a" >> "$O.t"
  done < "$O.m"
  tail -n "$N" "$O.t" > "$O"
  rm -f "$O.m" "$O.t" "$O.new"
}
resolve_all() {
  resolve_list allow.conf allow.ips 300
  resolve_list bypass.conf bypass.ips 150
  resolve_list slowd.conf slow.ips 500
  resolve_list lockdown.conf lockdown.ips 300
}

# ---- nombres de los aparatos (nombre DHCP, el mismo del Mobile Hotspot) ----
collect_names() {
  { dumpsys network_stack 2>/dev/null; dumpsys tethering 2>/dev/null; } | head -c 400000 | grep -i 'hostname' | while read -r line; do
    m=$(echo "$line" | grep -oiE '([0-9a-f]{2}:){5}[0-9a-f]{2}' | head -1 | tr 'A-Z' 'a-z')
    n=$(echo "$line" | grep -oiE 'hostname[=:] *[^,}() ]+' | head -1 | sed 's/^[Hh]ostname[=:] *//')
    [ -n "$m" ] && [ -n "$n" ] && [ "$n" != "null" ] && echo "$m $n"
  done > "$D/names.new"
  while read m n; do
    grep -v "^$m " "$D/names.db" > "$D/names.tmp" 2>/dev/null
    echo "$m $n" >> "$D/names.tmp"
    mv -f "$D/names.tmp" "$D/names.db"
  done < "$D/names.new"
  rm -f "$D/names.new"
}

# ---- política por aparato: apagado, horario, vigencia y cuota ----
in_window() { # $1 inicio, $2 fin (minutos), $3 dias (mascara lunes=1)
  [ $(( ($3 >> (DOW - 1)) & 1 )) -eq 1 ] || return 1
  [ "$1" -eq "$2" ] && return 0
  if [ "$1" -lt "$2" ]; then
    [ "$NMIN" -ge "$1" ] && [ "$NMIN" -lt "$2" ]
  else
    [ "$NMIN" -ge "$1" ] || [ "$NMIN" -lt "$2" ]
  fi
}
policy_check() {
  NTS=$(date +%s)
  H=$(date +%H); MI=$(date +%M); DOW=$(date +%u)
  NMIN=$(( ${H#0} * 60 + ${MI#0} ))
  : > "$D/blocked.new"
  while read M R Q EN SM SS SE SD EXP BYP rest; do
    [ -z "$M" ] && continue
    reason=""
    [ "$EN" = "0" ] && reason=off
    if [ -z "$reason" ]; then
      case "$SM" in
        1) in_window "$SS" "$SE" "$SD" || reason=horario;;
        2) ;;
        *) [ "$SCHED_ON" = "1" ] && { in_window "$SCHED_START" "$SCHED_END" "$SCHED_DAYS" || reason=horario; };;
      esac
    fi
    if [ -z "$reason" ] && [ "${EXP:-0}" -gt 0 ] && [ "$NTS" -ge "$EXP" ]; then reason=vencido; fi
    if [ -z "$reason" ] && [ "${Q:-0}" -gt 0 ]; then
      l=$(grep "^$M " "$D/usage.db" | head -1)
      if [ -n "$l" ]; then
        set -- $l
        qa=$(fix64 "$2"); qb=$(fix64 "$3")
        qt=$(ex $qa + $qb); ql=$(ex $Q \* 1048576)
        [ "$(ex $qt \>= $ql)" = "1" ] && reason=cuota
      fi
    fi
    [ -n "$reason" ] && echo "$M $reason" >> "$D/blocked.new"
  done < "$D/devices.conf"
  : > "$D/kick.new"
  while read KM KU; do
    [ -z "$KM" ] && continue
    [ "${KU:-0}" -gt "$NTS" ] || continue
    echo "$KM $KU" >> "$D/kick.new"
    grep -q "^$KM " "$D/blocked.new" || echo "$KM expulsado" >> "$D/blocked.new"
  done < "$D/kick.db"
  mv -f "$D/kick.new" "$D/kick.db"
  mv -f "$D/blocked.new" "$D/blocked"
}

# ---- construcción de reglas ----
allow_ips() { cut -d' ' -f2 "$D/allow.ips" 2>/dev/null | sort -u; }
arate() {
  r=$(grep -m1 "^$1 " "$D/allowrate.conf" 2>/dev/null | cut -d' ' -f2)
  case "$r" in ''|*[!0-9]*) r=${ALLOW_RATE:-0};; esac
  case "$r" in ''|*[!0-9]*) r=0;; esac
  echo "$r"
}
liverate() { # $1 = mac -> velocidad calculada por la velocidad inteligente, vacio si no aplica
  [ "$SMART_ON" = "1" ] || return
  grep -qxi "$1" "$D/smartover.conf" 2>/dev/null && return
  grep -im1 "^$1 " "$D/smartlive.conf" 2>/dev/null | awk '{print $2}'
}
# regla hashlimit de dominios permitidos: $1=cadena $2=nombre $3=modo $4=KB/s, resto = criterio
alim() {
  CHN=$1; HN=$2; HM=$3; HR=$4; shift 4
  iptables -A $CHN "$@" -m hashlimit --hashlimit-name "$HN" --hashlimit-mode $HM --hashlimit-above "${HR}kb/s" --hashlimit-burst "${HR}kb" -j DROP
}

build_filter() {
  for T in $TS; do
    $T -F HSFILTER
    while read M R Q rest; do [ -n "$M" ] && $T -A HSFILTER -m mac --mac-source "$M" -j RETURN; done < "$D/devices.conf"
    if [ "$T" = "iptables" ]; then
      while read ad aa; do
        [ -z "$aa" ] && continue
        AR=$(arate "$ad")
        [ "$AR" -gt 0 ] && alim HSFILTER "alu$AR" srcip "$AR" -d "$aa"
        iptables -A HSFILTER -d "$aa" -j RETURN
      done < "$D/allow.ips"
    fi
    $T -A HSFILTER -j DROP
  done
}
sni_groups() {
  : > "$D/sni.groups"; SGL=""; sn=0
  while read d r g; do
    case "$d" in ''|\#*) continue;; esac
    case "$d" in [0-9]*.[0-9]*.[0-9]*.[0-9]*) continue;; esac
    [ -z "$g" ] && continue
    case " $SGL " in *" $g "*) continue;; esac
    SGL="$SGL $g"; sn=$((sn+1))
    [ $sn -gt 250 ] && break
    echo "$sn $g $r" >> "$D/sni.groups"
  done < "$D/slow.conf"
}
build_sni() {
  iptables -t mangle -N HSSNI 2>/dev/null
  iptables -t mangle -F HSSNI
  [ "$CM_OK" = "1" ] || return 0
  sni_groups
  while read d r g; do
    case "$d" in ''|\#*) continue;; esac
    case "$d" in [0-9]*.[0-9]*.[0-9]*.[0-9]*) continue;; esac
    gi=$(grep -m1 " $g " "$D/sni.groups" | cut -d' ' -f1)
    [ -n "$gi" ] || continue
    mk=$(printf '0x%02x000000' "$gi")
    for p in 443 80; do
      iptables -t mangle -A HSSNI -p tcp --dport $p -m length --length 120:1500 -m string --algo bm --string "$d" --from 0 --to 1500 -j CONNMARK --set-xmark $mk/0xff000000
    done
  done < "$D/slow.conf"
  if [ "$SNI_BLOCK" = "1" ] && [ -s "$D/sniblock.conf" ]; then
    while read d; do
      case "$d" in ''|\#*) continue;; esac
      case "$d" in [0-9]*.[0-9]*.[0-9]*.[0-9]*) continue;; esac
      for p in 443 80; do
        iptables -t mangle -A HSSNI -p tcp --dport $p -m length --length 120:1500 -m string --algo bm --string "$d" --from 0 --to 1500 -j CONNMARK --set-xmark 0xfe000000/0xff000000
      done
    done < "$D/sniblock.conf"
  fi
}
build_slow() {
  iptables -F HSSLOW
  if [ "$CM_OK" = "1" ]; then
    iptables -A HSSLOW -p tcp -m connmark --mark 0xfe000000/0xff000000 -j REJECT --reject-with tcp-reset
    while read gn g r; do
      [ -n "$gn" ] || continue
      mk=$(printf '0x%02x000000' "$gn")
      if [ "$r" = "0" ]; then
        iptables -A HSSLOW -m connmark --mark $mk/0xff000000 -j DROP
      else
        iptables -A HSSLOW -o "$IF" -m connmark --mark $mk/0xff000000 -m hashlimit --hashlimit-name "sd$g" --hashlimit-mode dstip --hashlimit-above "${r}kb/s" --hashlimit-burst "${r}kb" -j DROP
        iptables -A HSSLOW -i "$IF" -m connmark --mark $mk/0xff000000 -m hashlimit --hashlimit-name "su$g" --hashlimit-mode srcip --hashlimit-above "${r}kb/s" --hashlimit-burst "${r}kb" -j DROP
        iptables -A HSSLOW -m connmark --mark $mk/0xff000000 -j RETURN
      fi
    done < "$D/sni.groups"
    if [ "$BLOCK_QUIC" = "1" ] && { [ -s "$D/sni.groups" ] || { [ "$SNI_BLOCK" = "1" ] && [ -s "$D/sniblock.conf" ]; }; }; then
      iptables -A HSSLOW -i "$IF" -p udp --dport 443 -j REJECT --reject-with icmp-port-unreachable
    fi
  fi
  [ -s "$D/slow.ips" ] || return 0
  while read d a; do
    sd=$(echo "$d" | sed 's/\./\\./g')
    set -- $(grep -m1 "^$sd " "$D/slow.conf")
    R=$2; G=$3
    case "$R" in ''|*[!0-9]*) continue;; esac
    [ -n "$G" ] || continue
    if [ "$R" = "0" ]; then
      iptables -A HSSLOW -o "$IF" -s "$a" -j DROP
      iptables -A HSSLOW -i "$IF" -d "$a" -j DROP
    else
      iptables -A HSSLOW -o "$IF" -s "$a" -m hashlimit --hashlimit-name "sd$G" --hashlimit-mode dstip --hashlimit-above "${R}kb/s" --hashlimit-burst "${R}kb" -j DROP
      iptables -A HSSLOW -i "$IF" -d "$a" -m hashlimit --hashlimit-name "su$G" --hashlimit-mode srcip --hashlimit-above "${R}kb/s" --hashlimit-burst "${R}kb" -j DROP
    fi
  done < "$D/slow.ips"
}
build_rate() {
  iptables -F HSRATE; iptables -F HSACC
  n=0
  while read M R Q rest; do
    [ -z "$M" ] && continue
    ip=$(ipof "$M"); [ -z "$ip" ] && continue
    n=$((n+1))
    iptables -A HSACC -i "$IF" -s "$ip" -j RETURN
    iptables -A HSACC -o "$IF" -d "$ip" -j RETURN
    LR=$(liverate "$M"); case "$LR" in ''|*[!0-9]*) ;; *) R="$LR";; esac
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
  AIPS=$(allow_ips)
  while read M reason; do
    [ -z "$M" ] && continue
    ip=$(ipof "$M")
    while read ad aa; do
      [ -z "$aa" ] && continue
      AR=$(arate "$ad")
      [ "$AR" -gt 0 ] && alim HSBLK "alu$AR" srcip "$AR" -i "$IF" -m mac --mac-source "$M" -d "$aa"
      iptables -A HSBLK -i "$IF" -m mac --mac-source "$M" -d "$aa" -j RETURN
      if [ -n "$ip" ]; then
        [ "$AR" -gt 0 ] && alim HSBLK "ald$AR" dstip "$AR" -o "$IF" -s "$aa" -d "$ip"
        iptables -A HSBLK -o "$IF" -s "$aa" -d "$ip" -j RETURN
      fi
    done < "$D/allow.ips"
    iptables -A HSBLK -i "$IF" -m mac --mac-source "$M" -j DROP
    [ -n "$ip" ] && iptables -A HSBLK -o "$IF" -d "$ip" -j DROP
  done < "$D/blocked"
  # aparatos no registrados: limitar la bajada desde los dominios permitidos
  while read um uip; do
    [ -z "$um" ] && continue
    [ -z "$uip" ] && continue
    grep -qi "^$um " "$D/devices.conf" 2>/dev/null && continue
    while read ad aa; do
      [ -z "$aa" ] && continue
      AR=$(arate "$ad")
      [ "$AR" -gt 0 ] && alim HSBLK "ald$AR" dstip "$AR" -o "$IF" -s "$aa" -d "$uip"
    done < "$D/allow.ips"
  done < "$D/ipmap"
}
dns_rule() { # $1 = dominio, resto = condiciones extra (por MAC); escribe una linea para iptables-restore
  d="$1"; shift
  h=$(hexdom "$d")
  echo "-A HSDNSQ $* -m string --algo bm $ICASE --hex-string $h -j DROP" >> "$DNSR"
}
build_dns() {
  DPORTS=53
  [ "$TRAFFIC_LOG" = "1" ] && DPORTS="53 $TRAF_PORT"
  DNSR="$D/dns.rules"
  : > "$DNSR"
  if [ "$STR_OK" = "1" ]; then
    if [ "$DNS_BLOCK" = "1" ]; then
      while read d; do
        case "$d" in ''|\#*) continue;; esac
        dns_rule "$d"
      done < "$D/domains.conf"
    fi
    while read m d; do
      case "$m" in ''|\#*) continue;; esac
      [ -z "$d" ] && continue
      dns_rule "$d" -m mac --mac-source "$m"
    done < "$D/devdom.conf"
  fi
  { printf '*filter\n:HSDNSQ - [0:0]\n'; cat "$DNSR"; echo COMMIT; } > "$DNSR.r"
  if ! iptables-restore -w --noflush < "$DNSR.r" 2>>"$LOG"; then
    iptables -F HSDNSQ
    while read l; do case "$l" in -A*) iptables $l 2>>"$LOG";; esac; done < "$DNSR"
  fi
  iptables -F HSDNS
  if [ "$BLOCK_DOT" = "1" ]; then
    for p in tcp udp; do iptables -A HSDNS -i "$IF" -p $p --dport 853 -j DROP; done
  fi
  for p in udp tcp; do
    for dp in $DPORTS; do iptables -A HSDNS -i "$IF" -p $p --dport $dp -j HSDNSQ; done
  done
}
daemon_alive() {
  [ -f "$D/daemon.beat" ] || return 1
  B=$(cat "$D/daemon.beat" 2>/dev/null)
  [ -n "$B" ] && [ $(( $(date +%s) - B )) -lt 30 ]
}
daemon_start() {
  APK=$(pm path com.claude.roottem 2>/dev/null | head -1 | cut -d: -f2)
  [ -f "$APK" ] || return 0
  (CLASSPATH="$APK" nohup app_process /system/bin com.claude.roottem.Daemon >>"$D/daemon.out" 2>&1 &)
}
daemon_ensure() {
  if [ "$TRAFFIC_LOG" = "1" ]; then
    if pgrep -f 'roottem.Daemo[n]' >/dev/null 2>&1; then
      daemon_alive || { [ -f "$D/daemon.beat" ] && pkill -f 'roottem.Daemo[n]'; }
    else
      rm -f "$D/daemon.beat"
      daemon_start
    fi
  else
    pkill -f 'roottem.Daemo[n]' 2>/dev/null
    rm -f "$D/daemon.beat"
  fi
}
build_nat() {
  iptables -t nat -F HSDNSNAT
  if [ "$TRAFFIC_LOG" = "1" ] && daemon_alive; then
    iptables -t nat -A HSDNSNAT -i "$IF" -p udp --dport 53 -j REDIRECT --to-ports "$TRAF_PORT"
  elif [ "$REDIR_DNS" = "1" ]; then
    for p in udp tcp; do iptables -t nat -A HSDNSNAT -i "$IF" -p $p --dport 53 -j REDIRECT --to-ports "$REDIR_PORT"; done
  fi
}
upstream_if() {
  ip route show table all 2>/dev/null | grep '^default' | grep -v "dev $VIF" | grep -v "dev $IF" | grep -o 'dev [^ ]*' | head -1 | cut -d' ' -f2
}
novpn_ips() {
  while read M R Q EN SM SS SE SD EXP BYP rest; do
    [ "$BYP" = "2" ] || continue
    ipof "$M"
  done < "$D/devices.conf" | sort -u
}
bypass_targets() { cut -d' ' -f2 "$D/bypass.ips" 2>/dev/null | sort -u; }
build_vpn_chain() {
  iptables -F HSVPN; iptables -F HSVPNA
  if [ "$VPN_ON" = "1" ]; then
    UP=$(upstream_if)
    BT=""; [ -n "$UP" ] && BT=$(bypass_targets)
    NV=""; [ -n "$UP" ] && NV=$(novpn_ips)
    if [ "$VPN_KILL" = "1" ]; then
      iptables -A HSVPN -i "$IF" -o "$IF" -j RETURN
      for v in $NV; do iptables -A HSVPN -i "$IF" -s "$v" -j RETURN; done
      for t in $BT; do iptables -A HSVPN -i "$IF" -d "$t" -j RETURN; done
      iptables -A HSVPN -i "$IF" ! -o "$VIF" -j DROP
    fi
    # Android descarta lo que reenvia a una interfaz que no es su "upstream":
    # se acepta explicitamente (esta cadena va la ultima, tras el filtro).
    iptables -A HSVPNA -i "$IF" -o "$VIF" -j ACCEPT
    iptables -A HSVPNA -i "$VIF" -o "$IF" -m state --state ESTABLISHED,RELATED -j ACCEPT
    if [ -n "$UP" ]; then
      for t in $BT; do iptables -A HSVPNA -i "$IF" -o "$UP" -d "$t" -j ACCEPT; done
      for v in $NV; do iptables -A HSVPNA -i "$IF" -o "$UP" -s "$v" -j ACCEPT; done
      [ -n "$BT$NV" ] && iptables -A HSVPNA -i "$UP" -o "$IF" -m state --state ESTABLISHED,RELATED -j ACCEPT
    fi
  fi
}
build_bypass() {
  while ip rule del pref 4990 2>/dev/null; do :; done
  while ip rule del pref 4980 2>/dev/null; do :; done
  while ip rule del pref 4975 2>/dev/null; do :; done
  [ "$VPN_ON" = "1" ] || return 0
  UP=$(upstream_if)
  [ -z "$UP" ] && return 0
  BT=$(bypass_targets)
  NV=$(novpn_ips)
  [ -z "$BT$NV" ] && return 0
  GW=$(ip route show table all 2>/dev/null | grep '^default' | grep "dev $UP" | grep -o 'via [^ ]*' | head -1 | cut -d' ' -f2)
  if [ -n "$GW" ]; then ip route replace default via "$GW" dev "$UP" table 202 2>>"$LOG"; else ip route replace default dev "$UP" table 202 2>>"$LOG"; fi
  iptables -t nat -C POSTROUTING -o "$UP" -j MASQUERADE 2>/dev/null || iptables -t nat -A POSTROUTING -o "$UP" -j MASQUERADE 2>>"$LOG"
  # aparatos que NO quieren la exclusion: todo por la VPN
  while read M R Q EN SM SS SE SD EXP BYP rest; do
    [ "$BYP" = "0" ] || continue
    dip=$(ipof "$M"); [ -n "$dip" ] && ip rule add from "$dip" lookup "$VPN_TABLE" pref 4980 2>>"$LOG"
  done < "$D/devices.conf"
  for v in $NV; do ip rule add from "$v" lookup 202 pref 4975 2>>"$LOG"; done
  for t in $BT; do ip rule add iif "$IF" to "$t" lookup 202 pref 4990 2>>"$LOG"; done
}
vpn_clean() {
  ip rule show | grep -q "^5000:" && ip rule del pref 5000 2>/dev/null
  ip rule show | grep -q "^4999:" && ip rule del pref 4999 2>/dev/null
  while iptables -t nat -D POSTROUTING -o "$VIF" -j MASQUERADE 2>/dev/null; do :; done
  while iptables -t mangle -D FORWARD -o "$VIF" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
  ip route flush table "$VPN_TABLE" 2>/dev/null
  ip route flush table 201 2>/dev/null
  while ip rule del pref 4990 2>/dev/null; do :; done
  while ip rule del pref 4980 2>/dev/null; do :; done
  while ip rule del pref 4975 2>/dev/null; do :; done
  ip route flush table 202 2>/dev/null
}
vpn_routes() {
  if [ "$VPN_ON" = "1" ]; then
    if ip link show "$VIF" >/dev/null 2>&1; then
      for f in all default "$IF" "$VIF"; do echo 0 > /proc/sys/net/ipv4/conf/$f/rp_filter 2>/dev/null; done
      ip route replace default dev "$VIF" table "$VPN_TABLE" 2>>"$LOG"
      ip rule show | grep -q "iif $IF lookup $VPN_TABLE" || ip rule add iif "$IF" lookup "$VPN_TABLE" pref 5000 2>>"$LOG"
      # respuestas: lo que llega por la VPN hacia el hotspot debe volver por swlan0
      SUBNET=$(ip route show table all 2>/dev/null | grep " dev $IF " | grep -v '^default' | cut -d' ' -f1 | grep '^[0-9.]*/[0-9]*$' | head -1)
      if [ -n "$SUBNET" ]; then
        ip route replace "$SUBNET" dev "$IF" table 201 2>>"$LOG"
        ip rule show | grep -q "iif $VIF lookup 201" || ip rule add iif "$VIF" lookup 201 pref 4999 2>>"$LOG"
      fi
      iptables -t nat -C POSTROUTING -o "$VIF" -j MASQUERADE 2>/dev/null || iptables -t nat -I POSTROUTING 1 -o "$VIF" -j MASQUERADE 2>>"$LOG"
      iptables -t mangle -C FORWARD -o "$VIF" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || iptables -t mangle -A FORWARD -o "$VIF" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>>"$LOG"
    fi
  else
    vpn_clean
  fi
}

build_in() {
  iptables -F HSIN
  while read KM KU; do
    [ -n "$KM" ] && iptables -A HSIN -i "$IF" -m mac --mac-source "$KM" -j DROP
  done < "$D/kick.db"
  if [ "$STRICT" = "1" ]; then
    while read M R rest; do
      [ -n "$M" ] && iptables -A HSIN -i "$IF" -m mac --mac-source "$M" -j RETURN
    done < "$D/devices.conf"
    iptables -A HSIN -i "$IF" -p udp --dport 67 -j RETURN
    iptables -A HSIN -i "$IF" -j DROP
  fi
}
strict_kick() {
  [ "$STRICT" = "1" ] || return 0
  while read m ip; do
    grep -q "^$m " "$D/devices.conf" && continue
    sh "$D/kick.sh" "$m" 0 >/dev/null 2>&1
  done < "$D/ipmap"
}

# ---- enganches en FORWARD / INPUT / nat ----
CH="HSDNS HSVPN HSBLK HSRATE HSSLOW HSACC HSDOM HSVPNA"
hooks_ok() {
  for c in $CH; do iptables -C FORWARD -j $c 2>/dev/null || return 1; done
  iptables -C INPUT -j HSDNS 2>/dev/null || return 1
  iptables -C INPUT -j HSIN 2>/dev/null || return 1
  for T in $TS; do $T -C FORWARD -i "$IF" -j HSFILTER 2>/dev/null || return 1; done
  return 0
}
hook_all() {
  for c in $CH; do while iptables -D FORWARD -j $c 2>/dev/null; do :; done; done
  while iptables -D INPUT -j HSDNS 2>/dev/null; do :; done
  while iptables -D INPUT -j HSIN 2>/dev/null; do :; done
  for T in $TS; do
    while $T -D FORWARD -i "$IF" -j HSFILTER 2>/dev/null; do :; done
  done
  for c in HSVPNA HSDOM HSACC HSSLOW HSRATE; do iptables -I FORWARD 1 -j $c; done
  for T in $TS; do $T -I FORWARD 1 -i "$IF" -j HSFILTER; done
  for c in HSBLK HSVPN HSDNS; do iptables -I FORWARD 1 -j $c; done
  iptables -I INPUT 1 -j HSDNS
  iptables -I INPUT 1 -j HSIN
}
agh_start() {
  [ "$AGH_AUTO" = "1" ] || return 0
  [ -x "$AGH_DIR/AdGuardHome" ] || return 0
  pgrep -f 'AdGuardHom[e]' >/dev/null 2>&1 && return 0
  (cd "$AGH_DIR" && nohup ./AdGuardHome -w "$AGH_DIR" >/dev/null 2>&1 &)
}

# ---- diagnostico: registro de errores en espanol (errors.log / diag.now) ----
dlog() {
  echo "$(date +%s)|$1|$2" >> "$D/errors.log"
  n=$(wc -l < "$D/errors.log" 2>/dev/null)
  if [ "${n:-0}" -gt 220 ]; then tail -n 150 "$D/errors.log" > "$D/errors.tmp" && mv -f "$D/errors.tmp" "$D/errors.log"; fi
}
pg() { ping -c 1 -W 2 "$@" >/dev/null 2>&1; }
nm_of() {
  n=$(grep -i "^$1 " "$D/names.db" 2>/dev/null | head -1 | cut -d' ' -f2-)
  if [ -n "$n" ]; then echo "$n ($1)"; else echo "$1"; fi
}
gw_of() {
  g=$(ip route show table wlan0 2>/dev/null | grep '^default' | head -1 | sed 's/.* via \([0-9.]*\).*/\1/')
  [ -z "$g" ] && g=$(ip route get 8.8.8.8 2>/dev/null | grep -o 'via [0-9.]*' | head -1 | cut -d' ' -f2)
  [ -z "$g" ] && g=$(getprop dhcp.wlan0.gateway)
  echo "$g"
}
diag_eval() {
  DCODE=OK; DLVL=V; DTXT="Todo bien: el A12 tiene internet y lo comparte."
  if ! ip link show "$IF" 2>/dev/null | grep -q "LOWER_UP"; then
    DCODE=HOTSPOT_OFF; DLVL=I; DTXT="El hotspot esta apagado, no se comparte internet."; return
  fi
  UPI=""
  ip -4 addr show wlan0 2>/dev/null | grep -q "inet " && UPI=wlan0
  if [ -z "$UPI" ]; then
    for i in $(ls /sys/class/net 2>/dev/null); do
      case "$i" in ccmni*|rmnet_data*|rmnet[0-9]*|seth_*)
        if ip -4 addr show "$i" 2>/dev/null | grep -q "inet "; then UPI="$i"; break; fi;;
      esac
    done
  fi
  if [ -z "$UPI" ]; then
    DCODE=NO_LINK; DLVL=R
    DTXT="El A12 se quedo sin conexion: el Wi-Fi del Starlink (wlan0) no tiene IP y no hay datos moviles. Causa probable: se perdio la senal del Starlink, el Starlink se reinicio o una app (por ejemplo la de mesh) corto el Wi-Fi. Prueba apagar y encender el Wi-Fi del A12."
    return
  fi
  if [ "$UPI" = "wlan0" ]; then
    G=$(gw_of)
    if [ -n "$G" ] && ! { pg -I wlan0 "$G" || pg -I wlan0 "$G"; }; then
      DCODE=NO_GW; DLVL=R
      DTXT="El A12 esta conectado al Wi-Fi pero no alcanza el router del Starlink ($G). Causa probable: senal muy debil, router saturado o el Starlink se esta reiniciando. Acerca el A12 al Starlink."
      return
    fi
  fi
  if ! { pg -I "$UPI" 8.8.8.8 || pg -I "$UPI" 1.1.1.1 || pg -I "$UPI" 8.8.8.8; }; then
    DCODE=NO_INET; DLVL=R
    DTXT="El A12 llega al router pero no hay salida a internet. Causa probable: el Starlink no tiene satelite (obstruccion, nube o reinicio) o su plan/cuenta esta suspendido. El fallo esta fuera del A12."
    return
  fi
  if [ "$VPN_ON" = "1" ]; then
    if ! ip link show "$VIF" >/dev/null 2>&1; then
      DCODE=NO_VPN; DLVL=R
      DTXT="La VPN esta activada en la app pero la interfaz $VIF no existe: la VPN no esta conectada. Con el interruptor de seguridad, los aparatos del hotspot se quedan sin internet. Conecta Proton VPN o apaga la VPN en la app."
      return
    fi
    if ! { pg -I "$VIF" 8.8.8.8 || pg -I "$VIF" 1.1.1.1; }; then
      DCODE=VPN_DEAD; DLVL=R
      DTXT="La VPN esta conectada ($VIF) pero no deja pasar trafico. Causa probable: servidor de Proton caido o conexion colgada. Reconecta la VPN o prueba otro servidor."
      return
    fi
  fi
  if ping -c 1 -W 3 www.google.com 2>&1 | grep -qi "unknown host\|bad address\|name or service\|not known"; then
    DCODE=NO_DNS; DLVL=R
    DTXT="Hay internet por IP pero no se resuelven nombres (DNS). Los aparatos veran paginas que no cargan. Causa probable: el DNS del Starlink o de la VPN no responde."
    return
  fi
  if [ "$(cat /proc/sys/net/ipv4/ip_forward 2>/dev/null)" != "1" ]; then
    DCODE=NO_FWD; DLVL=R
    DTXT="El A12 tiene internet pero tiene apagado el reenvio de paquetes (ip_forward=0): no pasa trafico a los aparatos. Apaga y enciende el hotspot."
    return
  fi
  if ! iptables -t nat -S 2>/dev/null | grep -q -e MASQUERADE -e SNAT; then
    DCODE=NO_NAT; DLVL=N
    DTXT="El A12 tiene internet pero no se ve la regla de NAT del hotspot (puede ser un falso aviso). Si los aparatos no navegan, apaga y enciende el hotspot."
    return
  fi
  if [ "$TRAFFIC_LOG" = "1" ] && ! daemon_alive; then
    DCODE=NO_DAEMON; DLVL=N
    DTXT="El servicio de registro de trafico (DNS de la app) no responde. La app quita la redireccion del DNS para que los aparatos no pierdan internet."
    return
  fi
}
# ---- portal cautivo: aviso "No tienes internet" cuando el A12 se queda sin internet ----
portal_ip() { ip -4 addr show "$IF" 2>/dev/null | grep -o 'inet [0-9.]*' | head -1 | cut -d' ' -f2; }
portal_start() {
  PIP=$(portal_ip)
  [ -n "$PIP" ] || return 1
  if ! pgrep -f 'roottem.Porta[l]' >/dev/null 2>&1; then
    PAPK=$(pm path com.claude.roottem 2>/dev/null | head -1 | cut -d: -f2)
    [ -f "$PAPK" ] || return 1
    (CLASSPATH="$PAPK" nohup app_process /system/bin com.claude.roottem.Portal "$PIP" 8099 8053 >>"$D/portal.out" 2>&1 &)
    sleep 1
  fi
  iptables -t nat -N HSPORTAL 2>/dev/null; iptables -t nat -F HSPORTAL
  iptables -t nat -A HSPORTAL -i "$IF" -p udp --dport 53 -j REDIRECT --to-ports 8053
  iptables -t nat -A HSPORTAL -i "$IF" -p tcp --dport 80 -j REDIRECT --to-ports 8099
  while iptables -t nat -D PREROUTING -j HSPORTAL 2>/dev/null; do :; done
  iptables -t nat -I PREROUTING 1 -j HSPORTAL
  iptables -N HSPORTF 2>/dev/null; iptables -F HSPORTF
  iptables -A HSPORTF -i "$IF" -p tcp --dport 443 -j REJECT --reject-with tcp-reset
  iptables -A HSPORTF -i "$IF" -p tcp --dport 853 -j REJECT --reject-with tcp-reset
  iptables -A HSPORTF -i "$IF" -p tcp --dport 53 -j REJECT --reject-with tcp-reset
  iptables -A HSPORTF -i "$IF" -p udp --dport 443 -j REJECT --reject-with icmp-port-unreachable
  while iptables -D FORWARD -j HSPORTF 2>/dev/null; do :; done
  iptables -I FORWARD 1 -j HSPORTF
  [ -f "$D/portal.on" ] || date +%s > "$D/portal.on"
  return 0
}
portal_stop() {
  while iptables -t nat -D PREROUTING -j HSPORTAL 2>/dev/null; do :; done
  iptables -t nat -F HSPORTAL 2>/dev/null; iptables -t nat -X HSPORTAL 2>/dev/null
  while iptables -D FORWARD -j HSPORTF 2>/dev/null; do :; done
  iptables -F HSPORTF 2>/dev/null; iptables -X HSPORTF 2>/dev/null
  pkill -f 'roottem.Porta[l]' 2>/dev/null
  rm -f "$D/portal.on"
}

diag_loop() {
  [ "$NOW" = "now" ] || sleep 25
  PC=OK; CC=0; LASTLOG=OK; BADSINCE=0; UNKS=""; DROPP=0; UQ=0; NETBAD0=0; PACT=0; GOODC=0
  portal_stop
  BLKP=$(cat "$D/blocked" 2>/dev/null)
  while true; do
    load
    diag_eval
    NT=$(date +%s)
    echo "$NT|$DLVL|$DTXT" > "$D/diag.now"
    # portal cautivo
    BADNET=0
    case "$DCODE" in NO_LINK|NO_GW|NO_INET|NO_VPN|VPN_DEAD|NO_DNS) BADNET=1;; esac
    if [ "$BADNET" = "1" ]; then [ "$NETBAD0" -eq 0 ] && NETBAD0=$NT; else NETBAD0=0; fi
    PTEST=0
    if [ -f "$D/portal.test" ]; then
      read PU < "$D/portal.test"
      case "$PU" in ''|*[!0-9]*) PU=0;; esac
      if [ "$NT" -lt "$PU" ]; then PTEST=1; else rm -f "$D/portal.test"; fi
    fi
    PWANT=0
    [ "$PTEST" = "1" ] && PWANT=1
    if [ "$PORTAL" = "1" ] && [ "$BADNET" = "1" ] && [ "$NETBAD0" -gt 0 ] && [ $((NT-NETBAD0)) -ge 60 ]; then PWANT=1; fi
    if [ "$PWANT" = "1" ]; then
      GOODC=0
      if portal_start; then
        if [ "$PACT" = "0" ]; then
          PACT=1
          if [ "$PTEST" = "1" ]; then dlog N "Portal cautivo activado (prueba de 60 segundos): los aparatos conectados veran el aviso \"No tienes internet en este momento\"."
          else dlog N "Portal cautivo activado: el A12 lleva mas de 1 minuto sin internet y los aparatos conectados veran el aviso \"No tienes internet en este momento\"."; fi
        fi
      fi
    elif [ "$PACT" = "1" ]; then
      GOODC=$((GOODC+1))
      if [ "$GOODC" -ge 2 ]; then portal_stop; PACT=0; dlog V "Portal cautivo desactivado: ya no hace falta."; fi
    fi
    if [ "$DCODE" = "$PC" ]; then CC=$((CC+1)); else PC="$DCODE"; CC=1; fi
    if [ "$CC" -ge 2 ] && [ "$DCODE" != "$LASTLOG" ]; then
      case "$DCODE" in
        OK)
          case "$LASTLOG" in HOTSPOT_OFF) ;; *)
            dur=$((NT-BADSINCE)); if [ "$dur" -ge 120 ]; then dt="$((dur/60)) min"; else dt="$dur s"; fi
            dlog V "Internet restablecido. Estuvo cortado unos $dt.";; esac;;
        HOTSPOT_OFF) ;;
        *)
          case "$LASTLOG" in OK|HOTSPOT_OFF) BADSINCE=$NT;; esac
          dlog "$DLVL" "$DTXT";;
      esac
      LASTLOG="$DCODE"
    fi
    # aparatos cortados por la app (apagado, horario, plan vencido, sin datos, expulsado)
    BLKN=$(cat "$D/blocked" 2>/dev/null)
    if [ "$BLKN" != "$BLKP" ]; then
      echo "$BLKN" | while read bm br; do
        [ -z "$bm" ] && continue
        echo "$BLKP" | grep -q "^$bm $br\$" && continue
        case "$br" in
          off) t="se le apago el internet a mano";;
          horario) t="esta fuera de su horario de conexion";;
          vencido) t="su plan de datos vencio";;
          cuota) t="gasto todos sus datos";;
          expulsado) t="fue expulsado temporalmente";;
          *) t="la app le corto el internet";;
        esac
        dlog N "$(nm_of "$bm") sin internet: $t. No es un fallo, lo decide la configuracion de la app."
      done
      echo "$BLKP" | while read bm br; do
        [ -z "$bm" ] && continue
        echo "$BLKN" | grep -q "^$bm " && continue
        dlog V "$(nm_of "$bm") volvio a tener internet."
      done
      BLKP="$BLKN"
    fi
    # aparatos no registrados que intentan salir (MAC aleatoria o aparato nuevo)
    set -- $(iptables -L HSFILTER -n -v -x 2>/dev/null | grep ' DROP ' | tail -1)
    DR=${1:-0}; case "$DR" in ''|*[!0-9]*) DR=0;; esac
    DD=$((DR-DROPP)); [ "$DD" -lt 0 ] && DD=$DR
    DROPP=$DR
    UNKN=""
    if [ "$DD" -gt 20 ]; then
      for m in $(ip neigh show dev "$IF" 2>/dev/null | grep -v -e FAILED -e INCOMPLETE | grep -o 'lladdr [0-9a-fA-F:]*' | cut -d' ' -f2 | tr 'A-Z' 'a-z' | sort -u); do
        grep -qi "^$m " "$D/devices.conf" 2>/dev/null && continue
        c=$(echo "$m" | cut -c2)
        case "$c" in 2|6|a|e) UNKN="$UNKN $m(MAC aleatoria)";; *) UNKN="$UNKN $m";; esac
      done
    fi
    if [ -n "$UNKN" ]; then
      if [ "$UNKN" != "$UNKS" ]; then
        dlog R "Se esta bloqueando el internet de aparatos que no estan en la lista blanca:$UNKN. Causa probable: el aparato usa MAC aleatoria o es nuevo. Ponle MAC del telefono en su Wi-Fi y dale permiso desde el historial."
        UNKS="$UNKN"
      fi
      UQ=0
    else
      UQ=$((UQ+1)); [ "$UQ" -ge 3 ] && UNKS=""
    fi
    sleep 10
  done
}


# ---------- Conexión persistente (WiFi guardadas, datos móviles, uso de datos) ----------

mob_iface() {
  for i in $(ls /sys/class/net 2>/dev/null); do
    case "$i" in ccmni*|rmnet_data*|rmnet[0-9]*|seth_*)
      if ip -4 addr show "$i" 2>/dev/null | grep -q "inet "; then echo "$i"; return; fi;;
    esac
  done
}

wifi_ssid() {
  wpa_cli -i wlan0 status 2>/dev/null | sed -n 's/^ssid=//p' | head -1
}

# Coincide la MAYUSCULA/minúscula tal cual: compara la última columna (ssid) de
# cada línea de `wpa_cli scan_results` con el nombre dado.
scan_has() {
  echo "$SCAN_CACHE" | awk -F'\t' -v s="$1" 'NF>=5 { out=$5; for(i=6;i<=NF;i++) out=out"\t"$i; if (out==s) { print "y"; exit } }'
}

wifi_connect() {
  SSIDQ="$1"; PASSQ="$2"; SECQ="$3"
  case "$SECQ" in
    0) cmd wifi connect-network "$SSIDQ" open >/dev/null 2>&1 ;;
    2) cmd wifi connect-network "$SSIDQ" wpa3 "$PASSQ" >/dev/null 2>&1 ;;
    *) cmd wifi connect-network "$SSIDQ" wpa2 "$PASSQ" >/dev/null 2>&1 ;;
  esac
}

# Mapa aproximado de "preferred_network_mode" (varía según fabricante/baseband;
# no funciona en todos los teléfonos). 1=solo 2G, 0=preferir 3G, 11=solo 4G, 9=automático.
mob_mode_code() {
  case "$1" in 2g) echo 1;; 3g) echo 0;; 4g) echo 11;; *) echo 9;; esac
}

# Interruptor de la señal móvil cada SIG_SEC segundos, para el problema de
# conexión en Cuba. Se detiene solo si cambian los ajustes o si vuelve una WiFi.
sig_cycle() {
  while true; do
    load
    [ "$1" = "manual" ] && [ "$SIG_MODE" != "1" ] && return
    [ "$1" = "manual" ] && [ "$(cat "$D/sigcycle.conf" 2>/dev/null)" != "1" ] && return
    [ "$1" = "auto" ] && [ "$SIG_MODE" != "2" ] && return
    [ "$1" = "auto" ] && ip -4 addr show wlan0 2>/dev/null | grep -q "inet " && return
    svc data disable >/dev/null 2>&1
    sleep "$SIG_SEC"
    load
    [ "$1" = "manual" ] && { [ "$SIG_MODE" != "1" ] || [ "$(cat "$D/sigcycle.conf" 2>/dev/null)" != "1" ]; } && { svc data enable >/dev/null 2>&1; return; }
    [ "$1" = "auto" ] && [ "$SIG_MODE" != "2" ] && { svc data enable >/dev/null 2>&1; return; }
    svc data enable >/dev/null 2>&1
    sleep "$SIG_SEC"
  done
}

build_mob() {
  iptables -F HSMOB 2>/dev/null
  MI=$(mob_iface)
  [ -n "$MI" ] && [ "$MOB_DOWN_KB" -gt 0 ] 2>/dev/null && \
    iptables -A HSMOB -i "$MI" -m hashlimit --hashlimit-name mobdown --hashlimit-mode dstip \
      --hashlimit-above "${MOB_DOWN_KB}kb/s" --hashlimit-burst "${MOB_DOWN_KB}kb" -j DROP
  iptables -C INPUT -j HSMOB 2>/dev/null || iptables -I INPUT 1 -j HSMOB 2>>"$LOG"
}

# "Uso de datos": con el candado puesto, solo los dominios de lockdown.conf
# pueden usar datos móviles (con LOCKDOWN_RATE compartido); todo lo demás por
# datos móviles se corta. Tiene prioridad total: va el primero de OUTPUT y FORWARD.
build_lockdown() {
  iptables -F HSLOCK 2>/dev/null
  if [ "$LOCKDOWN_ON" = "1" ]; then
    MI=$(mob_iface)
    if [ -n "$MI" ]; then
      if [ -s "$D/lockdown.ips" ]; then
        while read dom ip; do
          [ -z "$ip" ] && continue
          if [ "$LOCKDOWN_RATE" -gt 0 ] 2>/dev/null; then
            iptables -A HSLOCK -o "$MI" -d "$ip" -m hashlimit --hashlimit-name lkd --hashlimit-mode dstip --hashlimit-above "${LOCKDOWN_RATE}kb/s" --hashlimit-burst "${LOCKDOWN_RATE}kb" -j DROP
            iptables -A HSLOCK -i "$MI" -s "$ip" -m hashlimit --hashlimit-name lku --hashlimit-mode srcip --hashlimit-above "${LOCKDOWN_RATE}kb/s" --hashlimit-burst "${LOCKDOWN_RATE}kb" -j DROP
          fi
          iptables -A HSLOCK -o "$MI" -d "$ip" -j RETURN
          iptables -A HSLOCK -i "$MI" -s "$ip" -j RETURN
        done < "$D/lockdown.ips"
      fi
      iptables -A HSLOCK -o "$MI" -j DROP
      iptables -A HSLOCK -i "$MI" -j DROP
    fi
  fi
  iptables -C OUTPUT -j HSLOCK 2>/dev/null || iptables -I OUTPUT 1 -j HSLOCK 2>>"$LOG"
  iptables -C FORWARD -j HSLOCK 2>/dev/null || iptables -I FORWARD 1 -j HSLOCK 2>>"$LOG"
}

smart_speed() {
  [ "$SMART_ON" = "1" ] || { : > "$D/smartlive.conf"; return; }
  POOL=${SMART_POOL_KB:-2500}
  OVER=$(cat "$D/smartover.conf" 2>/dev/null)
  NOW=$(date +%s)
  : > "$D/smartlive.conf.new"
  MACS=""
  for m in $(ip neigh show dev "$IF" 2>/dev/null | grep -v -e FAILED -e INCOMPLETE | grep -o 'lladdr [0-9a-fA-F:]*' | cut -d' ' -f2 | tr 'A-Z' 'a-z' | sort -u); do
    grep -qi "^$m " "$D/devices.conf" 2>/dev/null || continue
    echo "$OVER" | grep -qxi "$m" && continue
    MACS="$MACS $m"
  done
  N=0; for m in $MACS; do N=$((N+1)); done
  [ "$N" -eq 0 ] && { mv "$D/smartlive.conf.new" "$D/smartlive.conf"; return; }
  BASE=$((POOL/N))
  [ "$BASE" -lt 10 ] && BASE=10
  ACTIVE=""; IDLE=""
  for m in $MACS; do
    ip=$(ipof "$m"); [ -z "$ip" ] && { IDLE="$IDLE $m"; continue; }
    by=$(iptables -L HSACC -n -v -x 2>/dev/null | awk -v a="$ip" '($8==a||$9==a){s+=$2} END{print s+0}')
    prev=$(grep -m1 "^$m " "$D/smartprev.db" 2>/dev/null | awk '{print $2}')
    [ -z "$prev" ] && prev=0
    delta=$((by-prev))
    [ "$delta" -lt 0 ] && delta=0
    echo "$m $by" >> "$D/smartprev.db.new"
    # mas de ~2.5 KB/s sostenidos en el intervalo (8 s) cuenta como aparato activo
    if [ "$delta" -gt 20000 ]; then ACTIVE="$ACTIVE $m"; else IDLE="$IDLE $m"; fi
  done
  NA=0; for m in $ACTIVE; do NA=$((NA+1)); done
  if [ "$NA" -gt 0 ]; then ASHARE=$((POOL/NA)); else ASHARE=$BASE; fi
  [ "$ASHARE" -lt 10 ] && ASHARE=10
  IRATE=$((BASE*3)); [ "$IRATE" -gt "$POOL" ] && IRATE=$POOL
  for m in $ACTIVE; do echo "$m $ASHARE" >> "$D/smartlive.conf.new"; done
  for m in $IDLE; do echo "$m $IRATE" >> "$D/smartlive.conf.new"; done
  mv "$D/smartlive.conf.new" "$D/smartlive.conf"
  mv "$D/smartprev.db.new" "$D/smartprev.db" 2>/dev/null
  build_rate
}
net_manager() {
  [ "$NOW" = "now" ] || sleep 15
  WCNT=0; PMOBK=""; PLOCK=""; PMODE=""
  while true; do
    load
    iptables -N HSMOB 2>/dev/null
    iptables -N HSLOCK 2>/dev/null
    UP=ninguno; SSID=-
    if ip -4 addr show wlan0 2>/dev/null | grep -q "inet "; then UP=wifi; SSID=$(wifi_ssid); [ -z "$SSID" ] && SSID=-; fi
    [ "$UP" = "ninguno" ] && [ -n "$(mob_iface)" ] && UP=movil
    DATAON=0
    dumpsys telephony.registry 2>/dev/null | grep -qi "mDataConnectionState=2" && DATAON=1

    if [ "$PWIFI_ON" = "1" ] && [ -s "$D/wifinets.conf" ]; then
      WCNT=$((WCNT+1))
      [ $((WCNT % 4)) -eq 1 ] && wpa_cli -i wlan0 scan >/dev/null 2>&1
      SCAN_CACHE=$(wpa_cli -i wlan0 scan_results 2>/dev/null)
      DSSID=""; DPASS=""; DSEC=1; DTIER=9; DECSSID=""; DECPASS=""; DECSEC=1
      while IFS="$(printf '\t')" read -r nssid npass nsec ntier ndec; do
        [ -z "$nssid" ] && continue
        [ -z "$(scan_has "$nssid")" ] && continue
        if [ "$ndec" = "1" ]; then DECSSID="$nssid"; DECPASS="$npass"; DECSEC="$nsec"; fi
        if [ "$ntier" -lt "$DTIER" ] 2>/dev/null; then DSSID="$nssid"; DPASS="$npass"; DSEC="$nsec"; DTIER="$ntier"; fi
      done < "$D/wifinets.conf"
      if [ -n "$DECSSID" ]; then DSSID="$DECSSID"; DPASS="$DECPASS"; DSEC="$DECSEC"; fi
      if [ -n "$DSSID" ] && [ "$DSSID" != "$SSID" ]; then
        dlog V "Conexion persistente: cambiando el WiFi a \"$DSSID\"."
        wifi_connect "$DSSID" "$DPASS" "$DSEC"
      fi
      if [ -z "$DSSID" ] && [ "$MOB_FALLBACK" = "1" ]; then
        svc data enable >/dev/null 2>&1
        MC=$(mob_mode_code "$MOB_MODE")
        if [ "$MC" != "$PMODE" ]; then
          settings put global preferred_network_mode "$MC" >/dev/null 2>&1
          settings put global preferred_network_mode1 "$MC" >/dev/null 2>&1
          PMODE="$MC"
        fi
      fi
    fi

    if [ "$SIG_MODE" = "1" ] && [ "$(cat "$D/sigcycle.conf" 2>/dev/null)" = "1" ]; then
      sig_cycle manual
    elif [ "$SIG_MODE" = "2" ] && [ "$UP" != "wifi" ]; then
      sig_cycle auto
    fi

    [ "$MOB_DOWN_KB" != "$PMOBK" ] && { build_mob; PMOBK="$MOB_DOWN_KB"; }
    SNOW=$(sig "$D/lockdown.ips" "$D/settings.conf")
    [ "$SNOW" != "$PLOCK" ] && { build_lockdown; PLOCK="$SNOW"; }

    smart_speed

    echo "$(date +%s)|$UP|$SSID|$DATAON" > "$D/wifi.state"
    sleep 8
  done
}

cycle() {
  for T in $TS; do $T -N HSFILTER 2>/dev/null; done
  for c in $CH HSIN HSDNSQ; do iptables -N $c 2>/dev/null; done
  iptables -t nat -N HSDNSNAT 2>/dev/null
  for f in usage.db ipmap blocked devices.conf domains.conf devdom.conf allow.conf allow.ips allowrate.conf bypass.conf bypass.ips slow.conf slowd.conf slow.ips sniblock.conf kick.db names.db seen.db netday.db wifinets.conf lockdown.conf lockdown.ips sigcycle.conf smartover.conf smartlive.conf smartprev.db; do touch "$D/$f"; done
  S_ALLOW=$(sig "$D/allow.conf" "$D/bypass.conf" "$D/slowd.conf" "$D/lockdown.conf")
  if [ "$S_ALLOW" != "$P_ALLOW" ] || [ $((CNT % 30)) -eq 0 ]; then
    resolve_all >/dev/null 2>&1 &
    P_ALLOW="$S_ALLOW"
  fi
  [ $((CNT % 3)) -eq 0 ] && collect_names >/dev/null 2>&1 &
  CNT=$((CNT+1))
  read_acc
  resolve_ips
  record_seen
  policy_check
  S_CONF=$(sig "$D/settings.conf" "$D/devices.conf" "$D/domains.conf" "$D/devdom.conf" "$D/allow.ips" "$D/allowrate.conf" "$D/bypass.ips" "$D/slow.conf" "$D/slow.ips" "$D/sniblock.conf")
  S_IN=$(sig "$D/kick.db" "$D/devices.conf" "$D/settings.conf")
  S_BYP=$(sig "$D/bypass.ips" "$D/ipmap" "$D/devices.conf" "$D/settings.conf")
  S_NET=$(sig "$D/ipmap" "$D/devices.conf" "$D/settings.conf")
  S_BLK=$(sig "$D/blocked" "$D/ipmap" "$D/allow.ips" "$D/allowrate.conf" "$D/settings.conf" "$D/devices.conf")
  FIX=""
  if ! hooks_ok; then FIX=1; P_CONF=""; P_NET=""; P_BLK=""; P_IN=""; P_NAT=""; fi
  if [ "$S_CONF" != "$P_CONF" ]; then
    build_filter 2>>"$LOG"; build_dns 2>>"$LOG"; build_vpn_chain 2>>"$LOG"; build_sni 2>>"$LOG"; build_slow 2>>"$LOG"
    P_CONF="$S_CONF"; P_NET=""; P_BLK=""
  fi
  [ "$S_NET" != "$P_NET" ] && { build_rate 2>>"$LOG"; P_NET="$S_NET"; }
  [ "$S_BLK" != "$P_BLK" ] && { build_blk 2>>"$LOG"; P_BLK="$S_BLK"; }
  [ "$S_IN" != "$P_IN" ] && { build_in 2>>"$LOG"; P_IN="$S_IN"; }
  [ -n "$FIX" ] && hook_all 2>>"$LOG"
  iptables -t nat -C PREROUTING -j HSDNSNAT 2>/dev/null || iptables -t nat -I PREROUTING 1 -j HSDNSNAT 2>>"$LOG"
  if [ "$CM_OK" = "1" ]; then
    iptables -t mangle -N HSSNI 2>/dev/null
    iptables -t mangle -C FORWARD -i "$IF" -j HSSNI 2>/dev/null || iptables -t mangle -I FORWARD 1 -i "$IF" -j HSSNI 2>>"$LOG"
  fi
  daemon_ensure
  DA=0; daemon_alive && DA=1
  S_NAT="$TRAFFIC_LOG$DA$REDIR_DNS$REDIR_PORT$TRAF_PORT$IF"
  [ "$S_NAT" != "$P_NAT" ] && { build_nat 2>>"$LOG"; P_NAT="$S_NAT"; }
  vpn_routes
  if [ "$VPN_ON" = "1" ] && [ "$S_BYP" != "$P_BYP" ]; then build_bypass 2>>"$LOG"; build_vpn_chain 2>>"$LOG"; P_BYP="$S_BYP"; fi
  [ $((CNT % 2)) -eq 0 ] && strict_kick
  net_sample 2>>"$LOG"
  agh_start
}

main() {
  while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 5; done
  [ "$NOW" = "now" ] || sleep 20
  TS=iptables
  ip6tables -S FORWARD >/dev/null 2>&1 && TS="iptables ip6tables"
  load
  probe
  diag_loop &
  net_manager &
  while true; do
    load
    cycle
    sleep 10
  done
}
main >/dev/null 2>&1 &
