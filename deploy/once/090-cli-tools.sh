#!/usr/bin/env bash
# One-time: install the command-line AI tools used by Xcoder AI's CLI accounts (Claude Code, Gemini CLI, Codex,
# Mistral Vibe). Each account signs in from the app; logins live in data/homes/<alias>.
set -u
export DEBIAN_FRONTEND=noninteractive
command -v script >/dev/null || apt-get install -y -q bsdutils || true
command -v npm >/dev/null || apt-get install -y -q npm || true
for pkg in @anthropic-ai/claude-code @google/gemini-cli @openai/codex; do
  npm install -g --no-fund --no-audit "$pkg" || echo "npm install $pkg failed"
done
if ! command -v vibe >/dev/null; then
  if ! command -v uv >/dev/null; then
    curl -LsSf https://astral.sh/uv/install.sh | env UV_INSTALL_DIR=/usr/local/bin UV_NO_MODIFY_PATH=1 sh || echo "uv install failed"
  fi
  mkdir -p /opt/uv-tools
  UV_TOOL_DIR=/opt/uv-tools UV_TOOL_BIN_DIR=/usr/local/bin uv tool install mistral-vibe || echo "vibe install failed"
  chmod -R a+rX /opt/uv-tools 2>/dev/null || true
fi
for b in claude gemini codex vibe; do printf '%s: ' "$b"; command -v "$b" || echo missing; done
exit 0
