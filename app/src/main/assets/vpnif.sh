#!/system/bin/sh
ip -br link 2>/dev/null | grep -E '^(tun|wg|ppp|ipsec|tap|proton|utun)' | cut -d' ' -f1
