#!/bin/bash
set -e  # Exit immediately if a command exits with a non-zero status

APP_DIR="/opt/funnyapp"
JAR_NAME="funny-app-1.0.0.jar"
DEPLOY_SRC="/opt/CICD/deploy-artifacts/$JAR_NAME"
TIMESTAMP=$(date +%Y%m%d%H%M%S)
echo "JAVA: $(which java)"
echo "JAVA_VERSION: $(java -version 2>&1)"
echo "=== [INFO] Starting funny-app deployment at $TIMESTAMP ==="

cd "$APP_DIR"
echo "[INFO] Changed directory to: $APP_DIR"

# Create backup folder if it doesn't exist
mkdir -p backup
echo "[INFO] Ensured 'backup' directory exists."

# Backup the current JAR file if it exists
if [ -f "$JAR_NAME" ]; then
  BACKUP_NAME="backup/${JAR_NAME%.jar}-$TIMESTAMP.jar"
  mv "$JAR_NAME" "$BACKUP_NAME"
  echo "[INFO] Backed up old JAR file to: $BACKUP_NAME"
else
  echo "[INFO] No existing JAR file to backup."
fi

# Check if the new JAR file exists
if [ ! -f "$DEPLOY_SRC" ]; then
  echo "[ERROR] Deployment JAR not found at: $DEPLOY_SRC"
  exit 1
fi

# Copy new JAR file to the app directory
cp "$DEPLOY_SRC" "$APP_DIR"
echo "[INFO] Copied new JAR file from $DEPLOY_SRC"

# Ensure stop/start scripts are executable
chmod +x stopServer.sh startServer.sh

# Stop the server
echo "[INFO] Stopping the server..."
if ! ./stopServer.sh; then
  echo "[WARN] stopServer.sh failed but continuing..."
fi

# Start the server
echo "[INFO] Starting the server..."
./startServer.sh

echo "=== [SUCCESS] Deployment completed at $(date +%Y-%m-%d_%H:%M:%S) ==="

