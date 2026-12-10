#!/bin/bash
# Se ejecuta DENTRO del contenedor de Kafka. Crea la "tarjeta de empleado" del cliente
# (usuario + contraseña + truststore) y luego lanza la herramienta de Kafka que se le pase.
# Uso: KUSER=... KPASS=... [KTRUST=...] kafka-client.sh /opt/kafka/bin/kafka-topics.sh ... --command-config /tmp/client.properties
set -e
TRUST="${KTRUST:-/lab/certs/truststore.p12}"
cat > /tmp/client.properties <<EOF
security.protocol=SASL_SSL
sasl.mechanism=SCRAM-SHA-512
sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username="${KUSER}" password="${KPASS}";
ssl.truststore.location=${TRUST}
ssl.truststore.password=${LAB_STORE_PASSWORD}
ssl.truststore.type=PKCS12
EOF
exec "$@"
