# Kafka + PostgreSQL Lab

[Canlı Sistem Ustalığı](../../tracks/canli-sistem-ustaligi/) eğitim yolunun laboratuvarı. Docker olmadan, tek makinede:

- **Kafka 4.x** (KRaft, tek düğüm): `localhost:19092`
- **PostgreSQL 16** (`wal_level=logical`, `pg_stat_statements`): `localhost:5521`, kullanıcı `postgres`

İki şekilde çalışır: **Kubernetes üzerinde** (kendi bilgisayarında, önerilen) ya da Kubernetes'siz, doğrudan makinede.

## Kubernetes üzerinde (kind)

Senin sistemine en yakın kurulum: 3 node'lu kind cluster'ında 3 broker'lı Kafka (KRaft, RF 3, `min.insync.replicas=2`, 12 partition), PostgreSQL 16 ve Kafka UI.

**Gerekenler**
- Docker: Docker Desktop (Mac/Windows) ya da Linux'ta dockerd. Docker'a **en az 6 GB RAM** ver.
- `kind` ve `kubectl`:
  - Mac: `brew install kind kubectl`
  - Windows: `winget install Kubernetes.kind Kubernetes.kubectl` (scriptler bash; WSL2 ya da Git Bash içinden çalıştır)
  - Linux: kind ve kubectl sürüm sayfalarındaki ikililer

```bash
scripts/k8s-lab.sh up       # cluster + Kafka (3 broker) + PostgreSQL + Kafka UI (ilk sefer birkaç dakika)
scripts/k8s-lab.sh ui       # Kafka UI → http://localhost:8080
scripts/k8s-lab.sh ders11   # Ders 1.1: sıcak partition + 4 pod'luk consumer group
scripts/k8s-lab.sh psql     # PostgreSQL'e bağlan
scripts/k8s-lab.sh down     # cluster'ı sil
```

| Dosya | İçerik |
|---|---|
| `k8s/kind-config.yaml` | 1 control-plane + 2 worker |
| `k8s/10-kafka.yaml` | Headless service + 3 replikalı StatefulSet; `node.id` ve advertised adres pod adından türetilir |
| `k8s/20-postgres.yaml` | Tek PostgreSQL (tüm servislerin ortak DB'si gibi), `max_connections=100` |
| `k8s/30-kafka-ui.yaml` | Kafka UI (topic, partition, consumer group, lag) |
| `k8s/ders-1-1/` | 4 replikalı consumer Deployment + sıcak key üreten Job |

Bu ortamda (bulut oturumu) iç içe container çalışmadığı için cluster'ı burada kaldıramadım. Manifestler şema doğrulamasından geçti (kubeconform, 12/12) ve aynı image'lar ve ayarlar Docker ile tek tek denendi: 3 broker'lı KRaft quorum'u kuruldu, üretim scripti sıcak partition'ı oluşturdu, Kafka UI topic'i 12 partition / RF 3 / ISR 36/36 olarak gösterdi.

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
