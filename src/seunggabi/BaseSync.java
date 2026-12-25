package seunggabi;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * `git pull --no-rebase origin <base>` in a tab's folder, by hand (Project Tabs → Sync Base) or every
 * branch.tab.sync.minutes. A conflict is handed to the tab's Claude Code session in tmux (or a notification when there is none).
 */
final class BaseSync {
  enum Kind { SKIPPED, OK, CONFLICT, ERROR }

  record Result(Kind kind, String text) {}

  private static final Map<String, Long> LAST = new ConcurrentHashMap<>();

  private BaseSync() {}

  /** Once a minute per project (from its title poller, EDT): starts a sync when the interval has passed. */
  static void minute(Project p) {
    String dir = p.getBasePath();
    if (dir == null || !AdvancedSettings.getBoolean("branch.tab.sync") || BranchTitleInfoProvider.home(p)) return;
    long now = System.currentTimeMillis(), every = Math.max(1, AdvancedSettings.getInt("branch.tab.sync.minutes")) * 60_000L;
    Long last = LAST.putIfAbsent(dir, now); // first sight starts the clock: no pull storm when the IDE opens many windows
    if (last == null || now - last < every) return;
    LAST.put(dir, now);
    if ("⏳".equals(BranchTitleInfoProvider.status(p))) return; // the agent is editing files right now
    ApplicationManager.getApplication().executeOnPooledThread(() -> run(p, false));
  }

  /** Off the EDT. Conflict → prompt to the agent; manual runs also report every other outcome. */
  static void run(Project p, boolean manual) {
    String dir = p.getBasePath();
    if (dir == null || p.isDisposed()) return;
    if (!com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(p)) { // the repository config can run commands
      if (manual) notify(p, "Sync Base skipped: project not trusted", NotificationType.WARNING);
      return;
    }
    Result r = sync(dir, !manual, AdvancedSettings.getString("branch.tab.sync.base"));
    switch (r.kind()) {
      case OK -> { if (manual) notify(p, r.text(), NotificationType.INFORMATION); }
      case SKIPPED -> { if (manual) notify(p, r.text(), NotificationType.INFORMATION); }
      case ERROR -> notify(p, r.text(), NotificationType.WARNING);
      case CONFLICT -> {
        String pane = ClaudeSessions.info(dir, ClaudeSessions.panes()).pane();
        boolean sent = !pane.isEmpty() && ClaudeSessions.send(pane, r.text());
        notify(p, sent ? "Merge conflict sent to the agent" : "Merge conflict, not sent (no agent in tmux, or its input box is not on the screen): resolve it in " + dir,
            NotificationType.WARNING);
      }
    }
  }

  /** @param auto skip a folder with uncommitted changes (the agent or you are mid-edit); a manual run lets git decide */
  static Result sync(String dir, boolean auto, String configuredBase) {
    if (git(dir, 10, "symbolic-ref", "-q", "HEAD") == null) return new Result(Kind.SKIPPED, "Sync Base skipped: detached HEAD");
    if (git(dir, 10, "rev-parse", "-q", "--verify", "MERGE_HEAD") != null) return new Result(Kind.SKIPPED, "Sync Base skipped: a merge is in progress");
    if (auto) {
      String st = git(dir, 20, "status", "--porcelain");
      if (st == null || !st.isBlank()) return new Result(Kind.SKIPPED, "uncommitted changes");
    }
    String base = base(dir, configuredBase);
    if (base == null) return new Result(Kind.SKIPPED, "Sync Base skipped: no base branch on origin");
    if (git(dir, 120, "pull", "--no-rebase", "--no-edit", "origin", base) != null) return new Result(Kind.OK, "Merged origin/" + base);
    String conflicts = git(dir, 10, "diff", "--name-only", "--diff-filter=U");
    if (conflicts == null || conflicts.isBlank()) return new Result(Kind.ERROR, "git pull origin " + base + " failed in " + dir);
    return new Result(Kind.CONFLICT, prompt(base, conflicts.strip().lines().toList()));
  }

  /** Configured name, else origin's release, origin's default branch, main, master: the first that exists. */
  static String base(String dir, String configured) {
    if (configured != null && !configured.isBlank() && !configured.strip().startsWith("-")) return configured.strip(); // "-x" would be a git option
    String head = git(dir, 10, "symbolic-ref", "-q", "refs/remotes/origin/HEAD");
    String def = head != null && head.strip().startsWith("refs/remotes/origin/") ? head.strip().substring(20) : "";
    return pick(def, b -> git(dir, 10, "rev-parse", "-q", "--verify", "refs/remotes/origin/" + b) != null);
  }

  static String pick(String originHead, java.util.function.Predicate<String> existsOnOrigin) {
    if (existsOnOrigin.test("release")) return "release";
    if (!originHead.isEmpty()) return originHead;
    for (String b : new String[]{"main", "master"}) if (existsOnOrigin.test(b)) return b;
    return null;
  }

  // One line: tmux send-keys -l types a newline as Enter and would submit half a prompt
  static String prompt(String base, List<String> files) {
    return "git pull origin " + base + " stopped on merge conflicts in: " + String.join(", ", files)
        + ". Resolve them keeping the intent of both sides, run the tests, then commit the merge. Do not abort the merge or discard changes.";
  }

  private static String git(String dir, long seconds, String... args) {
    String[] cmd = new String[args.length + 1];
    cmd[0] = "git";
    System.arraycopy(args, 0, cmd, 1, args.length);
    ProcessBuilder pb = new ProcessBuilder(cmd).directory(Path.of(dir).toFile());
    if (!com.intellij.openapi.util.SystemInfo.isWindows) { // an IDE started from Finder has no Homebrew PATH
      pb.environment().put("PATH", "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:" + Setup.LINUXBREW);
    }
    pb.environment().put("GIT_TERMINAL_PROMPT", "0"); // never wait for credentials
    pb.environment().put("GIT_EDITOR", "true");
    pb.redirectError(ProcessBuilder.Redirect.DISCARD);
    return Procs.output(pb, seconds);
  }

  private static void notify(Project p, String text, NotificationType type) {
    new Notification("Agent Tabs", p.getName() + ": " + text, type).notify(p);
  }
}
