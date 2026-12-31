# Copyright 2026 mmkaya-ui / Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written permission, see LICENSE.
# Runs on the phone as one app: <mark> <port> <rounds> <domain> <number>. Each round sends all the kinds of traffic an
# app can send. The mark is in every name, the port and the number are in every packet, so that each can be traced.
i=0
while [ $i -lt $3 ]; do
  n=$1-$i.$4
  (printf "GET / HTTP/1.1\r\nHost: $n\r\n\r\n" | timeout 4 nc -w 3 $n $2) >/dev/null 2>&1 &
  (printf "GET / HTTP/1.1\r\nHost: $1-six\r\n\r\n" | timeout 4 nc -w 3 2001:db8:2::$5 $2) >/dev/null 2>&1 &
  (echo $1 | timeout 2 nc -u -w 1 198.51.100.10 $2) >/dev/null 2>&1 &
  timeout 2 ping -c 1 -W 1 -s $2 198.51.100.$5 >/dev/null 2>&1 &
  i=$((i + 1))
  sleep 0.25
done
wait
