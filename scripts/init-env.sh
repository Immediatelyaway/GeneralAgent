#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
if [ -e .env ]; then
  echo "保留现有 .env"
  exit 0
fi
umask 077
set -C
db_password=$(openssl rand -hex 20)
key=$(openssl rand -base64 32)
demo_password=$(openssl rand -hex 20)
printf 'DB_PASSWORD=%s\nAI_ENCRYPTION_KEY=%s\nAGENT_DEMO_PASSWORD=%s\nAGENT_MODEL_TOOLS=false\n' \
  "$db_password" "$key" "$demo_password" > .env
echo "已创建本机配置 .env，登录密码见 AGENT_DEMO_PASSWORD"
