#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
app=desktop/dist/GeneralAgent.app
jar=backend/target/general-agent-0.1.0.jar
if [[ ! -x "$app/Contents/MacOS/GeneralAgent" || ! -f "$jar" ]]; then
  echo "请先按 README 的 macOS 步骤构建应用和服务。"
  exit 1
fi
status() {
  curl -s --max-time 2 -o /dev/null -w '%{http_code}' http://127.0.0.1:8180/index.html || true
}
case "$(status)" in
  401) open "$app"; exit 0 ;;
  000) ;;
  *) echo "8180 已被占用，请检查本机服务。"; exit 1 ;;
esac
sh scripts/init-env.sh
umask 077
mkdir -p desktop/Workspace
docker compose up -d --wait database
(
  set -a
  . ./.env
  export AGENT_WORKSPACE="${AGENT_WORKSPACE:-$PWD/desktop/Workspace}"
  exec java -jar "$jar"
) &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
trap 'exit 1' INT TERM HUP
for i in {1..60}; do
  kill -0 "$pid" || exit 1
  if [[ "$(status)" == 401 ]]; then
    open "$app"
    echo "本机服务运行中。关闭客户端后可按 Ctrl+C 停止服务。"
    wait "$pid"
    exit 0
  fi
  sleep 1
done
echo "启动超时，请检查数据库和服务日志。"
exit 1
