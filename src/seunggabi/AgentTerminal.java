package seunggabi;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tmux pane an agent runs in: finds it by folder, reads its screen and types into it. Every key goes through
 * {@link #type} or {@link #press}, which look at the screen first, so no caller can approve a question by accident.
 * Off the EDT.
 */
final class AgentTerminal {
  enum Result { SENT, NO_AGENT, UNREADABLE, REFUSED, FAILED }

  static final AgentTerminal NONE = new AgentTerminal("");
  private static final Set<String> SHELLS = Set.of("zsh", "-zsh", "bash", "-bash", "sh", "fish", "tmux");

  /** Extra tmux arguments that pick the server; a test sets its own. */
  static volatile List<String> server = List.of();

  private final String pane;

  AgentTerminal(String pane) {
    this.pane = pane;
  }

  /** The agent of the project folder; {@link #exists} is false when there is none or it is ambiguous. */
  static AgentTerminal at(String folder) {
    String pane = folder == null ? "" : pane(ClaudeSessions.variants(folder), panes());
    return pane.isEmpty() ? NONE : new AgentTerminal(pane);
  }

  /** tmux runs, but nothing except shells in or below the folder. */
  static boolean none(String folder) {
    return none(folder, panes());
  }

  boolean exists() {
    return !pane.isEmpty();
  }

  /** Types the text (its line breaks stay in the message) and Enter, only while Claude Code's input box is on the screen. */
  Result type(String text) {
    Predicate<Screen> ready = Screen::ready;
    Result r = check(ready);
    if (r != Result.SENT) return r;
    if (tmux("send-keys", "-t", pane, "-l", "--", literal(text)) == null) return Result.FAILED;
    try {
      Thread.sleep(300); // text and Enter in one burst is taken as a paste and not submitted
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Result.FAILED;
    }
    r = check(ready); // a question may have opened meanwhile: Enter would pick its highlighted answer
    return r != Result.SENT ? r : tmux("send-keys", "-t", pane, "Enter") == null ? Result.FAILED : Result.SENT;
  }

  /** Presses one key (1, Down, Escape, ...) without Enter, only while the screen is still the one the user `saw`. */
  Result press(String key, String saw) {
    Result r = check(s -> s.text().equals(saw));
    return r != Result.SENT ? r : tmux("send-keys", "-t", pane, key) == null ? Result.FAILED : Result.SENT;
  }

  private Result check(Predicate<Screen> ok) {
    if (!exists()) return Result.NO_AGENT;
    Screen s = screen();
    return s.text().isEmpty() ? Result.UNREADABLE : ok.test(s) ? Result.SENT : Result.REFUSED;
  }

  /** Everything on the pane's screen but empty lines: what is approved must not be cut off. "" when it cannot be read. */
  Screen screen() {
    String s = exists() ? tmux("capture-pane", "-p", "-t", pane) : null;
    return new Screen(s == null ? "" : String.join("\n", s.lines().filter(x -> !x.isBlank()).map(String::stripTrailing).toList()));
  }

  record Screen(String text) {
    private static final Pattern INPUT_BOX = Pattern.compile("(?m)^─{10,}.*\\n❯.*\\n(?:(?!─{10}).*\\n){0,60}?─{10,}.*((?:\\n.*){0,8})\\z");
    private static final Pattern ASKS = Pattern.compile("(?i)esc to cancel|enter to confirm");
    private static final Pattern OPTION = Pattern.compile("(?m)^[│\\s]*(?:❯\\s*)?(\\d)\\.\\s");

    /**
     * Claude Code's input box is at the bottom, so typed text goes there. Anything else (a permission, a question with
     * or without numbers, a full-screen view) is not typed into.
     */
    boolean ready() {
      Matcher m = INPUT_BOX.matcher(text);
      return m.find() && !ASKS.matcher(m.group(1)).find();
    }

    /** A question is open and the agent stands still until it is answered. */
    boolean asks() {
      return !ready() && ASKS.matcher(text.substring(text.lastIndexOf('\n') + 1)).find();
    }

    /** The numbers the open question offers: the last run that starts at 1, so a list in the text above does not count. */
    List<String> options() {
      List<String> out = new ArrayList<>();
      Matcher m = OPTION.matcher(text);
      while (m.find()) {
        if (m.group(1).equals("1")) out.clear();
        if (Integer.parseInt(m.group(1)) == out.size() + 1) out.add(m.group(1));
      }
      return out;
    }
  }

  /**
   * Line breaks as LF, which Claude Code's input box takes as a new line; no other control character: a pasted CR would
   * submit half a message, a tab or Esc is a key. tmux takes an argument's trailing ";" as its own command separator.
   */
  static String literal(String raw) {
    String text = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ").replaceAll("[\\p{Cntrl}&&[^\n]]", "");
    return text.endsWith(";") ? text.substring(0, text.length() - 1) + "\\;" : text;
  }

  private static volatile List<String[]> panesCache;
  private static volatile long panesAt;

  /**
   * tmux panes as {id, current path, command}; empty without tmux. Every open panel asks every few seconds and they all
   * want the same list: one spawn serves them for 2.5 s (a fork from a multi-GB IDE is not free).
   */
  static List<String[]> panes() {
    List<String[]> c = panesCache;
    long now = System.nanoTime();
    if (c != null && now - panesAt < 2_500_000_000L) return c;
    List<String[]> out = new ArrayList<>();
    String text = tmux("list-panes", "-a", "-F", "#{pane_id}\t#{pane_current_path}\t#{pane_current_command}");
    if (text != null) {
      for (String line : text.split("\n")) {
        String[] f = line.split("\t", 3);
        if (f.length == 3) out.add(f);
      }
    }
    panesCache = Collections.unmodifiableList(out);
    panesAt = now;
    return panesCache;
  }

  /**
   * The pane running the agent: one in the project folder, else the only one below it (the agent was started in a
   * subfolder). Several below and none in the folder is ambiguous: "" rather than typing into the wrong session.
   */
  static String pane(Set<String> paths, List<String[]> panes) {
    String below = "";
    int n = 0;
    for (String[] f : panes) {
      if (SHELLS.contains(f[2])) continue;
      if (paths.contains(f[1])) return f[0];
      if (paths.stream().anyMatch(p -> below(f[1], p))) {
        below = f[0];
        n++;
      }
    }
    return n == 1 ? below : "";
  }

  private static boolean below(String path, String folder) {
    return path.startsWith(folder.endsWith("/") ? folder : folder + "/");
  }

  /**
   * No pane in or below the folder runs anything but a shell. False without any pane: agents may run elsewhere.
   * shortcut: an agent outside tmux is not seen while other panes exist, check terminal processes if that matters.
   */
  static boolean none(String folder, List<String[]> panes) {
    if (folder == null || panes.isEmpty()) return false;
    Set<String> paths = ClaudeSessions.variants(folder);
    return panes.stream().filter(f -> !SHELLS.contains(f[2]))
        .noneMatch(f -> paths.stream().anyMatch(p -> f[1].equals(p) || below(f[1], p)));
  }

  /**
   * Runs one tmux command: its output, or null when it fails, takes over 3 s, or no tmux or server is there.
   * -u: an IDE started from Finder has no LANG, and tmux then prints every tab in -F output as "_", so nothing parses.
   */
  static String tmux(String... args) {
    String exe = executable();
    if (exe == null || !serverMayRun(System.getenv("TMUX_TMPDIR"))) return null;
    List<String> cmd = new ArrayList<>(List.of(exe, "-u"));
    cmd.addAll(server);
    cmd.addAll(Arrays.asList(args));
    return Procs.output(new ProcessBuilder(cmd).redirectErrorStream(true), 3);
  }

  // An IDE started from Finder has no Homebrew PATH. None on Windows: tmux runs only inside WSL there
  static String executable() {
    if (com.intellij.openapi.util.SystemInfo.isWindows) return null;
    return Setup.executable(new String[]{"/opt/homebrew/bin/tmux", "/usr/local/bin/tmux", "/usr/bin/tmux", Setup.LINUXBREW + "/tmux"});
  }

  /**
   * False only when no tmux server can be running: tmux makes $TMUX_TMPDIR (or /tmp)/tmux-&lt;uid&gt; for any server, any
   * socket name. The folder outlives a stopped server, so true still means "ask tmux".
   */
  private static boolean serverMayRun(String tmuxTmpDir) {
    try {
      return serverMayRun(tmuxTmpDir, Files.getAttribute(Path.of(System.getProperty("user.home")), "unix:uid"));
    } catch (IOException | RuntimeException e) {
      return true; // unknown: ask tmux
    }
  }

  static boolean serverMayRun(String tmuxTmpDir, Object uid) {
    String base = tmuxTmpDir == null || tmuxTmpDir.isBlank() ? "/tmp" : tmuxTmpDir;
    return Files.isDirectory(Path.of(base, "tmux-" + uid));
  }
}
