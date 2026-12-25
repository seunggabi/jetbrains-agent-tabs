package seunggabi;

import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import java.util.List;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.SystemNotifications;
import com.intellij.ui.content.Content;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import javax.swing.JFrame;
import javax.swing.Timer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Appends `[●] ⏳|❓|✓ <branch>` to the project frame title. ⏳/❓ come from terminal tab titles set by the shell or Claude Code hooks. */
public final class BranchTitleInfoProvider implements ProjectActivity {
  /** Per project: the suffix last applied, the last status, and whether a ⏳→✓ finish has not been looked at yet. */
  static final class State {
    String applied = "";
    String status = "";
    volatile String branch = "";
    volatile boolean branchRead, branchReading; // .git/HEAD is read off the EDT: a slow disk must not stall the title timer
    boolean unseen;
    long lastActive;
    final long opened = System.currentTimeMillis(); // idle time counts from here until the frame is first active
    boolean compactHinted;
    int tick;
    long unseenSince; // when ● was set (ms), so the oldest unseen tab can be found
    long waitingSince; // when ❓ began (ms): claude-dashboard's epoch, else first seen here
    long statusSince; // when the status last changed (ms), counted from the IDE start
    volatile PullRequests.Pr pr = PullRequests.Pr.NONE;
    volatile String prBranch; // branch the last PR read was for
    volatile boolean prReading;
  }

  private static final Key<State> STATE = Key.create("branch.title.state");

  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    State s = new State();
    p.putUserData(STATE, s);
    // The IDE rewrites the frame title on its own events, so poll and re-apply instead of subscribing to them.
    Timer t = new Timer(1000, e -> refresh(p, s));
    t.start();
    Disposer.register(p, t::stop);
    ProjectTabs.start();
    Hibernate.start();
    Hibernate.opened(p);
    return Unit.INSTANCE;
  }

  /** Branch read by the last refresh, so other pollers do not re-read `.git/HEAD`. */
  static String cachedBranch(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? "" : s.branch;
  }

  /** True once the branch has been read at least once. */
  static boolean ready(Project p) {
    State s = p.getUserData(STATE);
    return s != null && s.branchRead && !s.status.isEmpty();
  }

  private static final java.util.Map<String, String> PATH_BRANCH = new java.util.concurrent.ConcurrentHashMap<>();
  private static final java.util.Set<String> PATH_READING = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** Branch of a folder without an open window (hibernated), re-read off the EDT on each call; "" until the first read. */
  static String cachedBranch(String path) {
    if (PATH_READING.add(path)) {
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        try {
          PATH_BRANCH.put(path, branch(path));
        } finally {
          PATH_READING.remove(path);
        }
      });
    }
    return PATH_BRANCH.getOrDefault(path, "");
  }

  /** The branch a window had when it closed, so a hibernated folder shows it before its first read. */
  static void rememberBranch(String path, String branch) {
    if (path != null && !branch.isEmpty()) PATH_BRANCH.putIfAbsent(path, branch);
  }

  /** Last time the frame was active, else when the project opened: what idle checks count from. */
  static long idleSince(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? System.currentTimeMillis() : Math.max(s.lastActive, s.opened);
  }

  static long lastActive(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? 0 : s.lastActive;
  }

  static boolean unseen(Project p) {
    State s = p.getUserData(STATE);
    return s != null && s.unseen;
  }

  static long unseenSince(Project p) {
    State s = p.getUserData(STATE);
    return s == null || !s.unseen ? 0 : s.unseenSince;
  }

  /** When the project began waiting for input (ms), 0 when it is not ❓. */
  static long waitingSince(Project p) {
    State s = p.getUserData(STATE);
    return s == null || !"❓".equals(s.status) ? 0 : s.waitingSince;
  }

  /** When the project's agent began working (ms), 0 when it is not ⏳. */
  static long workingSince(Project p) {
    State s = p.getUserData(STATE);
    return s == null || !"⏳".equals(s.status) ? 0 : s.statusSince;
  }

  /** Release-tab priority: 0 waits for input (❓), 1 working (⏳) or finished but not looked at yet, 2 idle. */
  static int attention(Project p) {
    State s = p.getUserData(STATE);
    if (s == null) return 2;
    if ("❓".equals(s.status)) return 0;
    return "⏳".equals(s.status) || s.unseen ? 1 : 2;
  }

  static PullRequests.Pr pr(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? PullRequests.Pr.NONE : s.pr;
  }

  private static void refresh(Project p, State s) {
    if (p.isDisposed()) return;
    JFrame f = WindowManager.getInstance().getFrame(p);
    if (f == null) return;
    if (!s.branchReading) {
      s.branchReading = true;
      String path = p.getBasePath();
      ApplicationManager.getApplication().executeOnPooledThread(() -> {
        try {
          s.branch = branch(path);
          s.branchRead = true;
        } finally {
          s.branchReading = false;
        }
      });
    }
    // nothing (title, ✓/❓ notifications, PR lookup) before the first read: they would all run with no branch
    if (!s.branchRead) return;
    String b = s.branch; // the last read: at most one tick old
    String st = status(p);
    if (f.isActive()) {
      s.unseen = false;
      s.lastActive = System.currentTimeMillis();
    }
    else if ("⏳".equals(s.status) && "✓".equals(st)) finished(p, s, b, "✓", "Finished");
    else if (!"❓".equals(s.status) && "❓".equals(st)) finished(p, s, b, "❓", "Waiting for your input");
    if ("❓".equals(st)) {
      long since = ClaudeSessions.waitingSince(p.getBasePath()) * 1000;
      s.waitingSince = since > 0 ? since : "❓".equals(s.status) && s.waitingSince > 0 ? s.waitingSince : System.currentTimeMillis();
    } else s.waitingSince = 0;
    if (!st.equals(s.status)) s.statusSince = System.currentTimeMillis();
    s.status = st;
    if (s.tick % 30 == 0) checkContext(p, s, st);
    if (s.tick % 60 == 59) Hibernate.minute(p, f.isActive(), Math.max(s.lastActive, s.opened));
    checkPr(p, s, b);
    s.tick++;
    String suffix = b.isEmpty() || !AdvancedSettings.getBoolean("branch.title.enabled") ? "" : " — " + (s.unseen ? "● " : "") + st + " " + alias(b) + (b.equals(s.prBranch) ? s.pr.suffix() : "") + load(p);
    String title = f.getTitle() == null ? "" : f.getTitle();
    String base = !s.applied.isEmpty() && title.endsWith(s.applied)
        ? title.substring(0, title.length() - s.applied.length()) : title;
    s.applied = suffix;
    if (!title.equals(base + suffix)) f.setTitle(base + suffix);
  }

  /**
   * An idle agent past the context threshold: one notification suggesting /compact (the Project Tabs panel sends it).
   * Never while it works; again only after the context drops below the threshold (a /compact or /clear).
   */
  private static void checkContext(Project p, State s, String st) {
    int k = AdvancedSettings.getInt("branch.tab.compact.threshold");
    if (k <= 0 || p.getBasePath() == null) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      long ctx = ClaudeSessions.info(p.getBasePath(), List.of()).context();
      if (ctx < k * 1000L) { s.compactHinted = false; return; }
      if (s.compactHinted || !"✓".equals(st) || !AdvancedSettings.getBoolean("branch.tab.notify")) return;
      s.compactHinted = true;
      SystemNotifications.getInstance().notify("Agent Tabs", "/compact? " + p.getName(),
          "Context " + ClaudeSessions.tokens(ctx) + " — " + (com.intellij.openapi.util.SystemInfo.isMac ? "Cmd+0" : "Ctrl+Alt+0") + " → /compact");
    });
  }

  /**
   * Every 60 s, and right away when the branch changes: the branch's open PR and its CI via gh, off the EDT. Not for
   * main/master or release branches, and not in an untrusted project (gh runs git, which reads the repository config).
   */
  private static void checkPr(Project p, State s, String b) {
    if (!AdvancedSettings.getBoolean("branch.tab.pr") || b.isEmpty() || detached(b) || b.equals("main") || b.equals("master") || ProjectTabs.isRelease(b, ProjectTabs.releasePattern())) {
      s.pr = PullRequests.Pr.NONE;
      s.prBranch = b;
      return;
    }
    if (s.prReading || (b.equals(s.prBranch) && s.tick % 60 != 0)) return;
    if (!b.equals(s.prBranch)) s.pr = PullRequests.Pr.NONE;
    s.prBranch = b;
    String dir = p.getBasePath();
    if (dir == null || !com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(p)) return;
    s.prReading = true;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      try {
        PullRequests.Pr pr = PullRequests.fetch(dir);
        if (b.equals(s.prBranch)) s.pr = pr; // the branch did not change meanwhile
      } finally {
        s.prReading = false;
      }
    });
  }

  // A background project's agent finished (✓) or stopped for input (❓): mark the tab and, if enabled, raise a macOS notification that opens it
  private static void finished(Project p, State s, String branch, String mark, String what) {
    if (!s.unseen) s.unseenSince = System.currentTimeMillis();
    s.unseen = true;
    if (!AdvancedSettings.getBoolean("branch.tab.notify")) return;
    String title = mark + " " + p.getName(), text = what + (branch.isEmpty() ? "" : " · " + alias(branch));
    SystemNotifications n = SystemNotifications.getInstance();
    try { // 2025.3 has no click callback: plain notification there
      n.getClass().getMethod("notify", String.class, String.class, String.class, Runnable.class)
          .invoke(n, "Agent Tabs", title, text, (Runnable) () -> ProjectTabs.focus(p));
    } catch (ReflectiveOperationException e) {
      n.notify("Agent Tabs", title, text);
    }
  }

  // Settings → Advanced Settings → Branch Title. Empty, non-matching or invalid regex → full branch name
  private static String alias(String b) {
    return alias(b, AdvancedSettings.getString("branch.title.regex"), AdvancedSettings.getString("branch.title.replacement"));
  }

  private static volatile Pattern aliasPattern;

  static String alias(String b, String re, String replacement) {
    if (re.isBlank()) return b;
    try {
      Pattern p = aliasPattern; // the title timer asks every second: compile once per setting value
      if (p == null || !p.pattern().equals(re)) aliasPattern = p = Pattern.compile(re);
      Matcher m = p.matcher(b);
      return m.find() ? m.replaceFirst(replacement) : b;
    } catch (RuntimeException e) {
      return b;
    }
  }

  /**
   * Why `replacement` cannot be used with `re` ($3 with two groups, an unknown ${name}, a trailing backslash), or null.
   * Checked against a pattern with the same groups that matches "", so no sample branch is needed.
   */
  static String replacementError(String re, String replacement) {
    if (re.isBlank() || replacement.isEmpty()) return null;
    try {
      Pattern p = Pattern.compile(re);
      StringBuilder probe = new StringBuilder();
      java.util.Set<String> names = p.namedGroups().keySet();
      for (String name : names) probe.append("(?<").append(name).append(">)");
      probe.append("()".repeat(Math.max(0, p.matcher("").groupCount() - names.size())));
      Pattern.compile(probe.toString()).matcher("").replaceFirst(replacement);
      return null;
    } catch (RuntimeException e) {
      return e.getMessage();
    }
  }

  /** A detached HEAD: branch() gives the 7-character commit. shortcut: a branch named like a short hash counts too. */
  static boolean detached(String b) {
    return b.matches("[0-9a-f]{7}");
  }

  // Opt-in: open editor count, the main per-project memory cost that can be freed without stopping terminals
  private static String load(Project p) {
    if (!AdvancedSettings.getBoolean("branch.title.load")) return "";
    int n = ProjectLoad.editors(p);
    return n == 0 ? "" : " · " + n + "📄";
  }

  static String status(Project p) {
    ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow("Terminal");
    if (tw == null) return "✓";
    String dash = ClaudeSessions.dashboardStatus(p.getBasePath()); // claude-dashboard hooks, no terminal title setup needed
    if (dash != null) return dash;
    List<String> names = new java.util.ArrayList<>();
    for (Content c : tw.getContentManager().getContents()) names.add(c.getDisplayName());
    return titleStatus(names);
  }

  /** ❓ (an agent waits for input) wins over ⏳ (working) among terminal tab titles; ✓ when neither starts one. */
  static String titleStatus(List<String> titles) {
    String st = "✓";
    for (String n : titles) {
      if (n == null) continue;
      if (n.startsWith("❓")) return "❓";
      if (n.startsWith("⏳")) st = "⏳";
    }
    return st;
  }

  /** A git repository (a `.git` folder, or a worktree's `.git` file) whose HEAD can be read. */
  static boolean gitRepo(String basePath) {
    return basePath != null && !branch(basePath).isEmpty();
  }

  static final String HOME_NAME = "IntelliJ IDEA Home";

  /**
   * The project the IDE opens on its own when the last window closes (~/IdeaProjects/IdeaHome, "IntelliJ IDEA Home"):
   * not a git repository and at that path or with that name. Normal projects without git are not this.
   */
  static boolean home(String basePath, String name, String userHome) {
    boolean at = basePath != null && userHome != null
        && Path.of(basePath).normalize().equals(Path.of(userHome, "IdeaProjects", "IdeaHome").normalize());
    return (at || HOME_NAME.equals(name)) && !gitRepo(basePath);
  }

  static boolean home(Project p) {
    return home(p.getBasePath(), p.getName(), System.getProperty("user.home"));
  }

  // Read HEAD directly to avoid a git4idea dependency. In a worktree `.git` is a `gitdir: …` file
  static String branch(String basePath) {
    try {
      Path git = Path.of(basePath, ".git");
      if (Files.isRegularFile(git)) {
        String s = Files.readString(git).trim();
        if (s.startsWith("gitdir:")) git = git.getParent().resolve(s.substring(7).trim());
      }
      String head = Files.readString(git.resolve("HEAD")).trim();
      return head.startsWith("ref: refs/heads/") ? head.substring(16) : head.substring(0, Math.min(7, head.length()));
    } catch (Exception e) {
      return "";
    }
  }
}
