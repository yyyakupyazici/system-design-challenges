#!/usr/bin/env bash
# Kafka + PostgreSQL lab: tek düğümlü Kafka (KRaft) ve PostgreSQL, Docker olmadan.
#   lab.sh up | down | clean | status
set -euo pipefail
KAFKA_VERSION="${KAFKA_VERSION:-4.3.2}"
BIN="${LAB_BIN:-$HOME/lab-bin}"
KAFKA_HOME="$BIN/kafka_2.13-$KAFKA_VERSION"
DATA="${LAB_DATA:-/var/tmp/kafkapglab}"
PG_USER="${PG_USER:-postgres}"
PG_BIN="${PG_BIN:-/usr/lib/postgresql/16/bin}"
KAFKA_PORT=19092; CTRL_PORT=19093; PG_PORT=5521

kafka_install() {
  [ -x "$KAFKA_HOME/bin/kafka-server-start.sh" ] && return
  mkdir -p "$BIN"
  curl -sSfL "https://downloads.apache.org/kafka/$KAFKA_VERSION/kafka_2.13-$KAFKA_VERSION.tgz" | tar xz -C "$BIN"
}

kafka_up() {
  kafka_install
  mkdir -p "$DATA/kafka"
  cat > "$DATA/kafka/server.properties" <<P
process.roles=broker,controller
node.id=1
controller.quorum.bootstrap.servers=localhost:$CTRL_PORT
listeners=PLAINTEXT://localhost:$KAFKA_PORT,CONTROLLER://localhost:$CTRL_PORT
advertised.listeners=PLAINTEXT://localhost:$KAFKA_PORT
controller.listener.names=CONTROLLER
listener.security.protocol.map=PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT
log.dirs=$DATA/kafka/logs
num.partitions=12
offsets.topic.replication.factor=1
transaction.state.log.replication.factor=1
transaction.state.log.min.isr=1
group.initial.rebalance.delay.ms=0
P
  if [ ! -f "$DATA/kafka/logs/meta.properties" ]; then
    "$KAFKA_HOME/bin/kafka-storage.sh" format --standalone -t "$("$KAFKA_HOME/bin/kafka-storage.sh" random-uuid)" \
      -c "$DATA/kafka/server.properties" >/dev/null
  fi
  KAFKA_HEAP_OPTS="-Xmx1g -Xms1g" nohup "$KAFKA_HOME/bin/kafka-server-start.sh" "$DATA/kafka/server.properties" \
    > "$DATA/kafka/server.log" 2>&1 &
  echo $! > "$DATA/kafka/pid"
  for _ in $(seq 60); do
    "$KAFKA_HOME/bin/kafka-topics.sh" --bootstrap-server localhost:$KAFKA_PORT --list >/dev/null 2>&1 && { echo "kafka: localhost:$KAFKA_PORT"; return; }
    sleep 1
  done
  echo "kafka açılmadı, bkz. $DATA/kafka/server.log" >&2; exit 1
}

as_pg() {   # PostgreSQL root olarak çalışmaz
  if [ "$(id -un)" = "$PG_USER" ]; then bash -c "$1"; else su "$PG_USER" -s /bin/bash -c "$1"; fi
}

pg_up() {
  local d="$DATA/pg"
  if [ ! -f "$d/PG_VERSION" ]; then
    mkdir -p "$d"; chown "$PG_USER" "$d" "$DATA"
    as_pg "$PG_BIN/initdb -D $d -U postgres --auth=trust >/dev/null"
    as_pg "cat >> $d/postgresql.conf" <<P
port = $PG_PORT
listen_addresses = 'localhost'
unix_socket_directories = '/tmp'
wal_level = logical
max_connections = 100
shared_preload_libraries = 'pg_stat_statements'
P
  fi
  as_pg "$PG_BIN/pg_ctl -D $d -l $DATA/pg.log -w start >/dev/null"
  echo "postgres: localhost:$PG_PORT (kullanıcı postgres, şifresiz)"
}

case "${1:-}" in
  up)     kafka_up; pg_up ;;
  down)   [ -f "$DATA/kafka/pid" ] && kill "$(cat "$DATA/kafka/pid")" 2>/dev/null || true
          as_pg "$PG_BIN/pg_ctl -D $DATA/pg -w stop >/dev/null 2>&1" || true; echo "durdu" ;;
  clean)  "$0" down; rm -rf "${DATA:?}"; echo "silindi: $DATA" ;;
  status) "$KAFKA_HOME/bin/kafka-topics.sh" --bootstrap-server localhost:$KAFKA_PORT --list 2>/dev/null && echo "kafka: açık" || echo "kafka: kapalı"
          "$PG_BIN/pg_isready" -h localhost -p $PG_PORT ;;
  *)      echo "kullanım: $0 up|down|clean|status"; exit 1 ;;
esac
