# Kafka + PostgreSQL Lab

[Canlı Sistem Ustalığı](../../tracks/canli-sistem-ustaligi/) eğitim yolunun laboratuvarı. Docker olmadan, tek makinede:

- **Kafka 4.x** (KRaft, tek düğüm): `localhost:19092`
- **PostgreSQL 16** (`wal_level=logical`, `pg_stat_statements`): `localhost:5521`, kullanıcı `postgres`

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
