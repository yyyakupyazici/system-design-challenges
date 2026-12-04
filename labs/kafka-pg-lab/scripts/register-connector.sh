#!/bin/sh
# Debezium outbox connector'unu kaydeder (varsa dokunmaz).
CONNECT_URL="${CONNECT_URL:-http://connect:8083}"

until curl -sf "$CONNECT_URL/connectors" >/dev/null; do
  echo "Kafka Connect bekleniyor..."
  sleep 3
done

if curl -sf "$CONNECT_URL/connectors/outbox-connector" >/dev/null; then
  echo "connector zaten kayıtlı"
  exit 0
fi

# Outbox tabloları servislerin Flyway migration'ıyla oluşuyor; onlar hazır olmadan kayıt başarısız olur
until curl -s -X POST -H 'Content-Type: application/json' --data @/outbox-connector.json \
      "$CONNECT_URL/connectors" | grep -q '"name":"outbox-connector"'; do
  echo "kayıt başarısız (outbox tabloları henüz yok olabilir), tekrar deneniyor..."
  sleep 5
done
echo "connector kaydedildi"
