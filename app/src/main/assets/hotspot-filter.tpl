#!/system/bin/sh
# Generado por Root-tem @VERSION@. No editar a mano: se regenera desde la app.
MACS="@MACS@"
IF=@IF@
RATE=@RATE@
BURST=@BURST@
USE_RATE=@USE_RATE@
NOW="$1"
TS=iptables
ip6tables -S FORWARD >/dev/null 2>&1 && TS="iptables ip6tables"
rules() {
  T=$1
  $T -N HSFILTER 2>/dev/null
  $T -F HSFILTER
  for M in $MACS; do $T -A HSFILTER -m mac --mac-source $M -j RETURN; done
  $T -A HSFILTER -j DROP
  $T -N HSRATE 2>/dev/null
  $T -F HSRATE
  if [ "$USE_RATE" = "1" ]; then
    $T -A HSRATE -i $IF -m hashlimit --hashlimit-name up_$T --hashlimit-mode srcip --hashlimit-above $RATE --hashlimit-burst $BURST -j DROP
    $T -A HSRATE -o $IF -m hashlimit --hashlimit-name down_$T --hashlimit-mode dstip --hashlimit-above $RATE --hashlimit-burst $BURST -j DROP
  fi
  $T -C FORWARD -j HSRATE 2>/dev/null || $T -I FORWARD 1 -j HSRATE
  $T -C FORWARD -i $IF -j HSFILTER 2>/dev/null || $T -I FORWARD 1 -i $IF -j HSFILTER
}
ok() {
  for T in $TS; do
    $T -C FORWARD -i $IF -j HSFILTER 2>/dev/null || return 1
    $T -C FORWARD -j HSRATE 2>/dev/null || return 1
  done
  return 0
}
loop() {
  while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 5; done
  [ "$NOW" = "now" ] || sleep 20
  while true; do
    ok || for T in $TS; do rules $T; done
    sleep 10
  done
}
loop >/dev/null 2>&1 &
