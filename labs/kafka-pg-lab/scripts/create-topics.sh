#!/bin/sh
# Topic'leri önceden açar: 12 partition (senin sistemindeki gibi).
BOOTSTRAP="${BOOTSTRAP:-kafka:9092}"
RF="${RF:-3}"
for t in digitalasset-trade digitalasset-wallet; do
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$t" --partitions 12 --replication-factor "$RF"
done
