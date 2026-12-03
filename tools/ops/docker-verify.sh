#!/usr/bin/env bash
# 从任意目录操作专用验证项目，不复用其他项目的卷或网络。
# 验证栈默认只跑业务服务；AI 服务在 ai profile 下，需要真实模型密钥时再启用。
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
env_file="$repo_root/.local/docker-verify.env"

if [ ! -f "$env_file" ]; then
  echo "缺少 $env_file；按 deploy/compose/README.md 的步骤先生成随机口令。" >&2
  exit 1
fi

# Compose 会对所有服务做变量插值，即使 ai-service 被 profile 关闭。
# 只在 shell 与 env 文件都没有该变量时补占位值：shell 的导出优先级高于
# --env-file，直接 export 占位值会盖掉用户写在 env 文件里的真实密钥。
placeholder_key=0
if [ -z "${ZYAI_LLM_API_KEY:-}" ] && ! grep -qE '^ZYAI_LLM_API_KEY=.+' "$env_file"; then
  ZYAI_LLM_API_KEY=unused-verify-placeholder
  export ZYAI_LLM_API_KEY
  placeholder_key=1
fi

case " $* " in
  *" --profile ai "*|*" --profile=ai "*)
    if [ "$placeholder_key" = 1 ]; then
      echo "警告：未提供 ZYAI_LLM_API_KEY，AI 服务会启动但无法调用模型。" >&2
    fi
    ;;
esac

exec docker compose --env-file "$env_file" \
  -p zhiyiyunhu-verify \
  -f "$repo_root/deploy/compose/docker-compose.yml" \
  -f "$repo_root/deploy/compose/docker-compose.verify.yml" "$@"
