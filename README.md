# Agent Tabs

> Formerly **Branch Tab Title**. Uninstall the old plugin after installing Agent Tabs.

[![Release](https://img.shields.io/github/v/release/seunggabi/jetbrains-agent-tabs)](https://github.com/seunggabi/jetbrains-agent-tabs/releases/latest)
[![Stars](https://img.shields.io/github/stars/seunggabi/jetbrains-agent-tabs?style=social)](https://github.com/seunggabi/jetbrains-agent-tabs/stargazers)

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/37068)](https://plugins.jetbrains.com/plugin/37068-agent-tabs) — Settings → Plugins → Marketplace → search **Agent Tabs**.

**[⬇ Download latest](https://github.com/seunggabi/jetbrains-agent-tabs/releases/latest)** · Settings → Plugins → ⚙ → Install Plugin from Disk

JetBrains IDE plugin that shows the agent status and branch in the project window title and manages project tabs.

- Works in IntelliJ IDEA, PyCharm, WebStorm, GoLand and other JetBrains IDEs. Tested in IntelliJ IDEA.
- Built for many projects, each running a coding agent.
- macOS: project windows merged into tabs.
- Windows and Linux: each project stays its own window. Agent Tabs numbers the windows in the same order and switches between them. See [Platform support](#platform-support).
- For a tab bar on Windows and Linux, add the companion plugin [Project Window Tabs](https://github.com/seunggabi/jetbrains-window-tabs).

Pairs with [agent9s](https://github.com/seunggabi/claude-dashboard), formerly claude-dashboard. With it, opening a project starts a Claude Code session in tmux (see [Agent autostart](#agent-autostart)), and its state (working / waiting for you / done) shows on the tab. See [Agent status with agent9s](#agent-status-with-agent9s-recommended).

```bash
brew install seunggabi/tap/claude-dashboard && claude-dashboard setup
```

```
d ✓ release          a ⏳ feature/PROJ-123_add-login
```

![Agent Tabs demo](docs/demo.gif)

![Project tabs showing the branch and terminal status](docs/tabs.png)

### Window title

```
<IDE title> — [● ]<status> <branch>[ #123✓][ · 12📄]
```

- The branch is read from `.git/HEAD`. Worktrees are supported.
- A detached HEAD shows the 7-character hash.
- The title refreshes every second.
- `●` marks a tab that finished or waits for input and is not looked at yet.
- `#123✓` is the pull request and its CI state.
- `12📄` is the open editor count. It is opt-in.
- Status comes from the tmux `@claude_state` set by agent9s.
- Without it, a terminal tab title that starts with `❓` or `⏳` sets the status. `❓` wins over `⏳`.
- Without a Terminal tool window, the status is `✓`.

### Short branch names

The regex and replacement settings shorten the branch name.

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
| Agent state from agent9s (tmux) | Yes | No: tmux and agent9s need WSL, out of the IDE's reach; use terminal titles | Yes (tmux from the package manager or Linuxbrew) |
| ⏳ / ✓ from terminal titles | Yes | Yes | Yes |
| agent9s install offer | Homebrew if installed, else a link | Not shown | Linuxbrew if installed, else a link |
| "Open new project windows as tabs" setting | Yes | Hidden | Hidden |

### Windows and Linux keys

- Every switching key is a keymap action (Settings → Keymap → Plugins → Agent Tabs), so it can be rebound.
- The keys are checked against the Windows (`$default`) and Linux (`Default for XWin`, `Default for GNOME`, `Default for KDE`) keymaps of IntelliJ 2025.3 and 2026.3, bundled plugins included.
- Ctrl+Alt+0…3, Ctrl+Alt+' and Ctrl+Alt+` are free in all of them.
- Ctrl+Alt+4…9 are free on Windows. In the Linux keymaps they are debugger and usage keys (Show Usages, Quick Evaluate, Attach to Process…), so Linux leaves them unbound.
- To use them on Linux, assign Go to Project Tab 4…8 / Last in Keymap.
- Ctrl+Alt+[ / ] are the IDE's own Previous / Next Project Window. With two or more windows, Agent Tabs takes them for the same job in Agent Tabs order.
- Ctrl+digit, Alt+digit (tool windows), Ctrl+T and Ctrl+Alt+T (Surround With; a new terminal on Ubuntu) are left alone.
- The keys are taken before the terminal, as on macOS.
- A key is left to the IDE and the terminal when its action has nothing to do (a single window, no 6th window).
- It is also left alone when another action in your keymap uses it, or when Ctrl+Alt types a character (AltGr on Windows, e.g. `[` on a German layout).
- With one window, Ctrl+Alt+0 and Ctrl+Alt+` still work.
- Ctrl+Alt+` also hides a focused terminal.

### Windows and Linux test status

- Unit tests (window order, key mapping, AltGr) and the Plugin Verifier cover the code paths.
- On a Windows 11 machine (IntelliJ IDEA 2026.3, two project windows), the plugin loads without errors and both window titles show `✓ <branch>`.
- There, the Project Tabs panel lists both windows in order with branch, state, model and tokens.
- There, **Go** brings the selected window to the front, and the Ctrl+Alt shortcuts switch between the windows.
- Linux has not been run yet. Please open an issue if something does not work.

## Tab manager

For many projects open as tabs (macOS) or windows (Windows / Linux), each running an agent in its terminal.

- Features are switched in Settings → Tools → **Agent Tabs**. See [Settings](#settings). The Project Tabs and Agent Chats tool windows have no switch.

### Sorting

- Tabs on a release branch (`^release([/-].*)?$`) move to the back.
- The other tabs are sorted by branch, then project name. Numbers compare by value: `#9` comes before `#10`.
- Release tabs keep their order. Those waiting for input (❓) come first among them, then those working or not yet looked at (⏳).
- A tab you drag by hand stays put until a tab opens or closes, or a branch changes.
- A release tab that changes its ❓ / ⏳ / ● rank also re-sorts.
- macOS: the focused tab keeps its old rank until you leave it.
- macOS: auto-sort waits for 1.5 s without input.
- `🔃 Re-sort` sorts at once.
- On macOS, the status bar reports a move: `Agent Tabs: <project> moved to position N — waits for input ❓`, `… is working ⏳ or unseen ●` or `tab order updated`.
- Automatic sorting never touches full-screen windows on macOS. A notification `Tab order needs a re-sort` appears after 3 s without typing.
- Its button `지금 정렬` leaves full screen, sorts and goes back.
- A blank or invalid release regex turns off all tab sorting on macOS. Windows and Linux still order by name.

### Notifications

- A background tab gets ● and a notification when it goes ⏳ → ✓ (finished) or → ❓ (waiting for your input).
- ❓ needs the `Notification` hook. See [Terminal status](#terminal-status-).
- Clicking the finished or waiting notification opens that tab where the IDE supports it (not 2025.3).
- With the notification setting off, ● still shows.
- One `/compact` suggestion appears when an idle (✓) agent's context passes 150k and the notification setting is on. Set the threshold to 0 to turn it off.

### Shortcuts

macOS keys:

| Key | Action |
|---|---|
| Cmd+1 … Cmd+8 | n-th tab |
| Cmd+9 | last tab |
| Cmd+[ / Cmd+] | previous / next tab |
| Cmd+' | tab waiting longest for input (❓); if none, the oldest unseen ● |
| Cmd+0 | Project Tabs panel |
| Cmd+T | show and focus the terminal; inside the terminal it stays the terminal's New Tab (hide with Shift+Esc) |

- Windows and Linux use Ctrl+Alt instead of Cmd, and Ctrl+Alt+` for the terminal. See [Platform support](#platform-support).
- The keys are taken before the terminal.
- With a single project window on macOS, only Cmd+T is taken. The other keys keep their IntelliJ meaning.
- Cmd+T is left alone while the terminal has focus.
- The macOS Cmd keys are built in. Removing them in Keymap does not turn them off; use the **Tab shortcuts** setting (**Project tab shortcuts** in Advanced Settings).

**Go to Next Finished Project Tab** (Find Action, no default key) goes to the next ● tab after the current one, wrapping.

### Project Tabs panel

The panel is at the bottom of the window.

Columns: `#`, `Project`, `Branch`, `Status`, `PR`, `Claude` (model and context size), `In/Out` (tokens; they restart from 0 after `/clear`), `E/T` (editors / terminals), `Seen`.

| Status | Meaning |
|---|---|
| `🔴 waiting 3m` | ❓, and for how long |
| `🟡 working 12m` | ⏳, and for how long (from the IDE start) |
| `🔵 done` | finished but not looked at yet (●) |
| `🟢 idle` | ✓ |
| `⚪ no agent` | tmux has no agent pane for the folder (only shells, or no pane); without tmux the tab stays `🟢 idle` |
| `💤` | hibernated; followed by `🔴 waiting`, `🟡 working` or `🟢 idle` when agent9s reports a state |

| Mark | Meaning |
|---|---|
| `👉` | this window's own row |
| `▣` | a tmux pane runs the agent |
| ` idx` | the IDE is indexing |
| `⚠` | context above the `/compact` threshold |

PR and CI:

- PR number and CI show as `#123 ✓`, `⏳` or `✗`.
- They are read with `gh pr view` every 60 s in trusted projects, not on main, master or release branches.
- The title also shows ` #123✓`. The setting is `branch.tab.pr`.

Header:

- A count button per state, such as `🔴 1` `🟡 2`. Click one to select those tabs, for example ⚪ and then Start Agent. Hibernated rows are not counted.
- `IDE heap U / M MB, shared by all tabs`.
- Plan limits, such as `5h 34% (resets 2h10m) · 7d 53% (resets 3d4h)`.
- The limits come from the `rate_limits` of the newest HUD statusLine cache file (`~/.claude/hud/cache/stdin.*.json`). A window that has already reset is left out.

Buttons, in default order:

| Button | Action |
|---|---|
| `🎯 Go` | open the selected tab |
| `👉 Me` | select this window's own row, marked `👉` |
| `📦 Select Release` | select release tabs |
| `🔃 Re-sort` | sort now |
| `💬 Chats` | open [Agent Chats](#agent-chats) |
| `🤖 Start Agent` | start an agent |
| `🧹 /compact` | send `/compact` to the tmux pane, after asking `Send /compact to …?` |
| `🔄 Sync Base` | merge the base branch, see [Sync Base](#sync-base) |
| `📋 Copy Handoff` | copy a prompt with branch, recent prompts and git status/diff/log to continue the work elsewhere |
| `📄 Close Editors` | close editors |
| `💻 Close Terminals` | close idle terminal tabs |
| `💤 Hibernate` | hibernate, see [Memory](#memory) |
| `⏰ Wake` | wake |

- The last used buttons move to the front once the pointer leaves them.
- Right-clicking a row shows the same 13 actions.
- Double-click or Enter opens the tab, or wakes a 💤 row.
- With no row selected, Start Agent, `/compact`, Copy Handoff, Sync Base, Close Editors and Close Terminals act on the current project.
- Hibernate and Wake act on the selection only. Manual Hibernate has no idle, release or last-window check.
- An idle terminal is a shell prompt with no command running. Tabs running a command, such as the agent, a tmux attach or a server, stay open.
- Close Terminals keeps one idle tab only when no tab is running a command. Otherwise it closes every idle tab.
- Close Terminals also handles the new terminal of 2025.3+.

### Sync Base

`🔄 Sync Base` merges the base branch into the selected tabs, or into the current project. It does not ask for confirmation.

It runs this command in the tab's folder, with a 120 s limit:

```bash
git pull --no-rebase --no-edit origin <base>
```

Base branch, first match:

1. The configured name, used as given without checking that it exists; a name starting with `-` is ignored
2. `origin/release`
3. The default branch of origin
4. `main`
5. `master`

- It never runs on an untrusted project, a detached HEAD, a merge in progress, or when no base is found.
- Automatic sync is on by default, every 30 min per folder. It is checked once a minute.
- Automatic runs skip the welcome project, ⏳ tabs, and folders with any uncommitted or untracked change (`git status --porcelain` not empty).
- On a merge conflict, a one-line prompt is typed into the tab's Claude Code tmux session: the conflicted files, and to resolve, run tests, commit and not abort.
- The merge is left in progress.
- Settings: `branch.tab.sync`, `branch.tab.sync.minutes`, `branch.tab.sync.base`.

### Agent Chats

`💬 Chats` shows Claude Code conversations side by side in its own tool window.

Opening and layout:

- It opens the selected tabs.
- With no selection it keeps the rooms already open. When no saved room belongs to an open project, it opens the 4 that need you most.
- Rooms split like terminal panes, with draggable dividers.
- For a separate screen, undock it (tool window ⋮ → View Mode → Window).
- Every project window shows the same rooms, also after a restart.

Rooms:

- `🎯` goes to the project window.
- `❌` closes the room. The agent keeps running.
- `🔍` or a double-click on the header shows one room alone.
- While rooms are hidden, the button reads `🔲 All`, or `🔲 All 🔴N` with the number of hidden rooms that wait.
- Each room follows its state. 🔴 blinks until you click it.
- ⚪ offers Start Agent.
- A question opened without a hook, such as the folder trust prompt, still shows `🔴 waiting`.

Messages:

- Messages are speech bubbles, yours on the right, with the time beside them and a line per day.
- Markdown (headings, bold, code, lists, tables) is rendered for the agent's messages only. Formulas show as Unicode text.
- Tool calls show as one line, such as `🔧 Read, Bash`.
- In the agent's messages, web addresses and `file:line` inside the project open on a click.
- Right-click a message for `Quote in reply`, `Copy message`, `Copy selection`, `Larger text` and `Smaller text`.
- **⬇ Latest** (**⬇ New** when something came) returns to the end after scrolling up.
- A room reads from the last 4 MB of the transcript, follows what is appended, and shows up to the latest 100 messages.

Input:

- Enter sends. `Shift+Enter` starts a new line.
- Type `/` to list that project's slash commands with their descriptions.
- The list has Claude Code's own commands, your and the project's commands and skills, installed plugins, and the skills the session listed when it started (`/code-review`, `/loop`).
- Names follow Claude Code: a command in a subfolder is `/frontend:component`, a skill goes by the `name` of its frontmatter, and a plugin by the `name`, `commands` and `skills` of its `plugin.json`.
- Claude Code's own commands come from a list taken from its documentation, so a command added later is missing until the plugin is updated.
- `↑` `↓` pick one, Enter runs the highlighted one, Tab fills it in, Esc closes the list.
- A command that only contains what you typed is listed but not highlighted, so Enter sends your text as typed.
- What you send while the agent works shows at once.
- Text is typed into the tab's tmux session only while Claude Code's input box is on its screen.
- Otherwise (a question, a permission prompt or any other screen) the room shows the terminal screen with key buttons.
- The buttons are one per numbered answer, plus `↑` `↓` `⏎` `🚫 Esc`. Typed text plus Enter would pick the highlighted answer.
- A button press is dropped if the screen has changed since.
- Nothing is typed when the project folder has no agent pane and several subfolder panes match.

### Agent autostart

- With [`agent9s`](https://github.com/seunggabi/claude-dashboard) installed (see [Setup](#setup-one-click)), opening a project runs `agent9s new` in a terminal tab.
- It applies to a git repository, or a folder that already has an agent9s tmux session, so it reattaches after an IDE restart.
- Autostart needs a trusted project and the Terminal plugin.
- A new session continues the folder's last Claude Code conversation (`--args "-c"`) when `~/.claude/projects` has one. A setting turns this off.
- A running tmux session is attached to as before.
- Other folders without git are skipped. Start Agent still works there.
- The IDE's `~/IdeaProjects/IdeaHome` welcome project is skipped too. It has no row, so Start Agent does nothing there.
- Without agent9s, `🤖 Start Agent` runs the **Agent command without agent9s** setting (default `claude`).

## Setup (one click)

### Getting started

- Install the plugin and open a project.
- A notification titled `Agent Tabs` lists the shortcuts, with the buttons **Open settings** and **Open Project Tabs**.
- It is shown once.

### agent9s

- agent9s is the new name of claude-dashboard. Its repository and Homebrew formula still have the old name.
- The plugin runs `agent9s` when it is installed, else `claude-dashboard`. Versions up to v0.27.1 have only the old command; newer ones have both.
- Without agent9s, a notification offers **Install**. A terminal tab runs:

```bash
brew install seunggabi/tap/claude-dashboard && claude-dashboard setup
```

- **Install** uses Homebrew on macOS or Linuxbrew on Linux.
- Without Homebrew the button reads **Open install page** and opens the agent9s page.
- The offer is not shown on Windows, where agent9s needs tmux inside WSL.
- With agent9s but without its hooks (under either name) in `~/.claude/settings.json`, a notification offers **Run setup**. It runs this in a terminal tab (`claude-dashboard setup` up to v0.27.1):

```bash
agent9s setup
```

### Window tabs

macOS:

- Turn on Settings → Tools → **Agent Tabs** → **Open new project windows as tabs (macOS, restart needed)**, then restart the IDE.
- It runs the command below. Unchecking deletes the value.

```bash
defaults write <IDE bundle id> AppleWindowTabbingMode always
```

- The bundle id is that of the running IDE (IntelliJ IDEA, PyCharm, WebStorm, …). The fallback is `com.jetbrains.intellij`.

Windows and Linux:

- A one-time notification `Project windows as tabs` suggests [Project Window Tabs](https://github.com/seunggabi/jetbrains-window-tabs).
- **Install** opens Settings → Plugins. **Learn more** is the other button.
- It is not shown when the plugin is installed.

These setup notifications run nothing until you click. Agent autostart and Sync Base are on by default.

## Memory

All projects share one IDE heap. These features free it without stopping agents.

### Hibernate idle projects

- Off by default. Turn it on in Settings → Tools → Agent Tabs.
- A project window is closed when all of these hold: not active for 30 min, on a release branch (the default condition), agent idle (✓), nothing unsaved, and not the last window.
- Its tmux Claude session keeps running. Closing the terminal only detaches.
- Project Tabs lists it after the open ones with 💤, its branch and agent status.
- Double-click, **Go** or **Wake** opens it again. On macOS it is then merged into the tab group with Merge All Windows.
- When its agent starts waiting for input (❓), a notification offers **Open**.
- Use the **Hibernate** / **Wake** buttons in Project Tabs, or Find Action.
- **Hibernate Idle Projects Now** uses the thresholds even when the setting is off.
- **Wake Hibernated Projects** wakes them.

### Close editors of idle tabs

- On by default, after 60 min. Turn it off under Settings → Tools.
- Editors of a project window left alone are closed once a minute.
- Files with unsaved changes and pinned tabs stay.
- Terminals and agents are untouched.

### Close idle terminals of tabs left alone

- On by default, after the same minutes. Turn it off under Settings → Tools.
- Idle terminal tabs (a shell prompt, no command running) of such a window are closed once a minute, like Close Terminals.
- Every tab running a command (the agent, a tmux attach, a server) stays.
- One idle tab stays only when no tab is running a command.

## Settings

Every setting is in both Settings → Tools → **Agent Tabs** and Settings → Advanced Settings → **Branch Title**, with the same values.

- **Open new project windows as tabs (macOS, restart needed)** is on the Tools page only.
- The Tools page refuses an invalid regex or replacement.
- With `branch.tab.notify` off, ● still shows.
- `branch.tab.release.by.name` needs `branch.tab.sort.by.name`.

| id | Label (Advanced Settings; the Tools page words them differently) | Default |
|---|---|---|
| `branch.title.enabled` | Show branch in the window title | on |
| `branch.title.load` | Show open editor count in the title | off |
| `branch.title.regex` | Branch regex | empty |
| `branch.title.replacement` | Replacement | `$0` |
| `branch.tab.agent.autostart` | Start agent9s when a project opens | on |
| `branch.tab.agent.continue` | Continue the last conversation in a new agent session | on |
| `branch.tab.agent.command` | Agent command without agent9s | `claude` |
| `branch.tab.shortcuts` | Project tab shortcuts | on |
| `branch.tab.sort` | Move release-branch tabs to the back | on |
| `branch.tab.sort.by.name` | Sort tabs by branch / name | on |
| `branch.tab.release.attention` | Release tabs: waiting and working first | on |
| `branch.tab.release.by.name` | Release tabs: sort by name | off |
| `branch.tab.release.regex` | Release branch regex | `^release([/-].*)?$` |
| `branch.tab.compact.threshold` | Suggest /compact above (k tokens) | 150 |
| `branch.tab.pr` | Show pull request and CI per tab | on |
| `branch.tab.notify` | Notify when a background terminal finishes | on |
| `branch.tab.autoclose` | Close editors of tabs left alone | on |
| `branch.tab.autoclose.terminals` | Close idle terminals of tabs left alone | on |
| `branch.tab.autoclose.minutes` | Close editors / terminals after (minutes) | 60 |
| `branch.tab.sync` | Sync tabs with the base branch | on |
| `branch.tab.sync.minutes` | Sync base every (minutes) | 30 |
| `branch.tab.sync.base` | Base branch | empty |
| `branch.tab.hibernate` | Hibernate idle projects | off |
| `branch.tab.hibernate.release` | Hibernate only release-branch projects | on |
| `branch.tab.hibernate.minutes` | Hibernate after (minutes) | 30 |

## Agent status with agent9s (recommended)

If agents run under [`agent9s`](https://github.com/seunggabi/claude-dashboard), the plugin reads its per-session state (tmux `@claude_state`). No terminal title setup is needed.

```bash
agent9s setup   # up to v0.27.1: claude-dashboard setup
```

It registers its hooks in `~/.claude/settings.json`: `UserPromptSubmit`/`PostToolUse` → active, `PermissionRequest` and `Notification` (`elicitation_dialog`) → waiting, `Stop`/`SessionEnd` → idle.

| `@claude_state` | Tab |
|---|---|
| `active` | ⏳ |
| `waiting` | ❓ |
| anything else | ✓ |

- The state is read with `tmux list-sessions` every 2 s.
- The session path must equal the project path or its resolved path.
- With several sessions in one folder, waiting wins over active, and active over the rest. On a tie, the one longer in that state wins.
- Codex, Gemini CLI and OpenCode can set the same state. See [Other agents](#other-agents-codex-gemini-cli-opencode).
- Without agent9s, use terminal titles.

## Terminal status (⏳/✓)

Without a tmux `@claude_state`, the plugin reads terminal tab titles, so the shell has to set them.

### Terminal setting

Turn on Settings → Advanced Settings → Terminal → **Show application title**.

### zsh

Add to `~/.zshrc`. With oh-my-zsh, add this before `source $ZSH/oh-my-zsh.sh`:

```zsh
DISABLE_AUTO_TITLE="true"
```

Then add:

```zsh
autoload -Uz add-zsh-hook
_tab_branch() { local b; b=$(git branch --show-current 2>/dev/null); print -rn -- "${b:-${PWD:t}}" }
_tab_title() { print -rn -- $'\e]0;'"$1"$'\a' }
_tab_idle() { _tab_title "✓ $(_tab_branch)" }
_tab_busy() { _tab_title "⏳ $(_tab_branch)" }
add-zsh-hook precmd  _tab_idle
add-zsh-hook preexec _tab_busy
```

### tmux

Add to `~/.tmux.conf` to pass pane titles to the outer terminal.

```tmux
set -g set-titles on
set -g set-titles-string "#T"
```

### Claude Code

Claude Code's own title does not change while working, so turn it off in `~/.claude/settings.json`:

```json
"env": {"CLAUDE_CODE_DISABLE_TERMINAL_TITLE": "1"}
```

Then set ⏳/❓/✓ from hooks. See [`hooks/claude-tab-title.sh`](hooks/claude-tab-title.sh).

| Hook | Argument | Result |
|---|---|---|
| `UserPromptSubmit`, `PostToolUse` | `busy` | ⏳ |
| `Notification` | `wait` | ❓ (a permission prompt or a question) |
| `Stop` | `idle` | ✓ |

- The script shows ✓ for any argument other than `busy` or `wait`.
- In tmux it sets the pane title, outside tmux the terminal title.
- It does not set `@claude_state`.

## Other agents (Codex, Gemini CLI, OpenCode)

[`hooks/agent-tab-state.sh`](hooks/agent-tab-state.sh) gives any agent with hooks the same ⏳ / ❓ / ✓.

| Argument | State |
|---|---|
| `active`, `busy`, `working` | ⏳ |
| `waiting`, `wait`, `input` | ❓ |
| anything else or nothing | ✓ |

- Inside tmux it sets only the session option `@claude_state` (what agent9s sets for Claude Code).
- Outside tmux it writes the title `⏳|❓|✓ <branch>` to the terminal.
- It prints nothing and always exits 0.
- Copy it somewhere stable (e.g. `~/.local/bin/agent-tab-state.sh`) and point the agent at it. Replace `/path/` below.

Status: the script was tested in tmux (the plugin reads the value it writes). The configs below were checked against each agent's published docs and package (Codex 0.174.0, Gemini CLI 0.72.0, OpenCode 1.19.6) but **not yet run end to end** — please open an issue if one does not work.

### Codex CLI

Add to `~/.codex/config.toml`. Hooks are on by default, and Codex asks you to trust new or changed hooks once at startup.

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

Older Codex without hooks only reports a finished turn (✓). Set this at the top level of `config.toml`:

```toml
notify = ["/path/agent-tab-state.sh", "idle"]
```

- `PermissionRequest` fires only when an approval is needed (not in full-auto modes).
- Questions without an approval may not show ❓.

### Gemini CLI

Add to `~/.gemini/settings.json`. Hooks are on by default (`hooksConfig.enabled`). Keep `>/dev/null 2>&1`, since Gemini shows any hook output in the chat.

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

### OpenCode

Add a plugin file, `~/.config/opencode/plugins/agent-tab-state.js`.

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

### Any other CLI

Call the script from its hooks, or start the agent like this:

```bash
agent-tab-state.sh active; <agent>; agent-tab-state.sh idle
```

With several agents in one project folder, each in its own tmux session, the more urgent state wins (❓ > ⏳ > ✓).

## Build

It compiles against the installed IntelliJ (2025.3+, since-build 253). No Gradle.

### Jar and test

```bash
./build.sh        # builds dist/agent-tabs-<version>.jar
./build.sh test   # also runs the JUnit 5 unit tests (downloads the JUnit console launcher once)
```

### Install

Copies the jar into the IntelliJ IDEA plugins folder (macOS path). Restart the IDE.

```bash
./build.sh install
```

### Release

Needs no uncommitted changes to tracked files. Tags `v<version>`, pushes and creates the GitHub release.

```bash
./build.sh release
```

JDK 21+ comes from `JAVAC`, else `/usr/libexec/java_home`, else the IDE's bundled runtime; the IDE from `IDE` (path to `…/IntelliJ IDEA.app/Contents`), by default in `~/Applications`, else `/Applications`; CI runs `./build.sh test` on pull requests and pushes to main (`test.yml`) and releases a new version on a push to main (`release.yml`).

## Notes

- Tested on IntelliJ IDEA 2025.3 (title) and 2026.3 (title + tab manager), macOS, Classic terminal engine. Tab sorting in the tab bar needs macOS merged window tabs; on Windows and Linux the same order numbers the windows (checked on Windows 11; Linux has not been run yet).

## How it compares

Agent Tabs keeps your full JetBrains IDE: no separate app and no worktrees required. With agent9s, agents run in tmux, so they keep running when the IDE restarts. Tools that solve a similar problem:

Score: fit for "many projects, each with an agent, inside a JetBrains IDE" (subjective, author's opinion, as of 2026-12). "?" means the project's own docs don't say.

| Tool | Form | Keeps your IDE | Worktree required | Agent state shown | Agents | Install | Score |
|---|---|---|---|---|---|---|---|
| **Agent Tabs** + [agent9s](https://github.com/seunggabi/claude-dashboard) | JetBrains IDE plugin (macOS tabs; Windows/Linux windows) + tmux TUI (macOS/Linux) | Yes, works inside it | No | ⏳ working / ❓ waiting / ✓ done on each tab | Claude Code (state via hooks); Codex, Gemini CLI, OpenCode via `hooks/agent-tab-state.sh` (configs unverified end to end); any CLI via a ⏳ terminal title | Marketplace or GitHub release; `brew install seunggabi/tap/claude-dashboard` | 8 |
| [Air in IDEs](https://www.jetbrains.com/air/ides/) (JetBrains, EAP) | JetBrains IDE plugin | Yes, works inside it | No (local by default; worktree and cloud are options) | ? | Codex, Junie, ACP agents; Claude Code via a terminal tab | Bundled in 2026.3; Marketplace for 2026.2 | 6 |
| [herdr](https://github.com/herdrdev/herdr) | Terminal workspace (TUI) | Runs next to it, in any terminal | No | working / blocked / idle on each pane | Claude Code, Codex, Cursor, OpenCode, Grok, and more | `brew install herdr` | 6 |
| [Orca](https://github.com/stablyai/orca) | Desktop app (macOS/Windows/Linux) + mobile | Separate app | Yes, a worktree per task | "Needs you" list + notifications | Claude Code, Codex, and other CLI agents | `brew install --cask stablyai/orca/orca` | 5 |
| [Paseo](https://github.com/getpaseo/paseo) | Desktop, mobile, web app + CLI | Separate app | No (worktree or local workspace) | ? | Claude Code, Codex, Copilot, OpenCode, Pi, and more | [paseo.sh/download](https://paseo.sh/download) or `npm i -g @getpaseo/cli` | 5 |
| [cmux](https://github.com/manaflow-ai/cmux) | macOS terminal app | Separate terminal | No | Waiting ring + unread notifications (via hooks) | Claude Code, Codex, OpenCode, and more | `brew install --cask cmux` (after `brew tap manaflow-ai/cmux`) | 5 |
| [Claude Squad](https://github.com/smtg-ai/claude-squad) | TUI (tmux) | Separate terminal | Yes, a worktree per session | Running / Ready / Paused | Claude Code, Codex, Gemini, Aider, and more | `brew install claude-squad` | 4 |

- Use **Agent Tabs + agent9s** if you work with one IntelliJ window per project (merged into tabs on macOS, separate windows on Windows/Linux), each with its own Claude Code session.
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
