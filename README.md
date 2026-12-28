# Agent Tabs

> Formerly **Branch Tab Title**. Uninstall the old plugin after installing Agent Tabs.

[![Release](https://img.shields.io/github/v/release/seunggabi/jetbrains-agent-tabs)](https://github.com/seunggabi/jetbrains-agent-tabs/releases/latest)
[![Stars](https://img.shields.io/github/stars/seunggabi/jetbrains-agent-tabs?style=social)](https://github.com/seunggabi/jetbrains-agent-tabs/stargazers)

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/37068)](https://plugins.jetbrains.com/plugin/37068-agent-tabs) — Settings → Plugins → Marketplace → search **Agent Tabs** (under review at first).

**[⬇ Download latest](https://github.com/seunggabi/jetbrains-agent-tabs/releases/latest)** · Settings → Plugins → ⚙ → Install Plugin from Disk

JetBrains IDE plugin (IntelliJ IDEA, PyCharm, WebStorm, GoLand, … — tested in IntelliJ IDEA) that appends `⏳|❓|✓ <branch>` to the project window title and manages project tabs — useful when project windows are merged into tabs on macOS, each running a coding agent. On Windows and Linux each project stays its own window; Agent Tabs numbers them in the same order and switches between them (see [Platform support](#platform-support)). For a real tab bar there, add the companion plugin [Project Window Tabs](https://github.com/seunggabi/jetbrains-window-tabs).

Pairs with [claude-dashboard](https://github.com/seunggabi/claude-dashboard) (`brew install seunggabi/tap/claude-dashboard && claude-dashboard setup`): every opened project gets a Claude Code session in tmux, and its state (working / waiting for you / done) shows on the tab. See [Agent status with claude-dashboard](#agent-status-with-claude-dashboard-recommended).

```
d ✓ release          a ⏳ feature/PROJ-123_add-login
```

![Agent Tabs demo](docs/demo.gif)

![Project tabs showing the branch and terminal status](docs/tabs.png)

- Branch: read from `.git/HEAD` (worktrees supported), refreshed every second
- ⏳: any terminal tab of the project whose title starts with `⏳` (set by your shell, below)
- Shorten names: Settings → Advanced Settings → **Branch Title**

| Setting | Default | Example |
|---|---|---|
| Branch regex | empty (full name) | `^feature/([A-Z]+-[0-9]+)_(.+)$` |
| Replacement | `$0` | `$1 $2` → `PROJ-123 add-login` |

Non-matching or invalid regex falls back to the full branch name.

## Platform support

| | macOS | Windows | Linux |
|---|---|---|---|
| Title `⏳/❓/✓ <branch>`, PR / CI, ● + notification, Project Tabs panel, hibernate, auto close editors | Yes | Yes | Yes |
| Tab sorting (release branches last) | Yes, in the merged window tab bar | No tab bar: the same order numbers the windows (shortcuts and Project Tabs rows) | Same as Windows |
| Tab bar | macOS merged window tabs | With [Project Window Tabs](https://github.com/seunggabi/jetbrains-window-tabs): windows stacked in one place, a toolbar tab strip in the same order with `⏳/❓/✓ <branch>` | Same as Windows |
| Switching keys | Cmd+1…9, Cmd+[ / ], Cmd+', Cmd+0, Cmd+T | Ctrl+Alt+1…8, Ctrl+Alt+9 last, Ctrl+Alt+[ / ], Ctrl+Alt+', Ctrl+Alt+0, Ctrl+Alt+` | Ctrl+Alt+1…3, Ctrl+Alt+[ / ], Ctrl+Alt+', Ctrl+Alt+0, Ctrl+Alt+` (4…9 unbound, see below) |
| Agent state from claude-dashboard (tmux) | Yes | No: tmux and claude-dashboard need WSL, out of the IDE's reach; use terminal titles | Yes (tmux from the package manager or Linuxbrew) |
| ⏳ / ✓ from terminal titles | Yes | Yes | Yes |
| claude-dashboard install offer | Homebrew | Not shown | Linuxbrew if installed, else a link |
| "Open new project windows as tabs" setting | Yes | Hidden | Hidden |

On Windows and Linux every switching key is a keymap action (Settings → Keymap → Plugins → Agent Tabs), so it can be rebound. The keys were chosen against IntelliJ's own Windows (`$default`) and Linux (`Default for XWin`, `Default for GNOME`, `Default for KDE`) keymaps of 2025.3 and 2026.3, bundled plugins included:

- Ctrl+Alt+0…3, Ctrl+Alt+' and Ctrl+Alt+` are free in all of them. Ctrl+Alt+4…9 are free on Windows but are debugger and usage keys in the Linux keymaps (Show Usages, Quick Evaluate, Attach to Process…), so Linux leaves them unbound: assign Go to Project Tab 4…8 / Last in Keymap if you want them.
- Ctrl+Alt+[ / ] are the IDE's own Previous / Next Project Window; with two or more windows Agent Tabs takes them for the same job in Agent Tabs order.
- Ctrl+digit, Alt+digit (tool windows), Ctrl+T and Ctrl+Alt+T (Surround With; a new terminal on Ubuntu) are left alone.
- The keys are taken before the terminal, as on macOS. A key is left to the IDE and the terminal when its action has nothing to do (a single window, no 6th window), when another action in your keymap also uses it, or when Ctrl+Alt types a character (AltGr on Windows, e.g. `[` on a German layout).

Status: the Windows/Linux code paths are covered by unit tests (window order, key mapping, AltGr) and the Plugin Verifier. On a real Windows 11 machine (IntelliJ IDEA 2026.3, two project windows) the plugin loads without errors, both window titles show `✓ <branch>`, the Project Tabs panel lists both windows in order with branch, state, model and tokens, **Go** brings the selected window to the front, and the Ctrl+Alt shortcuts switch between the windows. Linux has not been run yet — please open an issue if something does not work.

## Tab manager

For many projects open as tabs (macOS) or windows (Windows / Linux), each running an agent in its terminal:

- **Sorting**: tabs on a release branch (`^release([/-].*)?$`) move to the back; the others are sorted by branch, then project name (numbers by value: `#9` before `#10`); the release ones keep their order, except those waiting for input (❓), then working or not yet looked at (⏳), which come first among them. A tab you drag by hand stays put until tabs open/close or a branch changes; **Re-sort** sorts now.
- **● + notification** when a background tab goes ⏳ → ✓ (finished) or → ❓ (waiting for your input; needs the `Notification` hook below).
- **/compact suggestion**: one notification when an idle agent's context passes 150k (Settings → Tools → Agent Tabs; 0 = off); the panel marks it ⚠.
- **Shortcuts** (macOS; taken before the terminal; with a single project window only Cmd+T is taken, the others keep their IntelliJ meaning; Cmd+T is left alone while the terminal has focus. Windows / Linux: Ctrl+Alt instead of Cmd and Ctrl+Alt+` for the terminal, see [Platform support](#platform-support)):

| Key | Action |
|---|---|
| Cmd+1 … Cmd+8 | n-th tab |
| Cmd+9 | last tab |
| Cmd+[ / Cmd+] | previous / next tab |
| Cmd+' | tab waiting longest for input (❓); if none, the oldest unseen ● |
| Cmd+0 | Project Tabs panel |
| Cmd+T | show and focus the terminal; inside the terminal it stays the terminal's New Tab (hide with Shift+Esc) |

- **Project Tabs panel** (bottom): branch, status (`🔴 waiting 3m` = ❓ and for how long, `🟡 working 12m` = ⏳ and for how long (from the IDE start), `🔵 done` = finished but not looked at yet (●), `🟢 idle` = ✓, `⚪ no agent` = nothing but shells in the folder's tmux panes; without tmux it stays `🟢 idle`), PR number and CI (`#123 ✓` / `⏳` / `✗`, via `gh pr view` every 60 s in trusted projects, not on main/master/release; also ` #123✓` in the title; Settings → `branch.tab.pr`), Claude model, context size, in/out tokens (restart from 0 after `/clear`), editors/terminals, last seen. Buttons, the last used ones first once the pointer leaves them (Start Agent, `/compact`, Copy Handoff, Close Editors and Close Terminals act on the current project when no row is selected): Go (or Enter on the row), 👉 Me (selects this window's own row, marked `👉`), Select Release, Re-sort, Start Agent, `/compact` (tmux pane), Copy Handoff (a prompt with branch, recent prompts, git status/diff/log to continue the work elsewhere), Close Editors, Close Terminals (closes idle terminal tabs — a shell prompt with no command running — and keeps one; tabs running a command such as the agent, a tmux attach or a server stay). Right-click a row for the same actions. The header shows how many open tabs are in each state (`🔴 1` `🟡 2`; click one to select those tabs, e.g. ⚪ then Start Agent), the IDE heap and, from the Claude Code statusLine cache of the HUD (`~/.claude/hud/cache/stdin.*.json`), the plan limits: `5h 34% (resets 2h10m) · 7d 53% (resets 3d4h)`.
- **Agent Chats** (its own tool window; **Chats** in Project Tabs opens the selected tabs, or the 4 that need you most): Claude Code conversations side by side, split like terminal panes with draggable dividers. Undock it (tool window ⋮ → View Mode → Window) for a separate screen. Every project window shows the same rooms, also after a restart. Messages are speech bubbles, yours on the right, with the time beside them and a line per day; the agent's Markdown (headings, bold, code, lists, tables) is shown as such, web addresses and `file:line` inside the project open on a click, right-click copies a message, quotes the selected part in your reply, or changes the text size of all rooms; formulas are shown as Unicode text; what you send while the agent works shows at once. `Shift+Enter` starts a new line. Type `/` to list that project's slash commands with their descriptions: Claude Code's own, your and the project's commands and skills, installed plugins, and the skills the session listed when it started (`/code-review`, `/loop`). `↑` `↓` pick one, Enter runs the highlighted one, Tab fills it in, Esc closes the list; a command that only contains what you typed is listed but not highlighted, so Enter sends your text as typed. **⬇ Latest** (**⬇ New** when something came) returns to the end after scrolling up. 🔍 or a double-click on the header shows one room alone, with the number of hidden rooms that wait. The room you clicked is lit. Each room follows its state: 🔴 blinks until you click it. Text is typed into the tab's tmux session only while Claude Code's input box is on its screen; when a question is open the room shows the question instead, with a button per numbered answer plus `↑` `↓` `⏎` `Esc` (typed text plus Enter would pick the highlighted answer), and a press is dropped if the screen has changed since. ⚪ offers Start Agent. Reads the last 512 KB of the transcript.
- **Agent autostart**: if [`claude-dashboard`](https://github.com/seunggabi/claude-dashboard) is installed (see Setup below), opening a project that is a git repository, or a folder that already has a claude-dashboard tmux session (so it reattaches after an IDE restart), runs `claude-dashboard new` in a terminal tab. A new session continues the folder's last Claude Code conversation (`--args "-c"`, when `~/.claude/projects` has one; a setting turns it off); a running tmux session is attached to as before. Other folders without git and the IDE's own `~/IdeaProjects/IdeaHome` welcome project are skipped; Start Agent still works there.
- Every feature can be turned off in Settings → Tools → **Agent Tabs**.

## Setup (one click)

1. Install the plugin and open a project. A **Getting started** notification lists the shortcuts, with **Open settings** and **Open Project Tabs**.
2. Without claude-dashboard, a notification offers **Install**: a terminal tab runs `brew install seunggabi/tap/claude-dashboard && claude-dashboard setup` (Homebrew on macOS or Linuxbrew on Linux; no Homebrew: it opens the claude-dashboard page). Not shown on Windows, where claude-dashboard needs tmux inside WSL.
3. With claude-dashboard but without its hooks in `~/.claude/settings.json`, a notification offers **Run setup** (`claude-dashboard setup` in a terminal tab).
4. macOS only: Settings → Tools → **Agent Tabs** → **Open new project windows as tabs** (runs `defaults write com.jetbrains.intellij AppleWindowTabbingMode always`, unchecking deletes it). Restart the IDE.

Nothing runs until you click.

## Memory

All projects share one IDE heap; these free it without stopping agents:

- **Hibernate idle projects** (off by default; Settings → Tools → Agent Tabs): a project window not active for 30 min (by default only on a release branch), whose agent is idle (✓), with nothing unsaved and not the last window, is closed. Its tmux Claude session keeps running (closing the terminal only detaches). Project Tabs lists it after the open ones with 💤, its branch and agent status; double-click, **Go** or **Wake** opens it again (on macOS it is then merged into the tab group with Merge All Windows). When its agent starts waiting for input (❓) a notification offers **Open**. Buttons **Hibernate** / **Wake** in Project Tabs; Find Action: **Hibernate Idle Projects Now** (uses the thresholds even when the setting is off), **Wake Hibernated Projects**.
- **Close editors of idle tabs** (on by default — turn off under Settings → Tools; 60 min): editors of a project window left alone are closed once a minute, except files with unsaved changes and pinned tabs. Terminals and agents are untouched.
- **Close idle terminals of tabs left alone** (on by default — turn off under Settings → Tools; same minutes): idle terminal tabs (a shell prompt, no command running) of such a window are closed once a minute, like Close Terminals. One tab stays, and so does every tab running a command (the agent, a tmux attach, a server).

## Agent status with claude-dashboard (recommended)

If agents run under [`claude-dashboard`](https://github.com/seunggabi/claude-dashboard), the plugin reads its per-session state (tmux `@claude_state`) — no terminal title setup needed. Run `claude-dashboard setup` (it registers its hooks in `~/.claude/settings.json`: `UserPromptSubmit`/`PostToolUse` → active, `PermissionRequest` and `Notification` (`elicitation_dialog`) → waiting, `Stop`/`SessionEnd` → idle).

active → ⏳, waiting → ❓, idle → ✓. Codex, Gemini CLI and OpenCode can set the same state: see [Other agents](#other-agents-codex-gemini-cli-opencode). Without claude-dashboard, use terminal titles:

## Terminal status (⏳/✓)

The plugin only reads terminal tab titles, so the shell has to set them.

1. Settings → Advanced Settings → Terminal → **Show application title**
2. zsh (`~/.zshrc`; with oh-my-zsh add `DISABLE_AUTO_TITLE="true"` before `source $ZSH/oh-my-zsh.sh`):

```zsh
autoload -Uz add-zsh-hook
_tab_branch() { local b; b=$(git branch --show-current 2>/dev/null); print -rn -- "${b:-${PWD:t}}" }
_tab_title() { print -rn -- $'\e]0;'"$1"$'\a' }
_tab_idle() { _tab_title "✓ $(_tab_branch)" }
_tab_busy() { _tab_title "⏳ $(_tab_branch)" }
add-zsh-hook precmd  _tab_idle
add-zsh-hook preexec _tab_busy
```

3. tmux (`~/.tmux.conf`) — pass pane titles to the outer terminal:

```tmux
set -g set-titles on
set -g set-titles-string "#T"
```

4. Claude Code — its own title does not change while working, so turn it off and set ⏳/❓/✓ from hooks (`~/.claude/settings.json`: `"env": {"CLAUDE_CODE_DISABLE_TERMINAL_TITLE": "1"}`, `UserPromptSubmit` and `PostToolUse` → busy, `Notification` → wait (❓: a permission prompt or a question), `Stop` → idle). See [`hooks/claude-tab-title.sh`](hooks/claude-tab-title.sh).

## Other agents (Codex, Gemini CLI, OpenCode)

[`hooks/agent-tab-state.sh`](hooks/agent-tab-state.sh) `active|waiting|idle` gives any agent with hooks the same ⏳ / ❓ / ✓: inside tmux it sets the session's `@claude_state` (what claude-dashboard sets for Claude Code), outside tmux it sets the terminal title. It prints nothing and always exits 0. Copy it somewhere stable (e.g. `~/.local/bin/agent-tab-state.sh`) and point the agent at it; replace `/path/` below.

Status: the script was tested in tmux (the plugin reads the value it writes). The configs below were checked against each agent's published docs and package (Codex 0.174.0, Gemini CLI 0.72.0, OpenCode 1.19.6) but **not yet run end to end** — please open an issue if one does not work.

**Codex CLI** (`~/.codex/config.toml`; hooks are on by default, and Codex asks you to trust new or changed hooks once at startup):

```toml
[[hooks.UserPromptSubmit]]
[[hooks.UserPromptSubmit.hooks]]
type = "command"
command = "/path/agent-tab-state.sh active >/dev/null 2>&1"

[[hooks.PermissionRequest]]
[[hooks.PermissionRequest.hooks]]
type = "command"
command = "/path/agent-tab-state.sh waiting >/dev/null 2>&1"

[[hooks.PostToolUse]]
[[hooks.PostToolUse.hooks]]
type = "command"
command = "/path/agent-tab-state.sh active >/dev/null 2>&1"

[[hooks.Stop]]
[[hooks.Stop.hooks]]
type = "command"
command = "/path/agent-tab-state.sh idle >/dev/null 2>&1"

[[hooks.Interrupt]]
[[hooks.Interrupt.hooks]]
type = "command"
command = "/path/agent-tab-state.sh idle >/dev/null 2>&1"
```

Older Codex without hooks: `notify = ["/path/agent-tab-state.sh", "idle"]` (top level of `config.toml`) only reports a finished turn (✓). `PermissionRequest` fires only when an approval is needed (not in full-auto modes); questions without an approval may not show ❓.

**Gemini CLI** (`~/.gemini/settings.json`; hooks are on by default — `hooksConfig.enabled`; keep `>/dev/null 2>&1`, since Gemini shows any hook output in the chat):

```json
{
  "hooks": {
    "BeforeAgent":  [{ "hooks": [{ "name": "tab-active",  "type": "command", "command": "/path/agent-tab-state.sh active >/dev/null 2>&1" }] }],
    "Notification": [{ "hooks": [{ "name": "tab-waiting", "type": "command", "command": "/path/agent-tab-state.sh waiting >/dev/null 2>&1" }] }],
    "AfterTool":    [{ "hooks": [{ "name": "tab-resume",  "type": "command", "command": "/path/agent-tab-state.sh active >/dev/null 2>&1" }] }],
    "AfterAgent":   [{ "hooks": [{ "name": "tab-idle",    "type": "command", "command": "/path/agent-tab-state.sh idle >/dev/null 2>&1" }] }]
  }
}
```

`Notification` fires when a tool waits for your confirmation (`ToolPermission`).

**OpenCode** (a plugin file, `~/.config/opencode/plugins/agent-tab-state.js`):

```js
const S = "/path/agent-tab-state.sh"
export const AgentTabState = async ({ $ }) => {
  const set = (s) => $`${S} ${s}`.quiet().nothrow()
  return {
    "chat.message": async () => { await set("active") },
    event: async ({ event }) => {
      switch (event.type) {
        case "session.status": {
          const t = event.properties?.status?.type // busy | idle | retry
          if (t === "busy" || t === "retry") await set("active")
          else if (t === "idle") await set("idle")
          break
        }
        case "session.idle": await set("idle"); break
        case "permission.asked":
        case "question.asked": await set("waiting"); break
        case "permission.replied":
        case "question.replied":
        case "question.rejected": await set("active"); break
      }
    },
  }
}
```

Any other CLI: call the script from its hooks, or start the agent with `agent-tab-state.sh active; <agent>; agent-tab-state.sh idle`. Several agents in one project folder, each in its own tmux session: the more urgent state wins (❓ > ⏳ > ✓).

## Build

Compiles against the installed IntelliJ (2025.3+) — no Gradle.

```bash
./build.sh install
./build.sh test   # JUnit 5 unit tests (downloads the JUnit console launcher once)
```

## Notes

- Tested on IntelliJ IDEA 2025.3 (title) and 2026.3 (title + tab manager), macOS, Classic terminal engine. Tab sorting in the tab bar needs macOS merged window tabs; on Windows and Linux the same order numbers the windows (not yet tested on a real Windows or Linux machine).

## How it compares

Agent Tabs keeps your full JetBrains IDE: no separate app and no worktrees required. With claude-dashboard, agents run in tmux, so they keep running when the IDE restarts. Tools that solve a similar problem:

Score: fit for "many projects, each with an agent, inside a JetBrains IDE" (subjective, author's opinion, as of 2026-12). "?" means the project's own docs don't say.

| Tool | Form | Keeps your IDE | Worktree required | Agent state shown | Agents | Install | Score |
|---|---|---|---|---|---|---|---|
| **Agent Tabs** + [claude-dashboard](https://github.com/seunggabi/claude-dashboard) | JetBrains IDE plugin (macOS tabs; Windows/Linux windows) + tmux TUI (macOS/Linux) | Yes, works inside it | No | ⏳ working / ❓ waiting / ✓ done on each tab | Claude Code (state via hooks); Codex, Gemini CLI, OpenCode via `hooks/agent-tab-state.sh` (configs unverified end to end); any CLI via a ⏳ terminal title | Marketplace (under review) or GitHub release; `brew install seunggabi/tap/claude-dashboard` | 8 |
| [Air in IDEs](https://www.jetbrains.com/air/ides/) (JetBrains, EAP) | JetBrains IDE plugin | Yes, works inside it | No (local by default; worktree and cloud are options) | ? | Codex, Junie, ACP agents; Claude Code via a terminal tab | Bundled in 2026.3; Marketplace for 2026.2 | 6 |
| [herdr](https://github.com/herdrdev/herdr) | Terminal workspace (TUI) | Runs next to it, in any terminal | No | working / blocked / idle on each pane | Claude Code, Codex, Cursor, OpenCode, Grok, and more | `brew install herdr` | 6 |
| [Orca](https://github.com/stablyai/orca) | Desktop app (macOS/Windows/Linux) + mobile | Separate app | Yes, a worktree per task | "Needs you" list + notifications | Claude Code, Codex, and other CLI agents | `brew install --cask stablyai/orca/orca` | 5 |
| [Paseo](https://github.com/getpaseo/paseo) | Desktop, mobile, web app + CLI | Separate app | No (worktree or local workspace) | ? | Claude Code, Codex, Copilot, OpenCode, Pi, and more | [paseo.sh/download](https://paseo.sh/download) or `npm i -g @getpaseo/cli` | 5 |
| [cmux](https://github.com/manaflow-ai/cmux) | macOS terminal app | Separate terminal | No | Waiting ring + unread notifications (via hooks) | Claude Code, Codex, OpenCode, and more | `brew install --cask cmux` (after `brew tap manaflow-ai/cmux`) | 5 |
| [Claude Squad](https://github.com/smtg-ai/claude-squad) | TUI (tmux) | Separate terminal | Yes, a worktree per session | Running / Ready / Paused | Claude Code, Codex, Gemini, Aider, and more | `brew install claude-squad` | 4 |

- Use **Agent Tabs + claude-dashboard** if you work with one IntelliJ window per project (merged into tabs on macOS, separate windows on Windows/Linux), each with its own Claude Code session.
- Use **Air in IDEs** if you want JetBrains' own agent sessions inside one project, with ACP agents or cloud runs.
- Use **herdr** if you live in the terminal and want agents that keep running after you detach, across local and SSH machines.
- Use **Orca** if you want one app for parallel worktrees, diffs, a browser, mobile replies, and bots that start from Slack or GitHub.
- Use **Paseo** if you want to drive many providers from desktop, phone, web, and CLI through one self-hosted daemon.
- Use **cmux** if you want a native macOS terminal with vertical tabs and notifications for waiting agents.
- Use **Claude Squad** if you want a light TUI that gives each task its own worktree and branch.

## Star history

[![Star History Chart](https://api.star-history.com/svg?repos=seunggabi/jetbrains-agent-tabs&type=Date)](https://star-history.com/#seunggabi/jetbrains-agent-tabs&Date)

## License

MIT
