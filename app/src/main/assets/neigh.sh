#!/system/bin/sh
ip neigh show dev "$1" 2>&1
