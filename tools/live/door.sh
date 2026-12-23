#!/bin/bash
# Opens the live Mac's door: the server (signed requests only) behind a tunnel, and does not leave before the tunnel's name
# is known to the world (a new tunnel's name sometimes never comes: then another one is made). Writes out/address.txt.
nohup python3 tools/live/server.py 7777 > /tmp/server.log 2>&1 &
mkdir -p out
for n in 1 2 3 4 5; do
  P=http2
  nohup cloudflared tunnel --no-autoupdate --protocol $P --url http://127.0.0.1:7777 > /tmp/tunnel.log 2>&1 &
  T=$!
  U=
  for i in $(seq 1 30); do U=$(grep -oE "https://[a-z0-9-]+\.trycloudflare\.com" /tmp/tunnel.log | head -1); [ -n "$U" ] && break; sleep 1; done
  H=${U#https://}
  if [ -n "$H" ]; then
    # (asked of a name server that nobody has asked yet: a "no such name" is remembered)
    for i in $(seq 1 12); do
      sleep 4
      IP=$(curl -s -m 8 "https://dns.google/resolve?name=$H&type=A" | grep -oE '"data":"[0-9.]+"' | head -1 | cut -d'"' -f4)
      # (the name not published: the same machines answer for it at their own address)
      [ -z "$IP" ] && IP=$(curl -s -m 8 "https://dns.google/resolve?name=trycloudflare.com&type=A" | grep -oE '"data":"[0-9.]+"' | head -1 | cut -d'"' -f4)
      if [ -n "$IP" ]; then
        C=$(curl -s -m 10 -o /dev/null -w '%{http_code}' --resolve "$H:443:$IP" "$U/")
        echo "try $n ($P): $C"
        case "$C" in 000|5*) ;; *) echo "$U" > out/address.txt; exit 0;; esac
      fi
    done
  fi
  echo "try $n ($P): no way in"; tail -4 /tmp/tunnel.log
  kill $T 2>/dev/null
done
exit 1
