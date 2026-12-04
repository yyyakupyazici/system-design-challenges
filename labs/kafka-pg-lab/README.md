# Kafka + PostgreSQL Lab

[Canlı Sistem Ustalığı](../../tracks/canli-sistem-ustaligi/) eğitim yolunun laboratuvarı.

Üç şekilde çalışır:
1. **Kubernetes üzerinde (kind)**, önerilen: Kafka (3 broker) + PostgreSQL + trade/wallet/customer servisleri + Debezium + Grafana.
2. **Docker Compose**: aynı platform, Kubernetes olmadan.
3. **Doğrudan makinede**: sadece Kafka + PostgreSQL, Docker da yok (Ders 1.1 için yeterli).

## Kubernetes üzerinde (kind)

Senin sistemine en yakın kurulum: 3 node'lu kind cluster'ında 3 broker'lı Kafka (KRaft, RF 3, `min.insync.replicas=2`, 12 partition), PostgreSQL 16 ve Kafka UI.

**Gerekenler**
- Docker: Docker Desktop (Mac/Windows) ya da Linux'ta dockerd. Docker'a **en az 6 GB RAM** ver (`platform` ile servisler ve izleme de kurulacaksa **8 GB**).
- `kind` ve `kubectl`:
  - Mac: `brew install kind kubectl`
  - Windows: `winget install Kubernetes.kind Kubernetes.kubectl` (scriptler bash; WSL2 ya da Git Bash içinden çalıştır)
  - Linux: kind ve kubectl sürüm sayfalarındaki ikililer

```bash
scripts/k8s-lab.sh up       # cluster + Kafka (3 broker) + PostgreSQL + Kafka UI (ilk sefer birkaç dakika)
scripts/k8s-lab.sh ui       # Kafka UI → http://localhost:8080
scripts/k8s-lab.sh ders11   # Ders 1.1: sıcak partition + 4 pod'luk consumer group
scripts/k8s-lab.sh platform # trade/wallet/customer + Debezium + yük + Grafana (aşağıda)
scripts/k8s-lab.sh grafana  # Grafana → http://localhost:3000
scripts/k8s-lab.sh psql     # PostgreSQL'e bağlan (app veritabanı)
scripts/k8s-lab.sh down     # cluster'ı sil
```

| Dosya | İçerik |
|---|---|
| `k8s/kind-config.yaml` | 1 control-plane + 2 worker |
| `k8s/10-kafka.yaml` | Headless service + 3 replikalı StatefulSet; `node.id` ve advertised adres pod adından türetilir |
| `k8s/20-postgres.yaml` | Tek PostgreSQL (tüm servislerin ortak DB'si gibi), `max_connections=100` |
| `k8s/30-kafka-ui.yaml` | Kafka UI (topic, partition, consumer group, lag) |
| `k8s/40-debezium.yaml` | Kafka Connect (Debezium) + connector'u kaydeden Job; DB şifresi Secret'tan dosya olarak |
| `k8s/50-services.yaml` | trade/wallet/customer: 2'şer pod, probe'lar, Prometheus annotation'ları |
| `k8s/60-loadgen.yaml` | Topic'leri açan Job + yük üreteci |
| `k8s/70-observability.yaml` | Prometheus, kafka-exporter, postgres-exporter, Loki, Alloy (DaemonSet), Grafana |
| `k8s/ders-1-1/` | 4 replikalı consumer Deployment + sıcak key üreten Job |

Bu ortamda (bulut oturumu) iç içe container çalışmadığı için cluster'ı burada kaldıramadım. Manifestler şema doğrulamasından geçti (kubeconform) ve aynı image'lar ve ayarlar Docker ile tek tek denendi: 3 broker'lı KRaft quorum'u kuruldu, üretim scripti sıcak partition'ı oluşturdu, Kafka UI topic'i 12 partition / RF 3 / ISR 36/36 olarak gösterdi.

## Platform: trade / wallet / customer + Grafana

Senin sisteminin küçük bir kopyası. Üç Spring Boot servisi (Java 21), her biri **2 pod**, hepsi **aynı PostgreSQL**'e bağlı (ayrı şemalar, PgBouncer yok), olaylar **outbox → Debezium → Kafka (12 partition)** ile taşınıyor.

```
                      gRPC GetCustomer                 gRPC GetBalance
   loadgen ──HTTP──▶ trade-service ─────────────▶ customer-service      wallet-service ◀───┐
   (20 trade/sn)        │                                ▲                    │          │
                        │ trade + outbox (tek tx)        │                    │          │
                        ▼                                │                    ▼          │
                   PostgreSQL (app) ── WAL ──▶ Debezium ─┼─▶ digitalasset-trade ─────────┘
                        ▲   trade / wallet / customer    │      (wallet: alıcı -, satıcı +, KOMİSYON +, outbox)
                        │                                │
                        └──── wallet.outbox ── Debezium ─┴─▶ digitalasset-wallet ──▶ customer-service
                                                               (key = cüzdan id;      (backoffice bakiye
                                                                komisyon cüzdanı =     görünümü, idempotent)
                                                                SICAK PARTITION)
```

| Servis | Ne yapar | Sizdeki karşılığı |
|---|---|---|
| `trade-service` | `POST /trades`: gRPC ile müşteri ve bakiye kontrolü, sonra trade + outbox tek transaction | Senkron gRPC zinciri + outbox |
| `wallet-service` | `digitalasset-trade` consumer'ı: alıcıdan düş, satıcıya ekle, **sistem komisyon cüzdanına** ekle, 3 `WalletBalanceChanged` olayı | Sıcak satır (DB kilidi) + sıcak key (Kafka) |
| `customer-service` | gRPC `GetCustomer`; `digitalasset-wallet` consumer'ı backoffice için `balance_view` read model'ini günceller | Read model, idempotent consumer |

Kod: `services/` (Maven çok modüllü; `platform-proto` gRPC sözleşmesi). Image: `services/Dockerfile`.

**Grafana** (`scripts/k8s-lab.sh grafana`, giriş yok) açılışta "Canlı Lab" dashboard'unu gösterir:

| Bölüm | Paneller |
|---|---|
| İş akışı | trade/sn (sonuca göre), uzlaştırma ve projeksiyon/sn (duplicate dahil), HTTP p50/p95/p99 |
| Kafka | partition bazında lag, `digitalasset-wallet` partition başına mesaj/sn (sıcak partition), pod başına işlenen kayıt, listener p95, hatalar |
| gRPC | pod başına sunucu çağrısı (yük dengesizliği), metod bazında p95, hata kodları |
| PostgreSQL | Hikari aktif/**bekleyen** bağlantı, PG bağlantıları ve `max_connections`, kilitler, commit/rollback, Debezium slot'unun tuttuğu WAL |
| JVM | pod başına heap ve CPU |
| Loglar | WARN/ERROR sayısı, servis seçip metinle aranabilen log paneli (Loki + Alloy) |

Panelleri değiştirmek için `observability/grafana/build_dashboard.py`'yi düzenle, `python3 build_dashboard.py > dashboards/canli-lab.json` çalıştır, `platform`'u tekrar çalıştır.

Ders 1.2 için consumer'ları yavaşlatmak: `scripts/k8s-lab.sh delay 200` (kayıt başına 200 ms), kapatmak: `delay 0`. Yükü durdurmak: `kubectl -n kafka-lab scale deploy/loadgen --replicas=0`.

### Kubernetes'siz deneme: Docker Compose

Aynı platform tek makinede, Kubernetes olmadan (2'şer replika dahil):

```bash
cd services && for s in customer-service wallet-service trade-service; do
  docker build --build-arg SERVICE=$s -t lab/$s:dev .; done
cd ../compose && docker compose up -d
# Grafana http://localhost:3000   Kafka UI http://localhost:8080   Prometheus http://localhost:9090
docker compose down -v   # kapat ve verileri sil
```

### Burada test edilen

Compose sürümü bu bulut oturumunda uçtan uca çalıştırıldı:
- 17 container ayağa kalktı, Debezium connector `RUNNING`, ilk dakikada 1.003 trade → 2.949 wallet olayı → 861 bakiye görünümü.
- `digitalasset-wallet`'ta bir partition mesajların ~%40'ını aldı, diğerleri ~%6 (her trade 3 olay üretiyor, biri hep komisyon cüzdanına gidiyor). Senin UAT'ındaki %88'lik tablonun küçük hali.
- Dashboard'daki 28 sorgunun hepsi Prometheus/Loki'de denendi; 27'si veri döndürdü; "listener hataları" hata olmadığı için boş.
- Kubernetes manifestleri kubeconform'dan geçti (42/42), Prometheus ve Alloy ayarları kendi araçlarıyla doğrulandı. kind cluster'ı burada çalışmadığı için Kubernetes sürümünü ilk kez sen çalıştıracaksın.

![Grafana dashboard](docs/grafana.png)

## Kubernetes'siz (doğrudan makinede)

```bash
scripts/lab.sh up      # indir (ilk sefer), başlat
scripts/lab.sh status
scripts/lab.sh down
scripts/lab.sh clean   # verileri sil
```

Kafka ikilisi `~/lab-bin` altına, veriler `/var/tmp/kafkapglab` altına iner (repoya girmez).

## Ders 1.1: Sıcak partition'ı üretmek

```bash
K=~/lab-bin/kafka_2.13-4.3.2/bin; B="--bootstrap-server localhost:19092"
$K/kafka-topics.sh $B --create --topic wallet --partitions 12 --replication-factor 1

# Mesajların %88,5'i tek key'e (bir sistem cüzdanı), kalanı 500 kullanıcı cüzdanına
python3 -c '
import random
for i in range(20000):
    key = "SISTEM-KOMISYON-CUZDANI" if random.random() < 0.885 else f"cuzdan-{random.randint(1,500)}"
    print(f"{key}|{{\"no\":{i}}}")
' | $K/kafka-console-producer.sh $B --topic wallet --reader-property parse.key=true --reader-property key.separator='|'

$K/kafka-get-offsets.sh $B --topic wallet      # partition başına mesaj sayısı
```

Ölçülen (20.000 mesaj): partition 9 → 17.918 (%89,6), diğer 11 partition → 105–231.

Aynı grupta 4 consumer ile (önce gruba katılıp sonra mesaj gelince):

| Consumer | Partition'lar | İşlediği mesaj |
|---|---|---|
| pod-1 | 0 1 2 | 663 |
| pod-2 | 3 4 5 | 592 |
| pod-3 | 9 10 11 | **18.201** |
| pod-4 | 6 7 8 | 544 |

Pod sayısını artırmak sıcak partition'ı hızlandırmaz: bir partition'ı bir grupta aynı anda tek consumer okur.
