#!/bin/sh
# Production start script, run from /opt/funnyapp (deploy-funny-app.sh and infra/systemd/funnyapp.service do cd there).
# Secrets come from ./.env only: DB_*, JWT_SECRET, ... and, for tracing, OTEL_EXPORTER_OTLP_ENDPOINT + OTEL_EXPORTER_OTLP_HEADERS.

export JAVA_HOME="/opt/jdk/jdk-25"
export PATH="$JAVA_HOME/bin:$PATH"

# .env loading in the shell
loadEnv () {
  if [ -f .env ]
  then
      set -a
      . ./.env
      set +a
  fi
}

loadEnv

# 1 vCPU VM: a wider carrier pool avoids the virtual-thread pinning deadlock (see memory / postmortems, 2026-10-15)
JAVA_OPT="${MAX_HEAP} ${MIN_HEAP} -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=logs/heap_dump.hprof -Djdk.virtualThreadScheduler.parallelism=4 -Djdk.virtualThreadScheduler.maxPoolSize=64"
echo "java option configure:"
echo "${JAVA_OPT}"

echo "" > logs/funny-app.log

# Grafana Cloud OpenTelemetry agent: only when the agent jar and the endpoint from .env are both present
AGENT=""
if [ -f grafana-opentelemetry-java.jar ] && [ -n "${OTEL_EXPORTER_OTLP_ENDPOINT}" ]; then
  export OTEL_RESOURCE_ATTRIBUTES="${OTEL_RESOURCE_ATTRIBUTES:-service.name=funny-app,service.namespace=canhlabs-group,deployment.environment=production}"
  export OTEL_EXPORTER_OTLP_PROTOCOL="${OTEL_EXPORTER_OTLP_PROTOCOL:-http/protobuf}"
  AGENT="-javaagent:grafana-opentelemetry-java.jar"
fi

ulimit -n 65535
nohup $JAVA_HOME/bin/java $JAVA_OPT $AGENT -jar funny-app-1.0.0.jar > /dev/null 2>&1 & echo  "$!" > pid/funny-app.pid
i=0
# Waits until Tomcat is up (no counter on purpose: deploy-funny-app.sh relies on it returning only when started)
while [ $i -lt 5 ]
do

    if grep -q "Tomcat started" logs/funny-app.log;
        then
            echo "Started FunnyApp"
            echo "process id:$!"
            break
        else
                echo "waiting..."
    fi
    sleep 5

done
