#!/usr/bin/env bash
# Kubernetes (kind) üzerinde Kafka + PostgreSQL lab'ı. Kendi bilgisayarında çalıştır.
# Gerekenler: Docker (Docker Desktop / Colima / Linux dockerd), kind, kubectl.
#   k8s-lab.sh up      cluster + Kafka (3 broker) + PostgreSQL + Kafka UI
#   k8s-lab.sh ui      Kafka UI'ı http://localhost:8080 adresine aç
#   k8s-lab.sh ders11  Ders 1.1: sıcak partition + 4 consumer'lık grupta iş dağılımı
#   k8s-lab.sh psql    PostgreSQL'e bağlan
#   k8s-lab.sh down    cluster'ı sil
set -euo pipefail
DIR="$(cd "$(dirname "$0")/../k8s" && pwd)"
NS=kafka-lab
CLUSTER=canli-lab

up() {
  kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || kind create cluster --config "$DIR/kind-config.yaml"
  kubectl apply -f "$DIR/00-namespace.yaml" -f "$DIR/10-kafka.yaml" -f "$DIR/20-postgres.yaml" -f "$DIR/30-kafka-ui.yaml"
  echo "pod'lar bekleniyor (ilk seferde image indirme birkaç dakika sürebilir)..."
  kubectl -n $NS rollout status statefulset/kafka --timeout=600s
  kubectl -n $NS rollout status statefulset/postgres --timeout=300s
  kubectl -n $NS rollout status deployment/kafka-ui --timeout=300s
  kubectl -n $NS get pods -o wide
}

ders11() {
  kubectl -n $NS delete job sicak-partition-uret --ignore-not-found >/dev/null
  # 1) Önce topic'i oluştur ki consumer'lar partition'ları alabilsin
  kubectl -n $NS exec kafka-0 -- /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 \
    --create --if-not-exists --topic digitalasset-wallet --partitions 12 --replication-factor 3 >/dev/null
  # 2) Consumer'lar gruba katılsın
  kubectl apply -f "$DIR/ders-1-1/consumers.yaml"
  kubectl -n $NS rollout status deployment/bakiye-consumer --timeout=300s
  echo "consumer'ların gruba katılması bekleniyor..."; sleep 20
  echo; echo "== partition → consumer ataması =="
  kubectl -n $NS exec kafka-0 -- /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 \
    --describe --group bakiye-servisi 2>/dev/null | awk 'NR>1 && NF {print "  partition", $3, "→", $(NF-2)}' | sort -k2 -n
  # 3) Olayları üret
  kubectl apply -f "$DIR/ders-1-1/producer-job.yaml"
  kubectl -n $NS wait --for=condition=complete job/sicak-partition-uret --timeout=300s
  echo; echo "== partition başına mesaj =="; kubectl -n $NS logs job/sicak-partition-uret | grep -E '^digitalasset'
  sleep 5
  echo; echo "== pod başına işlenen mesaj =="
  for p in $(kubectl -n $NS get pods -l app=bakiye-consumer -o name); do
    printf "  %-40s %6s mesaj   partition'lar: %s\n" "${p#pod/}" \
      "$(kubectl -n $NS logs "$p" | grep -c '^Partition:' || true)" \
      "$(kubectl -n $NS logs "$p" | grep -oE '^Partition:[0-9]+' | cut -d: -f2 | sort -nu | tr '\n' ' ')"
  done
}

case "${1:-}" in
  up)     up ;;
  ui)     echo "http://localhost:8080"; kubectl -n $NS port-forward svc/kafka-ui 8080:8080 ;;
  ders11) ders11 ;;
  psql)   kubectl -n $NS exec -it postgres-0 -- psql -U postgres ;;
  down)   kind delete cluster --name "$CLUSTER" ;;
  *)      sed -n '2,9p' "$0"; exit 1 ;;
esac
