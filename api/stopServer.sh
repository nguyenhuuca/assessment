#!/bin/sh
# Graceful stop: SIGTERM lets Spring finish in-flight requests (spring.lifecycle.timeout-per-shutdown-phase, 10 s),
# kill -9 only if the JVM is still alive after 35 s. Run from /opt/funnyapp (deploy-funny-app.sh does cd there).
PID=$(cat pid/funny-app.pid 2>/dev/null)
[ -z "$PID" ] && exit 0
kill -0 "$PID" 2>/dev/null || exit 0
kill -TERM "$PID"
i=0
while kill -0 "$PID" 2>/dev/null && [ $i -lt 35 ]; do sleep 1; i=$((i+1)); done
if kill -0 "$PID" 2>/dev/null; then echo "[WARN] still running after ${i}s, kill -9"; kill -9 "$PID"; else echo "[INFO] stopped gracefully in ${i}s"; fi
