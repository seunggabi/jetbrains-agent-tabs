#!/bin/bash
# Usage: agent-tab-state.sh active|waiting|idle [ignored…] — for any coding agent's hooks (Codex, Gemini CLI, OpenCode, …).
# In tmux: sets the session's @claude_state to "<state>:<epoch>" (the same option agent9s's Claude Code hooks set),
# which Agent Tabs reads as ⏳ / ❓ / ✓. Outside tmux: sets the terminal title to ⏳|❓|✓ <branch> instead.
# Never fails and prints nothing, so it can't disturb the agent; hook JSON on stdin is drained, extra arguments are ignored.
[ -t 0 ] || cat >/dev/null 2>&1
case "${1:-}" in
  active|busy|working) s=active; m="⏳" ;;
  waiting|wait|input) s=waiting; m="❓" ;;
  *) s=idle; m="✓" ;;
esac
if [ -n "${TMUX_PANE:-}" ] && command -v tmux >/dev/null 2>&1; then
  tmux set-option -q -t "$TMUX_PANE" @claude_state "$s:$(date +%s)" >/dev/null 2>&1
else
  b=$(git branch --show-current 2>/dev/null); b=${b:-$(basename "$PWD")}
  { printf '\e]0;%s\a' "$m $b" > /dev/tty; } 2>/dev/null
fi
exit 0
