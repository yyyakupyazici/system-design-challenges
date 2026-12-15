#!/usr/bin/env bash
# Uygulamayı gerçek bir süreç olarak başlatır, uzun bir istek ve bir fiyat isteği gönderir, sonra SIGTERM yollar.
# Kapanış günlüğü ([shutdown-journal] satırları) adımların sırasını ve sürelerini gösterir.
#
#   ./scripts/shutdown-demo.sh            # graceful (varsayılan)
#   ./scripts/shutdown-demo.sh immediate  # karşılaştırma
set -euo pipefail

MODE="${1:-graceful}"
PORT="${PORT:-18080}"
# Sahte fiyat servisinde SLOW- sembolünün bekleme süresi. Varsayılan 30s: kapanış bütçesini aşmayı gösterir.
SLOW_DELAY="${SLOW_DELAY:-30s}"
cd "$(dirname "$0")/../app"

if ! ls target/spring-thread-shutdown-lab-*.jar >/dev/null 2>&1; then
  mvn -q -B -DskipTests package
fi
JAR=$(ls target/spring-thread-shutdown-lab-*.jar | head -1)
LOG=$(mktemp)

java -jar "$JAR" --server.port="$PORT" --server.shutdown="$MODE" --lab.scheduling.enabled=false --fake-price-service.slow-delay="$SLOW_DELAY" >"$LOG" 2>&1 &
APP_PID=$!
trap 'kill -9 $APP_PID 2>/dev/null || true; rm -f "$LOG"' EXIT

for _ in $(seq 1 60); do
  curl -sf "http://localhost:$PORT/actuator/health/readiness" >/dev/null 2>&1 && break
  sleep 0.5
done
echo "uygulama hazır (pid $APP_PID, server.shutdown=$MODE, SLOW_DELAY=$SLOW_DELAY)"

curl -s -o /dev/null -w "uzun istek     → HTTP %{http_code} (%{time_total} sn)\n" "http://localhost:$PORT/api/slow?ms=3000" &
SLOW=$!
curl -s -o /dev/null -w "fiyat isteği   → HTTP %{http_code} (%{time_total} sn)\n" "http://localhost:$PORT/api/prices?symbols=BTC,ETH,SLOW-XRP" &
PRICES=$!
sleep 1

echo "SIGTERM gönderiliyor..."
START=$(date +%s%N)
kill -TERM "$APP_PID"
wait "$SLOW" || echo "uzun istek     → bağlantı kesildi"
wait "$PRICES" || echo "fiyat isteği   → bağlantı kesildi"
wait "$APP_PID" || true
echo "süreç $(( ($(date +%s%N) - START) / 1000000 )) ms içinde kapandı"
echo
echo "--- kapanış günlüğü ---"
grep -E "\[shutdown-journal\]|GracefulShutdown|Graceful shutdown" "$LOG" \
  | sed -E -e 's/^.*\[shutdown-journal\] /  /' -e 's/^.*GracefulShutdown *: /  tomcat: /'
