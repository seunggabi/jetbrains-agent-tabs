package seunggabi;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The open pull request of a project's current branch and its CI state, read with the GitHub CLI. Called off the EDT. */
final class PullRequests {
  /** number 0 = no open PR; ci is ✗ / ⏳ / ✓ or "" when there are no checks. */
  record Pr(int number, String ci) {
    static final Pr NONE = new Pr(0, "");

    /** "#123 ✓" for the panel. */
    String label() {
      return number == 0 ? "" : ("#" + number + " " + ci).trim();
    }

    /** " #123✓" for the window title. */
    String suffix() {
      return number == 0 ? "" : " #" + number + ci;
    }
  }

  private static final Pattern NUMBER = Pattern.compile("\"number\"\\s*:\\s*(\\d+)");
  private static final Pattern STATE = Pattern.compile("\"state\"\\s*:\\s*\"([A-Z_]*)\"");
  private static final Pattern ITEM = Pattern.compile("\\{([^{}]*)}");
  private static final Pattern CONCLUSION = Pattern.compile("\"conclusion\"\\s*:\\s*\"([A-Z_]*)\"");
  private static final Pattern STATUS = Pattern.compile("\"status\"\\s*:\\s*\"([A-Z_]*)\"");
  private static final java.util.Set<String> FAILED = java.util.Set.of(
      "FAILURE", "ERROR", "CANCELLED", "TIMED_OUT", "ACTION_REQUIRED", "STARTUP_FAILURE");

  private PullRequests() {}

  /** `gh pr view` in the project folder; Pr.NONE when gh is missing, the folder is not a GitHub repo, or there is no open PR. */
  static Pr fetch(String dir) {
    String gh = gh();
    if (gh == null || dir == null) return Pr.NONE;
    try {
      ProcessBuilder pb = new ProcessBuilder(gh, "pr", "view", "--json", "number,state,statusCheckRollup").directory(Path.of(dir).toFile());
      // An IDE started from Finder has no Homebrew PATH, and gh runs git; Windows keeps its own PATH
      if (!com.intellij.openapi.util.SystemInfo.isWindows) {
        pb.environment().put("PATH", "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:" + Setup.LINUXBREW);
      }
      pb.environment().put("GH_PROMPT_DISABLED", "1");
      pb.environment().put("GH_NO_UPDATE_NOTIFIER", "1");
      pb.redirectError(ProcessBuilder.Redirect.DISCARD);
      String out = Procs.output(pb, 20);
      return out == null ? Pr.NONE : parse(out);
    } catch (RuntimeException e) {
      return Pr.NONE;
    }
  }

  /** Only open PRs count; a merged or closed one on the branch is left out. */
  static Pr parse(String json) {
    int roll = json.indexOf("\"statusCheckRollup\"");
    String head = roll < 0 ? json : json.substring(0, roll) + rollupTail(json, roll);
    Matcher n = NUMBER.matcher(json), s = STATE.matcher(head);
    if (!n.find() || !s.find() || !"OPEN".equals(s.group(1))) return Pr.NONE;
    return new Pr(Integer.parseInt(n.group(1)), roll < 0 ? "" : ci(rollup(json, roll)));
  }

  // The PR's own "state" may come after the rollup array, whose items have "state" too: drop the array when looking for it
  private static String rollupTail(String json, int roll) {
    int end = json.indexOf(']', roll);
    return end < 0 ? "" : json.substring(end + 1);
  }

  private static String rollup(String json, int roll) {
    int start = json.indexOf('[', roll), end = json.indexOf(']', roll);
    return start < 0 || end < start ? "" : json.substring(start + 1, end);
  }

  /**
   * CI over the rollup items (check runs carry status/conclusion, commit statuses carry state): any failure → ✗, else any
   * still running → ⏳, else ✓; "" when there are no checks.
   */
  static String ci(String items) {
    boolean any = false, pending = false;
    Matcher m = ITEM.matcher(items);
    while (m.find()) {
      String it = m.group(1);
      any = true;
      String c = find(CONCLUSION, it), st = find(STATE, it), status = find(STATUS, it);
      String result = !c.isEmpty() ? c : st;
      if (FAILED.contains(result)) return "✗";
      if (result.equals("PENDING") || result.equals("EXPECTED")
          || (!status.isEmpty() && !status.equals("COMPLETED")) || result.isEmpty()) pending = true;
    }
    return !any ? "" : pending ? "⏳" : "✓";
  }

  private static String find(Pattern p, String s) {
    Matcher m = p.matcher(s);
    return m.find() ? m.group(1) : "";
  }

  // Homebrew first (macOS), then the Linux package and Linuxbrew paths; on Windows the installer's folder or PATH
  private static String gh() {
    if (com.intellij.openapi.util.SystemInfo.isWindows) {
      String c = Setup.executable(new String[]{System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files") + "\\GitHub CLI\\gh.exe"});
      return c != null ? c : Setup.onPath("gh", System.getenv("PATH"), true);
    }
    return Setup.executable(new String[]{"/opt/homebrew/bin/gh", "/usr/local/bin/gh", "/usr/bin/gh", Setup.LINUXBREW + "/gh"});
  }
}
