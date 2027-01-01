package seunggabi;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One-click setup: notifications that install agent9s (formerly claude-dashboard), run its hook setup, and introduce the shortcuts. Each
 * action only runs when the user clicks it; commands run in a visible terminal tab.
 */
public final class Setup implements ProjectActivity {
  /** Bump to show the getting-started notification again; not the plugin version. */
  static final String VERSION = "1.0.0";
  private static final String WELCOMED = "branch.tab.welcomed";
  // the repository and the Homebrew formula still have the old name
  private static final String REPO = "https://github.com/seunggabi/claude-dashboard";
  private static final String TABBING = "AppleWindowTabbingMode";
  /** An action that Project Window Tabs (plugin id seunggabi.window-tabs) registers: present only while it is installed and enabled. */
  private static final String WINDOW_TABS_ACTION = "WindowTabs.Stack";
  /** Id of the Settings → Plugins page; matched by id so no internal plugin-manager class is referenced. */
  private static final String PLUGINS_PAGE = "preferences.pluginManager";
  private static final String WINDOW_TABS_SUGGESTED = "agent.tabs.window.tabs.suggested";
  private static boolean missingShown, hookShown, welcomeShown, windowTabsShown;

  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    preloadTabbing();
    ApplicationManager.getApplication().invokeLater(() -> {
      welcome(p);
      suggestWindowTabs(p);
      String dash = dashboard();
      if (dash == null) dashboardMissing(p);
      else if (!hooked()) hookMissing(p, dash);
    }, p.getDisposed());
    return Unit.INSTANCE;
  }

  // Homebrew on macOS (Apple silicon, Intel) and on Linux; an IDE started from the Dock or a desktop entry may lack them on PATH
  static final String LINUXBREW = "/home/linuxbrew/.linuxbrew/bin";

  /**
   * The path of agent9s, else of claude-dashboard (its name up to v0.27.1), or null. Here (not in AgentStarter) so it works without the terminal plugin. Never on
   * Windows: it needs tmux, which runs only inside WSL there, out of the IDE's reach.
   */
  static String dashboard() {
    if (SystemInfo.isWindows) return null;
    return executable(dashboardCandidates(System.getProperty("user.home")));
  }

  /** Where agent9s may be, then the same folders for the old name: newer versions install both, older ones only the old. */
  static String[] dashboardCandidates(String home) {
    String[] dirs = {"/opt/homebrew/bin", "/usr/local/bin", home + "/.local/bin", home + "/go/bin", LINUXBREW};
    return Stream.of("agent9s", "claude-dashboard").flatMap(name -> Stream.of(dirs).map(d -> d + "/" + name)).toArray(String[]::new);
  }

  static String brew() {
    if (SystemInfo.isWindows) return null;
    return executable(new String[]{"/opt/homebrew/bin/brew", "/usr/local/bin/brew", LINUXBREW + "/brew"});
  }

  /** First candidate that is an executable file, or null. */
  static String executable(String[] candidates) {
    for (String c : candidates) if (Files.isExecutable(Path.of(c))) return c;
    return null;
  }

  /** `name` (name.exe on Windows) in one of the PATH entries, or null. */
  static String onPath(String name, String path, boolean windows) {
    if (path == null) return null;
    for (String dir : path.split(windows ? ";" : ":")) {
      if (dir.isBlank()) continue;
      try {
        Path f = Path.of(dir.trim(), windows ? name + ".exe" : name);
        if (Files.isRegularFile(f) && Files.isExecutable(f)) return f.toString();
      } catch (java.nio.file.InvalidPathException ignored) {
        // a malformed PATH entry
      }
    }
    return null;
  }

  private static final Pattern HOOK = Pattern.compile("(agent9s|claude-dashboard) hook");

  /** The hooks are in ~/.claude/settings.json once `agent9s setup` (or `claude-dashboard setup`) ran. */
  static boolean hooked() {
    try {
      return hooked(Files.readString(Path.of(System.getProperty("user.home"), ".claude", "settings.json")));
    } catch (IOException e) {
      return false;
    }
  }

  /** Claude Code's settings call the hook by either name: agent9s setup renames the hooks of an older version. */
  static boolean hooked(String settings) {
    return HOOK.matcher(settings).find();
  }

  /**
   * Once per IDE session: Install runs brew in a terminal tab, or opens the project page without Homebrew. Not on
   * Windows, where agent9s (tmux) needs WSL; terminal titles give ⏳ / ✓ there.
   */
  static synchronized void dashboardMissing(Project p) {
    if (missingShown || p.isDisposed() || SystemInfo.isWindows) return;
    missingShown = true;
    String brew = brew();
    Notification n = new Notification("Agent Tabs", "agent9s is not installed",
        "agent9s (formerly claude-dashboard) gives each project tab a tmux Claude session: ⏳ / ❓ / ✓ in the title, context and /compact in Project Tabs.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring(brew != null ? "Install" : "Open install page", () -> {
      if (brew == null) BrowserUtil.browse(REPO);
      else terminal(p, installCommand(brew));
    }));
    n.notify(p);
  }

  /** Ends in the old command: every version has it, agent9s only those after v0.27.1. */
  static String installCommand(String brew) {
    return "'" + brew + "' install seunggabi/tap/claude-dashboard && claude-dashboard setup";
  }

  /** The command this user has, from its path: agent9s or claude-dashboard. */
  static String commandName(String dash) {
    return Path.of(dash).getFileName().toString();
  }

  static synchronized void hookMissing(Project p, String dash) {
    if (hookShown || p.isDisposed()) return;
    hookShown = true;
    String name = commandName(dash);
    Notification n = new Notification("Agent Tabs", name + " hooks are not set up",
        "Run <code>" + name + " setup</code> once so the tabs show when Claude works (⏳) or waits for you (❓).",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring("Run setup", () -> terminal(p, "'" + dash + "' setup")));
    n.notify(p);
  }

  /**
   * Windows and Linux have no merged window tabs: suggest the companion plugin Project Window Tabs once, unless it is installed.
   * It shows the projects as a tab strip in the same order and with the same ⏳ / ❓ / ✓ titles. Public API only (the
   * Marketplace rejects PluginManagerCore / PluginManagerConfigurable): installed = its action is registered, and Install
   * opens Settings → Plugins, where the user searches for it.
   */
  static synchronized void suggestWindowTabs(Project p) {
    PropertiesComponent props = PropertiesComponent.getInstance();
    if (SystemInfo.isMac || windowTabsShown || props.getBoolean(WINDOW_TABS_SUGGESTED) || p.isDisposed()) return;
    if (ActionManager.getInstance().getAction(WINDOW_TABS_ACTION) != null) return;
    windowTabsShown = true;
    props.setValue(WINDOW_TABS_SUGGESTED, true);
    Notification n = new Notification("Agent Tabs", "Project windows as tabs",
        "Project Window Tabs stacks the project windows in one place and adds a tab strip in Agent Tabs order, "
            + "with the same ⏳ / ❓ / ✓ state, like merged window tabs on macOS. "
            + "Install opens Settings → Plugins: search the Marketplace tab for \"Project Window Tabs\".",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring("Install", () -> ShowSettingsUtil.getInstance()
        .showSettingsDialog(p, c -> c instanceof SearchableConfigurable s && PLUGINS_PAGE.equals(s.getId()), null)));
    n.addAction(NotificationAction.createSimpleExpiring("Learn more",
        () -> BrowserUtil.browse("https://github.com/seunggabi/jetbrains-window-tabs")));
    n.notify(p);
  }

  /** Getting started, once per plugin version. */
  static synchronized void welcome(Project p) {
    PropertiesComponent props = PropertiesComponent.getInstance();
    if (welcomeShown || VERSION.equals(props.getValue(WELCOMED)) || p.isDisposed()) return;
    welcomeShown = true;
    props.setValue(WELCOMED, VERSION);
    Notification n = new Notification("Agent Tabs", "Agent Tabs",
        Shortcuts.summary(Shortcuts.os(SystemInfo.isMac, SystemInfo.isWindows)) + ".<br>"
            + "Idle projects can hibernate and wake from the Project Tabs window.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimple("Open settings",
        () -> ShowSettingsUtil.getInstance().showSettingsDialog(p, BranchTabConfigurable.class)));
    n.addAction(NotificationAction.createSimple("Open Project Tabs", () -> {
      if (p.isDisposed()) return;
      ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow(ProjectLoad.TOOL_WINDOW);
      if (tw != null) tw.show();
    }));
    n.notify(p);
  }

  private static void terminal(Project p, String cmd) {
    if (p.isDisposed()) return;
    try {
      AgentStarter.run(p, System.getProperty("user.home"), "Setup", cmd);
    } catch (NoClassDefFoundError e) {
      Messages.showInfoMessage(p, "The Terminal plugin is disabled. Run this in a terminal:\n" + cmd, "Agent Tabs");
    }
  }

  /** Last value read or written, so the Settings page does not run `defaults` on the EDT; null until first read. */
  private static volatile Boolean tabbing;

  private static final java.util.regex.Pattern BUNDLE_ID =
      java.util.regex.Pattern.compile("<key>CFBundleIdentifier</key>\\s*<string>([^<]+)</string>");

  /**
   * The IDE's bundle id from its Info.plist (PyCharm, WebStorm, IDEA CE…: each has its own defaults domain); IDEA when
   * unknown. Not __CFBundleIdentifier: that names whatever launched the process, e.g. Terminal for `idea` from a shell.
   */
  static String bundleId(String infoPlist) {
    java.util.regex.Matcher m = infoPlist == null ? null : BUNDLE_ID.matcher(infoPlist);
    return m != null && m.find() ? m.group(1).trim() : "com.jetbrains.intellij";
  }

  private static volatile String domain;

  private static String domain() {
    String d = domain;
    if (d == null) {
      String plist;
      try {
        plist = java.nio.file.Files.readString(java.nio.file.Path.of(com.intellij.openapi.application.PathManager.getHomePath(), "Info.plist"));
      } catch (IOException | RuntimeException e) {
        plist = null;
      }
      domain = d = bundleId(plist);
    }
    return d;
  }

  // macOS: open new project windows as tabs of the current window (read at IDE start)
  static boolean tabbing() {
    Boolean t = tabbing;
    if (t == null) tabbing = t = SystemInfo.isMac && "always".equals(defaults("read", domain(), TABBING));
    return t;
  }

  /** Reads the setting off the EDT ahead of the Settings page. */
  static void preloadTabbing() {
    if (SystemInfo.isMac) ApplicationManager.getApplication().executeOnPooledThread(Setup::tabbing);
  }

  static void setTabbing(boolean on) {
    if (!SystemInfo.isMac) return;
    tabbing = on;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      if (on) defaults("write", domain(), TABBING, "always");
      else defaults("delete", domain(), TABBING);
    });
  }

  private static String defaults(String... args) {
    String[] cmd = new String[args.length + 1];
    cmd[0] = "/usr/bin/defaults";
    System.arraycopy(args, 0, cmd, 1, args.length);
    String out = Procs.output(new ProcessBuilder(cmd).redirectErrorStream(true), 5);
    return out == null ? "" : out.trim();
  }
}
