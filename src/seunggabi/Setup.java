package seunggabi;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * One-click setup: notifications that install claude-dashboard, run its hook setup, and introduce the shortcuts. Each
 * action only runs when the user clicks it; commands run in a visible terminal tab.
 */
public final class Setup implements ProjectActivity {
  /** Bump to show the getting-started notification again; not the plugin version. */
  static final String VERSION = "1.0.0";
  private static final String WELCOMED = "branch.tab.welcomed";
  private static final String REPO = "https://github.com/seunggabi/claude-dashboard";
  private static final String TABBING = "AppleWindowTabbingMode";
  private static boolean missingShown, hookShown, welcomeShown;

  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    ApplicationManager.getApplication().invokeLater(() -> {
      welcome(p);
      String dash = dashboard();
      if (dash == null) dashboardMissing(p);
      else if (!hooked()) hookMissing(p, dash);
    }, p.getDisposed());
    return Unit.INSTANCE;
  }

  // Homebrew on macOS (Apple silicon, Intel) and on Linux; an IDE started from the Dock or a desktop entry may lack them on PATH
  static final String LINUXBREW = "/home/linuxbrew/.linuxbrew/bin";

  /**
   * claude-dashboard's path, or null. Here (not in AgentStarter) so it works without the terminal plugin. Never on
   * Windows: it needs tmux, which runs only inside WSL there, out of the IDE's reach.
   */
  static String dashboard() {
    if (SystemInfo.isWindows) return null;
    String home = System.getProperty("user.home");
    return executable(new String[]{"/opt/homebrew/bin/claude-dashboard", "/usr/local/bin/claude-dashboard",
        home + "/.local/bin/claude-dashboard", home + "/go/bin/claude-dashboard", LINUXBREW + "/claude-dashboard"});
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

  /** claude-dashboard's hooks are in ~/.claude/settings.json once `claude-dashboard setup` ran. */
  static boolean hooked() {
    try {
      return Files.readString(Path.of(System.getProperty("user.home"), ".claude", "settings.json")).contains("claude-dashboard hook");
    } catch (IOException e) {
      return false;
    }
  }

  /**
   * Once per IDE session: Install runs brew in a terminal tab, or opens the project page without Homebrew. Not on
   * Windows, where claude-dashboard (tmux) needs WSL; terminal titles give ⏳ / ✓ there.
   */
  static synchronized void dashboardMissing(Project p) {
    if (missingShown || p.isDisposed() || SystemInfo.isWindows) return;
    missingShown = true;
    String brew = brew();
    Notification n = new Notification("Agent Tabs", "claude-dashboard is not installed",
        "It gives each project tab a tmux Claude session: ⏳ / ❓ / ✓ in the title, context and /compact in Project Tabs.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring(brew != null ? "Install" : "Open install page", () -> {
      if (brew == null) BrowserUtil.browse(REPO);
      else terminal(p, "'" + brew + "' install seunggabi/tap/claude-dashboard && claude-dashboard setup");
    }));
    n.notify(p);
  }

  static synchronized void hookMissing(Project p, String dash) {
    if (hookShown || p.isDisposed()) return;
    hookShown = true;
    Notification n = new Notification("Agent Tabs", "claude-dashboard hooks are not set up",
        "Run <code>claude-dashboard setup</code> once so the tabs show when Claude works (⏳) or waits for you (❓).",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring("Run setup", () -> terminal(p, "'" + dash + "' setup")));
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

  // macOS: open new project windows as tabs of the current window (read at IDE start)
  static boolean tabbing() {
    return SystemInfo.isMac && "always".equals(defaults("read", "com.jetbrains.intellij", TABBING));
  }

  static void setTabbing(boolean on) {
    if (!SystemInfo.isMac) return;
    if (on) defaults("write", "com.jetbrains.intellij", TABBING, "always");
    else defaults("delete", "com.jetbrains.intellij", TABBING);
  }

  private static String defaults(String... args) {
    String[] cmd = new String[args.length + 1];
    cmd[0] = "/usr/bin/defaults";
    System.arraycopy(args, 0, cmd, 1, args.length);
    try {
      Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
      String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      return pr.waitFor(5, TimeUnit.SECONDS) && pr.exitValue() == 0 ? out : "";
    } catch (IOException e) {
      return "";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "";
    }
  }
}
