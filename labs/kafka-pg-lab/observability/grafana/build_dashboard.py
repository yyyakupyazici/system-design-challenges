"""Grafana dashboard'unu üretir: python3 build_dashboard.py > dashboards/canli-lab.json

JSON'u elle düzenlemek yerine panelleri burada tanımlıyoruz; okunması ve değiştirmesi daha kolay.
"""
import json

PROM = {"type": "prometheus", "uid": "prometheus"}
LOKI = {"type": "loki", "uid": "loki"}
POD = "{{application}} {{instance}}"

panels = []
y = 0


def row(title):
    global y
    panels.append({"type": "row", "title": title, "collapsed": False,
                   "gridPos": {"h": 1, "w": 24, "x": 0, "y": y}})
    y += 1


def ts(title, targets, x, w=8, h=8, unit="short", desc="", stack=False):
    panels.append({
        "type": "timeseries", "title": title, "description": desc, "datasource": PROM,
        "gridPos": {"h": h, "w": w, "x": x, "y": y},
        "fieldConfig": {"defaults": {"unit": unit, "custom": {
            "fillOpacity": 15, "showPoints": "never",
            "stacking": {"mode": "normal" if stack else "none"}}}, "overrides": []},
        "options": {"legend": {"displayMode": "table", "placement": "bottom", "calcs": ["lastNotNull", "max"]},
                    "tooltip": {"mode": "multi", "sort": "desc"}},
        "targets": [{"expr": e, "legendFormat": l, "refId": chr(65 + i), "datasource": PROM}
                    for i, (e, l) in enumerate(targets)],
    })


def bars(title, expr, legend, x, w=8, h=8, desc=""):
    panels.append({
        "type": "bargauge", "title": title, "description": desc, "datasource": PROM,
        "gridPos": {"h": h, "w": w, "x": x, "y": y},
        "options": {"orientation": "horizontal", "displayMode": "gradient", "showUnfilled": True,
                    "reduceOptions": {"calcs": ["lastNotNull"], "values": False}},
        "fieldConfig": {"defaults": {"unit": "short", "min": 0}, "overrides": []},
        "targets": [{"expr": expr, "legendFormat": legend, "refId": "A", "instant": True, "datasource": PROM}],
    })


def next_line(h=8):
    global y
    y += h


# ------------------------------------------------------------------ iş akışı
row("İş akışı: trade → wallet → customer")
ts("Trade isteği / sn (sonuca göre)",
   [('sum by (result) (rate(trade_requests_total[1m]))', "{{result}}")], 0,
   desc="trade-service POST /trades. ok dışındaki her sonuç bir ret nedeni.")
ts("Uzlaştırma ve projeksiyon / sn",
   [('sum by (result) (rate(settlements_total[1m]))', "wallet {{result}}"),
    ('sum by (result) (rate(projection_events_total[1m]))', "customer {{result}}")], 8,
   desc="wallet-service TradeExecuted işler; customer-service bakiye görünümünü günceller. duplicate = idempotent consumer'ın yakaladığı tekrar.")
ts("trade-service HTTP gecikmesi (p50 / p95 / p99)",
   [(f'histogram_quantile({q}, sum by (le) (rate(http_server_requests_seconds_bucket{{application="trade-service",uri=~"/trades.*"}}[1m])))', f"p{int(q*100)}")
    for q in (0.5, 0.95, 0.99)], 16, unit="s")
next_line()

# ------------------------------------------------------------------ kafka
row("Kafka: lag, sıcak partition, consumer'lar")
ts("Consumer lag (partition bazında)",
   [('sum by (consumergroup, partition) (kafka_consumergroup_lag{topic=~"digitalasset-.*"})', "{{consumergroup}} p{{partition}}")], 0,
   desc="Bir partition'ın lag'i büyürken diğerleri sıfırsa: sıcak partition. Hepsi birlikte büyüyorsa: consumer'lar toptan yavaş (ör. DB).")
bars("digitalasset-wallet: mesaj / sn (partition)",
     'sum by (partition) (rate(kafka_topic_partition_current_offset{topic="digitalasset-wallet"}[1m]))', "p{{partition}}", 8,
     desc="Komisyon cüzdanı her trade'de olay ürettiği için bir partition diğerlerinden çok daha dolu.")
ts("İşlenen kayıt / sn (pod bazında)",
   [('sum by (application, instance) (rate(spring_kafka_listener_seconds_count[1m]))', POD)], 16,
   desc="Sıcak partition'ı alan pod diğerlerinden fazla iş yapar.")
next_line()
ts("Listener işleme süresi p95 (servis bazında)",
   [('histogram_quantile(0.95, sum by (le, application) (rate(spring_kafka_listener_seconds_bucket[1m])))', "{{application}}")], 0, unit="s",
   desc="Tek kaydın işlenme süresi. max.poll.records × bu süre > max.poll.interval.ms olursa rebalance.")
ts("Listener hataları / sn",
   [('sum by (application, error) (rate(spring_kafka_listener_seconds_count{error!="none"}[1m]))', "{{application}} {{error}}")], 8)
ts("Consumer'ın gördüğü en büyük lag (pod bazında)",
   [('max by (application, instance) (kafka_consumer_fetch_manager_records_lag_max)', POD)], 16,
   desc="Consumer client metriği (kafka-exporter'dan bağımsız, pod'un kendi gözünden).")
next_line()

# ------------------------------------------------------------------ grpc
row("gRPC")
ts("gRPC sunucu çağrısı / sn (pod bazında)",
   [('sum by (application, instance) (rate(grpc_server_processing_duration_seconds_count{service=~"lab.platform.*"}[1m]))', POD)], 0,
   desc="İki pod'dan biri tüm yükü alıyorsa: HTTP/2 uzun ömürlü bağlantı + L4 load balancing tuzağı (Modül 4).")
ts("gRPC istemci gecikmesi p95 (metod bazında)",
   [('histogram_quantile(0.95, sum by (le, method) (rate(grpc_client_processing_duration_seconds_bucket[1m])))', "{{method}}")], 8, unit="s")
ts("gRPC hata kodları / sn",
   [('sum by (application, method, statusCode) (rate(grpc_client_processing_duration_seconds_count{statusCode!="OK"}[1m]))', "{{method}} {{statusCode}}")], 16)
next_line()

# ------------------------------------------------------------------ postgres
row("PostgreSQL ve bağlantı havuzu")
ts("Hikari: aktif / bekleyen bağlantı (pod bazında)",
   [('sum by (application, instance) (hikaricp_connections_active)', "aktif " + POD),
    ('sum by (application, instance) (hikaricp_connections_pending)', "BEKLEYEN " + POD)], 0,
   desc="pending > 0: thread'ler DB bağlantısı için sıra bekliyor. Havuz küçük ya da sorgular uzun.")
ts("PostgreSQL bağlantıları (duruma göre) ve sınır",
   [('sum by (state) (pg_stat_activity_count{datname="app"})', "{{state}}"),
    ('max(pg_settings_max_connections)', "max_connections")], 8,
   desc="servis sayısı × pod × Hikari havuzu, max_connections'a yaklaşırsa yeni pod açılamaz.")
ts("Kilitler (moda göre)",
   [('sum by (mode) (pg_locks_count{datname="app"})', "{{mode}}")], 16,
   desc="RowExclusiveLock artışı: sıcak satır (komisyon cüzdanı) için sıra.")
next_line()
ts("Bağlantı alma süresi (ortalama, pod bazında)",
   [('sum by (application, instance) (rate(hikaricp_connections_acquire_seconds_sum[1m])) / sum by (application, instance) (rate(hikaricp_connections_acquire_seconds_count[1m]))', POD)], 0, unit="s")
ts("Commit / rollback / sn",
   [('sum(rate(pg_stat_database_xact_commit{datname="app"}[1m]))', "commit"),
    ('sum(rate(pg_stat_database_xact_rollback{datname="app"}[1m]))', "rollback")], 8)
ts("Debezium replication slot'un tuttuğu WAL",
   [('max by (slot_name) (pg_replication_slot_slot_current_wal_lsn - pg_replication_slot_slot_confirmed_flush_lsn)', "{{slot_name}}")], 16, unit="bytes",
   desc="Debezium durursa bu sayı büyür ve PostgreSQL diski dolar (Modül 3).")
next_line()

# ------------------------------------------------------------------ jvm
row("JVM ve kaynak")
ts("Heap kullanımı (pod bazında)",
   [('sum by (application, instance) (jvm_memory_used_bytes{area="heap"})', POD)], 0, w=12, unit="bytes")
ts("CPU (pod bazında)",
   [('max by (application, instance) (process_cpu_usage)', POD)], 12, w=12, unit="percentunit")
next_line()

# ------------------------------------------------------------------ loglar
row("Loglar")
panels.append({
    "type": "timeseries", "title": "WARN / ERROR log sayısı", "datasource": LOKI,
    "gridPos": {"h": 7, "w": 24, "x": 0, "y": y},
    "fieldConfig": {"defaults": {"custom": {"drawStyle": "bars", "fillOpacity": 60, "stacking": {"mode": "normal"}}}, "overrides": []},
    "targets": [{"expr": 'sum by (app) (count_over_time({app=~"$app"} |~ " (WARN|ERROR) " [1m]))',
                 "legendFormat": "{{app}}", "refId": "A", "datasource": LOKI}],
})
next_line(7)
panels.append({
    "type": "logs", "title": "Servis logları ($app, filtre: \"$search\")", "datasource": LOKI,
    "gridPos": {"h": 14, "w": 24, "x": 0, "y": y},
    "options": {"showTime": True, "wrapLogMessage": True, "sortOrder": "Descending", "enableLogDetails": True},
    "targets": [{"expr": '{app=~"$app"} |~ "(?i)$search"', "refId": "A", "datasource": LOKI}],
})

dashboard = {
    "uid": "canli-lab",
    "title": "Canlı Lab: trade / wallet / customer",
    "tags": ["lab"],
    "timezone": "browser",
    "refresh": "10s",
    "time": {"from": "now-15m", "to": "now"},
    "schemaVersion": 41,
    "templating": {"list": [
        {"name": "app", "label": "Servis", "type": "custom", "multi": True, "includeAll": True,
         "allValue": ".+-service", "query": "trade-service,wallet-service,customer-service",
         "current": {"text": "All", "value": "$__all"}},
        {"name": "search", "label": "Log ara", "type": "textbox", "query": "",
         "current": {"text": "", "value": ""}},
    ]},
    "panels": panels,
}
print(json.dumps(dashboard, ensure_ascii=False, indent=2))
