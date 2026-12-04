#!/bin/sh
# Basit yük üreteci: her saniye RATE kadar paralel POST /trades/random.
# Kubernetes'te ConfigMap'ten, compose'da volume'dan çalışır.
TARGET="${TARGET:-http://trade-service:8080}"
RATE="${RATE:-20}"

until curl -sf -o /dev/null -X POST "$TARGET/trades/random"; do
  echo "trade-service bekleniyor..."
  sleep 3
done
echo "yük başlıyor: saniyede $RATE trade -> $TARGET"

while true; do
  i=0
  while [ "$i" -lt "$RATE" ]; do
    curl -s -o /dev/null -X POST "$TARGET/trades/random" &
    i=$((i + 1))
  done
  wait
  sleep 1
done
