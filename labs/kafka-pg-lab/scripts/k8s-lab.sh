#!/usr/bin/env bash
# Kubernetes (kind) üzerinde Kafka + PostgreSQL lab'ı. Kendi bilgisayarında çalıştır.
# Gerekenler: Docker (Docker Desktop / Colima / Linux dockerd), kind, kubectl.
#   k8s-lab.sh up      cluster + Kafka (3 broker) + PostgreSQL + Kafka UI
#   k8s-lab.sh ui      Kafka UI'ı http://localhost:8080 adresine aç
#   k8s-lab.sh ders11  Ders 1.1: sıcak partition + 4 consumer'lık grupta iş dağılımı
#   k8s-lab.sh platform  trade/wallet/customer (2'şer pod) + Debezium + yük + Prometheus/Grafana/Loki
#   k8s-lab.sh grafana   Grafana'yı http://localhost:3000 adresine aç
#   k8s-lab.sh delay MS  consumer'lara kayıt başına ek gecikme ver (Ders 1.2), 0 = kapat
#   k8s-lab.sh psql    PostgreSQL'e bağlan
#   k8s-lab.sh down    cluster'ı sil
set -euo pipefail
DIR="$(cd "$(dirname "$0")/../k8s" && pwd)"
LAB="$(cd "$DIR/.." && pwd)"
NS=kafka-lab
CLUSTER=canli-lab

up() {
  kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || kind create cluster --config "$DIR/kind-config.yaml"
  kubectl apply -f "$DIR/00-namespace.yaml"
  configmap postgres-init --from-file="$LAB/observability/postgres-init.sql"
  kubectl apply -f "$DIR/10-kafka.yaml" -f "$DIR/20-postgres.yaml" -f "$DIR/30-kafka-ui.yaml"
  echo "pod'lar bekleniyor (ilk seferde image indirme birkaç dakika sürebilir)..."
  kubectl -n $NS rollout status statefulset/kafka --timeout=600s
  kubectl -n $NS rollout status statefulset/postgres --timeout=300s
  kubectl -n $NS rollout status deployment/kafka-ui --timeout=300s
  kubectl -n $NS get pods -o wide
}

# ConfigMap'i dosyadan üret ve uygula (varsa günceller)
configmap() {
  local name=$1; shift
  kubectl -n $NS create configmap "$name" "$@" --dry-run=client -o yaml | kubectl apply -f -
}

platform() {
  kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || up
  echo "== 1/4 servis image'ları derleniyor (ilk seferde Maven bağımlılıkları birkaç dakika sürer)"
  for s in customer-service wallet-service trade-service; do
    docker build --build-arg SERVICE=$s -t lab/$s:dev "$LAB/services"
    kind load docker-image lab/$s:dev --name "$CLUSTER"
  done

  echo "== 2/4 ayarlar"
  # Eski bir 'up' ile açılmış PostgreSQL'de app veritabanı olmayabilir
  kubectl -n $NS exec postgres-0 -- psql -U postgres -tc "SELECT 1 FROM pg_database WHERE datname='app'" | grep -q 1 \
    || kubectl -n $NS exec postgres-0 -- psql -U postgres -c "CREATE DATABASE app"
  kubectl -n $NS exec postgres-0 -- psql -U postgres -d app -c "CREATE EXTENSION IF NOT EXISTS pg_stat_statements" >/dev/null
  configmap lab-scripts --from-file="$LAB/scripts/loadgen.sh" --from-file="$LAB/scripts/register-connector.sh" \
    --from-file="$LAB/scripts/create-topics.sh"
  configmap outbox-connector --from-file="$LAB/connect/outbox-connector.json"
  configmap grafana-datasources --from-file="$LAB/observability/grafana/provisioning/datasources/datasources.yaml"
  configmap grafana-dashboard-provider --from-file="$LAB/observability/grafana/provisioning/dashboards/dashboards.yaml"
  configmap grafana-dashboards --from-file="$LAB/observability/grafana/dashboards/canli-lab.json"

  echo "== 3/4 gözlemlenebilirlik + topic'ler + servisler"
  kubectl apply -f "$DIR/70-observability.yaml"
  kubectl -n $NS delete job create-topics register-connector --ignore-not-found >/dev/null
  kubectl apply -f "$DIR/60-loadgen.yaml"
  kubectl -n $NS wait --for=condition=complete job/create-topics --timeout=300s
  kubectl apply -f "$DIR/50-services.yaml"
  for s in customer-service wallet-service trade-service; do
    kubectl -n $NS rollout status deployment/$s --timeout=600s
  done

  echo "== 4/4 Debezium"
  kubectl apply -f "$DIR/40-debezium.yaml"
  kubectl -n $NS rollout status deployment/connect --timeout=600s
  kubectl -n $NS wait --for=condition=complete job/register-connector --timeout=300s
  kubectl -n $NS rollout status deployment/grafana --timeout=300s
  kubectl -n $NS get pods -o wide
  echo; echo "Hazır. Grafana: $0 grafana   |   Kafka UI: $0 ui"
}

delay() {
  kubectl -n $NS patch configmap app-common --type merge -p "{\"data\":{\"CONSUMER_EXTRA_DELAY_MS\":\"${1:?gecikme ms}\"}}"
  kubectl -n $NS rollout restart deployment/customer-service deployment/wallet-service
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
  platform) platform ;;
  grafana) echo "http://localhost:3000"; kubectl -n $NS port-forward svc/grafana 3000:3000 ;;
  delay)  delay "${2:-}" ;;
  psql)   kubectl -n $NS exec -it postgres-0 -- psql -U postgres -d app ;;
  down)   kind delete cluster --name "$CLUSTER" ;;
  *)      sed -n '2,12p' "$0"; exit 1 ;;
esac
