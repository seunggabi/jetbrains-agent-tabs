package seunggabi;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Claude Code sessions per project, read from outside: the newest transcript under ~/.claude/projects/&lt;slug&gt; gives the
 * model and the context size of the last turn. The tmux side, reading and typing, is {@link AgentTerminal}.
 * Called off the EDT.
 */
final class ClaudeSessions {
  record Info(String model, long context, long in, long out) {
    static final Info NONE = new Info("", 0, 0, 0);
  }

  /** Running totals per transcript, read on from the last offset; requestId dedupes a response split over lines. */
  static final class Totals {
    long offset, in, out;
    boolean skipping; // inside a line longer than one read: drop it up to its newline
    boolean behind; // a backlog is still being drained: `turn` is not the file's last turn yet
    Info turn = Info.NONE; // model and context of the newest assistant line with real usage, not the line (can be MBs)
    final Set<String> seen = new java.util.HashSet<>();
  }

  private static final java.util.Map<Path, Totals> TOTALS = new java.util.concurrent.ConcurrentHashMap<>();
  private static final Pattern OUTPUT = Pattern.compile("\"output_tokens\":(\\d+)");
  private static final Pattern REQUEST = Pattern.compile("\"requestId\":\"([^\"]+)\"");
  // unrolled and possessive: an alternation inside * recurses once per character and overflows the stack on a long prompt
  static final Pattern USER_TEXT = Pattern.compile("\"message\":\\{\"role\":\"user\",\"content\":\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"");

  private static final Pattern MODEL = Pattern.compile("\"model\":\"([^\"]+)\"");
  private static final Pattern INPUT = Pattern.compile("\"input_tokens\":(\\d+)");
  private static final Pattern CACHE_CREATE = Pattern.compile("\"cache_creation_input_tokens\":(\\d+)");
  private static final Pattern CACHE_READ = Pattern.compile("\"cache_read_input_tokens\":(\\d+)");
  private static final int TAIL = 512 * 1024;

  private ClaudeSessions() {}

  /** A session's claude-dashboard state and the epoch second it entered it (0 when not given). */
  record DashState(String state, long since) {}

  /** claude-dashboard's per-session state (tmux option @claude_state, set by `claude-dashboard hook`) by session path. */
  private static volatile java.util.Map<String, DashState> states = java.util.Map.of();

  /** Re-reads every tmux session's @claude_state; run every 2 s off the EDT. */
  static void refreshStates() {
    // a throw out of a scheduleWithFixedDelay task cancels every later run, and the marks would stop updating for good
    try {
      String text = AgentTerminal.tmux("list-sessions", "-F", "#{session_path}\t#{@claude_state}");
      states = text == null ? java.util.Map.of() : parseSessions(text);
    } catch (RuntimeException e) {
      states = java.util.Map.of();
    }
  }

  /** `tmux list-sessions -F '#{session_path}\t#{@claude_state}'` output → state by session path; sessions without a state are left out. */
  static java.util.Map<String, DashState> parseSessions(String text) {
    java.util.Map<String, DashState> m = new java.util.HashMap<>();
    for (String line : text.split("\n")) {
      String[] f = line.split("\t", 2);
      if (f.length == 2 && !f[1].isBlank()) m.merge(f[0], parseState(f[1].trim()), ClaudeSessions::stronger);
    }
    return m;
  }

  /** `waiting:1765000000` → (waiting, 1765000000); a missing or bad epoch is 0. */
  static DashState parseState(String v) {
    String[] f = v.split(":", 2);
    long since = 0;
    if (f.length == 2) {
      try { since = Long.parseLong(f[1].trim()); } catch (NumberFormatException ignored) { /* no epoch */ }
    }
    return new DashState(f[0], since);
  }

  // Two sessions in one folder: the more urgent state wins; between equals, the one that has been in it longest
  static DashState stronger(DashState x, DashState y) {
    int a = rank(x.state()), b = rank(y.state());
    if (a != b) return a > b ? x : y;
    if (x.since() == 0) return y;
    return y.since() == 0 || x.since() <= y.since() ? x : y;
  }

  static int rank(String st) {
    return "waiting".equals(st) ? 2 : "active".equals(st) ? 1 : 0;
  }

  /** ❓ / ⏳ / ✓ from claude-dashboard for the project, or null when no session of it reports a state. */
  static String dashboardStatus(String basePath) {
    DashState d = find(states, basePath);
    return d == null ? null : mark(d.state());
  }

  /** waiting → ❓, active → ⏳, anything else (idle) → ✓. */
  static String mark(String state) {
    return "waiting".equals(state) ? "❓" : "active".equals(state) ? "⏳" : "✓";
  }

  /** The state of the session at the project folder, by its path as given or resolved (/tmp → /private/tmp); null when none. */
  static DashState find(java.util.Map<String, DashState> byPath, String basePath) {
    if (basePath == null) return null;
    for (String path : variants(basePath)) {
      DashState d = byPath.get(path);
      if (d != null) return d;
    }
    return null;
  }

  /** claude-dashboard names its tmux sessions with this prefix (cd-&lt;name or path&gt;). */
  static final String SESSION_PREFIX = "cd-";

  /**
   * Whether a claude-dashboard tmux session runs in the project folder (any state, also none yet): one-shot
   * `tmux list-sessions`, off the EDT. False without tmux or on any error.
   */
  static boolean sessionExists(String basePath) {
    if (basePath == null) return false;
    String text = AgentTerminal.tmux("list-sessions", "-F", "#{session_name}\t#{session_path}");
    if (text == null) return false;
    try {
      return hasSession(text, variants(basePath));
    } catch (RuntimeException e) {
      return false;
    }
  }

  /** `tmux list-sessions -F '#{session_name}\t#{session_path}'` output has a claude-dashboard session at one of paths. */
  static boolean hasSession(String text, Set<String> paths) {
    for (String line : text.split("\n")) {
      String[] f = line.split("\t", 2);
      if (f.length == 2 && f[0].startsWith(SESSION_PREFIX) && paths.contains(f[1].trim())) return true;
    }
    return false;
  }

  /** Epoch seconds since claude-dashboard reports the project as waiting for input; 0 when not waiting or unknown. */
  static long waitingSince(String basePath) {
    DashState d = find(states, basePath);
    return d != null && "waiting".equals(d.state()) ? d.since() : 0;
  }

  private static final Pattern LIMIT = Pattern.compile("\"(five_hour|seven_day)\"\\s*:\\s*\\{([^}]*)}");
  private static final Pattern USED = Pattern.compile("\"used_percentage\"\\s*:\\s*([0-9.]+)");
  private static final Pattern RESETS = Pattern.compile("\"resets_at\"\\s*:\\s*([0-9]+)");

  /**
   * Claude Code plan limits from the newest statusLine stdin the HUD cached (~/.claude/hud/cache/stdin.&lt;session&gt;.json):
   * "5h 34% (resets 2h10m) · 7d 53% (resets 3d4h)"; empty when there is no such file or field. Off the EDT.
   */
  static String rateLimits() {
    Path dir = Path.of(System.getProperty("user.home"), ".claude", "hud", "cache");
    if (!Files.isDirectory(dir)) return "";
    Optional<Path> newest;
    try (Stream<Path> s = Files.list(dir)) {
      newest = s.filter(f -> { String n = f.getFileName().toString(); return n.startsWith("stdin.") && n.endsWith(".json"); })
          .max(Comparator.comparingLong(f -> f.toFile().lastModified()));
    } catch (IOException e) {
      return "";
    }
    if (newest.isEmpty()) return "";
    try {
      return rateLimits(Files.readString(newest.get()), System.currentTimeMillis() / 1000);
    } catch (IOException | RuntimeException e) {
      return "";
    }
  }

  static String rateLimits(String json, long nowSec) {
    int i = json.indexOf("\"rate_limits\"");
    if (i < 0) return "";
    List<String> parts = new ArrayList<>();
    Matcher m = LIMIT.matcher(json);
    m.region(i, json.length());
    while (m.find() && parts.size() < 2) {
      Matcher u = USED.matcher(m.group(2)), r = RESETS.matcher(m.group(2));
      if (!u.find()) continue;
      String part = ("five_hour".equals(m.group(1)) ? "5h " : "7d ") + Math.round(Double.parseDouble(u.group(1))) + "%";
      if (r.find()) {
        long left = Long.parseLong(r.group(1)) - nowSec;
        if (left <= 0) continue; // the window has rolled over since the HUD cached it: the percentage is stale
        part += " (resets " + duration(left) + ")";
      }
      parts.add(part);
    }
    return String.join(" · ", parts);
  }

  /** 45s, 7m, 2h10m, 3d4h. */
  static String duration(long sec) {
    if (sec < 60) return Math.max(sec, 0) + "s";
    if (sec < 3600) return sec / 60 + "m";
    if (sec < 86400) return sec / 3600 + "h" + (sec % 3600 / 60 > 0 ? sec % 3600 / 60 + "m" : "");
    return sec / 86400 + "d" + (sec % 86400 / 3600 > 0 ? sec % 86400 / 3600 + "h" : "");
  }

  static Info info(String basePath) {
    if (basePath == null) return Info.NONE;
    Optional<Path> transcript = transcript(variants(basePath));
    if (transcript.isEmpty()) return Info.NONE;
    Totals t = totals(transcript.get());
    Info last;
    long in, out;
    synchronized (t) { // another project's reader may be rewinding it
      last = t.behind ? null : t.turn;
      in = t.in;
      out = t.out;
    }
    if (last == null) last = turn(lastUsage(transcript.get()));
    return new Info(last.model(), last.context(), in, out);
  }

  /** Model and context of an assistant usage line; nothing for null. */
  private static Info turn(String line) {
    if (line == null) return Info.NONE;
    Matcher m = MODEL.matcher(line);
    return new Info(m.find() ? m.group(1) : "", num(INPUT, line) + num(CACHE_CREATE, line) + num(CACHE_READ, line), 0, 0);
  }

  // in = new input (input + cache writes); cache reads are re-sent context and would dwarf it
  private static Totals totals(Path f) {
    return totals(f, TOTALS.computeIfAbsent(f, k -> new Totals()), 4 << 20);
  }

  /**
   * Adds the complete lines after t.offset, at most `cap` bytes per call: a big backlog drains over several rounds
   * instead of one allocation per projects read in parallel. The offset moves by bytes up to the last newline, never
   * by re-encoding decoded text (invalid UTF-8 would make it drift).
   */
  static Totals totals(Path f, Totals t, int cap) {
    synchronized (t) {
      try (RandomAccessFile raf = new RandomAccessFile(f.toFile(), "r")) {
        long len = raf.length();
        if (len < t.offset) { // rewritten: start over
          t.offset = t.in = t.out = 0;
          t.seen.clear();
          t.skipping = false;
          t.turn = Info.NONE;
        }
        t.behind = len != t.offset; // early returns below leave it set: the tail read stands in
        if (!t.behind) return t;
        byte[] buf = new byte[(int) Math.min(len - t.offset, cap)];
        raf.seek(t.offset);
        raf.readFully(buf);
        int from = 0;
        if (t.skipping) {
          int nl = 0;
          while (nl < buf.length && buf[nl] != '\n') nl++;
          if (nl == buf.length) { t.offset += buf.length; return t; }
          from = nl + 1;
          t.skipping = false;
        }
        int end = buf.length - 1; // keep a half-written last line for the next round
        while (end >= from && buf[end] != '\n') end--;
        if (end < from) {
          if (from == 0 && buf.length == cap) { t.offset += cap; t.skipping = true; } // one line longer than a read
          else t.offset += from;
          return t;
        }
        for (String l : new String(buf, from, end - from, StandardCharsets.UTF_8).split("\n")) {
          if (!l.contains("\"type\":\"assistant\"") || !l.contains("\"usage\"")) continue;
          if (!l.contains("\"model\":\"<synthetic>\"")) t.turn = turn(l);
          Matcher r = REQUEST.matcher(l);
          if (r.find() && !t.seen.add(r.group(1))) continue;
          t.in += num(INPUT, l) + num(CACHE_CREATE, l);
          t.out += num(OUTPUT, l);
        }
        t.offset += end + 1;
        t.behind = t.offset < len;
      } catch (IOException ignored) {
        // retry next round
      }
      return t;
    }
  }

  /** Your last messages in the project's newest transcript, oldest first. */
  static List<String> recentPrompts(String basePath, int n) {
    List<String> all = chat(basePath).stream().filter(m -> m.who().equals("user")).map(Msg::text)
        .map(s -> s.length() > 500 ? s.substring(0, 500) + "…" : s).toList();
    return all.subList(Math.max(0, all.size() - n), all.size());
  }

  /** One chat line: who is "user", "agent" or "tool" (a run of tool calls, names only); time in epoch ms, 0 if unknown. */
  record Msg(String who, String text, long time) {}

  private static final Pattern TEXT_BLOCK = Pattern.compile("\\{\"type\":\"text\",\"text\":\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"");
  private static final Pattern TOOL_NAME = Pattern.compile("\"type\":\"tool_use\",\"id\":\"[^\"]*\",\"name\":\"([^\"]+)\"");
  private static final Pattern PROMPT = Pattern.compile("\"prompt\":\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"");
  private static final Pattern CONTENT = Pattern.compile("\"content\":\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"");
  private static final Pattern TIMESTAMP = Pattern.compile("\"timestamp\":\"(\\d{4}-[^\"]+Z)\"");
  private static final Pattern COMMAND = Pattern.compile("<command-name>(.*?)</command-name>");
  private static final Pattern ARGS = Pattern.compile("(?s)<command-args>(.*?)</command-args>");
  private static final Pattern BASH = Pattern.compile("(?s)<bash-input>(.*?)</bash-input>");
  private static final int CHAT_TAIL = 4 << 20;

  private static final java.util.Map<String, Talk> CHATS = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * The end of the project's newest conversation, oldest first; later calls read only what was added. Off the EDT.
   * shortcut: starts 4 MB before the end, read older parts on scroll if a room looks too short.
   */
  static List<Msg> chat(String basePath) {
    Optional<Path> f = basePath == null ? Optional.empty() : transcript(variants(basePath));
    if (f.isEmpty()) return List.of();
    return CHATS.compute(basePath, (k, t) -> t != null && t.file.equals(f.get()) ? t : new Talk(f.get())).read();
  }

  static List<Msg> messages(String jsonl) {
    Talk t = new Talk(null);
    for (String l : jsonl.split("\n")) t.line(l);
    return t.all();
  }

  /** Transcript lines → chat lines: what you typed, what the agent wrote, and its tool calls in between as one line. */
  static final class Talk {
    private final Path file;
    private long offset = -1;
    private final List<Msg> msgs = new ArrayList<>();
    /** Sent while the agent works and not taken by it yet. */
    private final List<Msg> queued = new ArrayList<>();

    Talk(Path file) {
      this.file = file;
    }

    synchronized List<Msg> read() {
      try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
        long len = raf.length();
        if (offset < 0 || offset > len) {
          msgs.clear();
          queued.clear();
          offset = Math.max(0, len - CHAT_TAIL);
        }
        byte[] buf = new byte[(int) Math.min(len - offset, Integer.MAX_VALUE - 8)];
        raf.seek(offset);
        raf.readFully(buf);
        int end = buf.length;
        while (end > 0 && buf[end - 1] != '\n') end--; // a line still being written is read next time
        for (String l : new String(buf, 0, end, StandardCharsets.UTF_8).split("\n")) line(l);
        offset += end;
      } catch (IOException ignored) {
        // retry next round
      }
      return all();
    }

    List<Msg> all() {
      List<Msg> out = new ArrayList<>(msgs);
      for (Msg q : queued) if (!q.text().isEmpty()) out.add(q);
      return out;
    }

    void line(String l) {
      if (l.contains("\"type\":\"queue-operation\"")) {
        queue(l);
      } else if (l.contains("\"type\":\"queued_command\"")) { // sent while the agent was working
        int end = l.indexOf("\"commandMode\":\"prompt\"");
        if (end > 0 && l.contains("\"origin\":{\"kind\":\"human\"")) mine(l.substring(0, end), PROMPT, time(l));
      } else if (l.contains("\"isMeta\":true") || l.contains("\"isSidechain\":true") || l.contains("\"isCompactSummary\":true")) {
        return;
      } else if (l.contains("\"type\":\"assistant\"")) {
        long at = time(l);
        Matcher t = TEXT_BLOCK.matcher(l), u = TOOL_NAME.matcher(l);
        while (t.find()) add("agent", unescape(t.group(1)).trim(), at);
        while (u.find()) {
          Msg last = msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
          if (last != null && last.who().equals("tool")) {
            if (!List.of(last.text().split(", ")).contains(u.group(1))) msgs.set(msgs.size() - 1, new Msg("tool", last.text() + ", " + u.group(1), last.time()));
          } else msgs.add(new Msg("tool", u.group(1), at));
        }
      } else if (l.contains("\"type\":\"user\"") && !l.contains("\"type\":\"tool_result\"")) {
        mine(l, USER_TEXT, time(l));
      }
    }

    private void queue(String l) {
      Matcher c = CONTENT.matcher(l);
      String text = c.find() ? typed(unescape(c.group(1)).trim()) : "";
      if (l.contains("\"operation\":\"enqueue\"")) {
        // Kept even when hidden: "dequeue" names no message, it takes the first
        queued.add(new Msg("user", text, time(l)));
      } else if (l.contains("\"operation\":\"remove\"")) {
        for (int i = 0; i < queued.size(); i++) {
          if (queued.get(i).text().equals(text)) {
            queued.remove(i);
            break;
          }
        }
      } else if (l.contains("\"operation\":\"dequeue\"")) {
        if (!queued.isEmpty()) queued.remove(0);
      } else queued.clear();
    }

    private void mine(String l, Pattern whole, long at) {
      Matcher s = whole.matcher(l);
      if (s.find()) add("user", typed(unescape(s.group(1)).trim()), at);
      else {
        Matcher t = TEXT_BLOCK.matcher(l);
        while (t.find()) add("user", typed(unescape(t.group(1)).trim()), at);
      }
    }

    private void add(String who, String text, long at) {
      if (!text.isEmpty()) msgs.add(new Msg(who, text, at));
    }
  }

  /** What you typed: "/done args" or "! ls" for the tags Claude Code records; "" for other tags (output, notifications). */
  private static String typed(String raw) {
    String text = raw.replaceAll("</?pasted_content[^>]*>\\n?", "").trim();
    if (!text.startsWith("<")) return text;
    Matcher c = COMMAND.matcher(text), a = ARGS.matcher(text), b = BASH.matcher(text);
    if (text.startsWith("<command-") && c.find()) return (c.group(1) + " " + (a.find() ? a.group(1) : "")).trim();
    return text.startsWith("<bash-input>") && b.find() ? "! " + b.group(1).trim() : "";
  }

  // The record's own time comes after its message, whose tool input may hold a "timestamp" too
  private static long time(String l) {
    Matcher m = TIMESTAMP.matcher(l);
    String last = null;
    while (m.find()) last = m.group(1);
    try {
      return last == null ? 0 : java.time.Instant.parse(last).toEpochMilli();
    } catch (java.time.format.DateTimeParseException e) {
      return 0;
    }
  }

  private static String unescape(String s) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c != '\\' || i + 1 >= s.length()) { b.append(c); continue; }
      char n = s.charAt(++i);
      switch (n) {
        case 'n' -> b.append('\n');
        case 't' -> b.append('\t');
        case 'u' -> {
          if (i + 4 < s.length()) { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
        }
        default -> b.append(n);
      }
    }
    return b.toString();
  }

  static String shortModel(String m) {
    return m.startsWith("claude-") ? m.substring(7) : m;
  }

  static String tokens(long n) {
    return n == 0 ? "" : n < 1000 ? String.valueOf(n) : (n + 500) / 1000 + "k";
  }

  // /tmp is /private/tmp on macOS; tmux reports the real path
  private static final java.util.Map<String, Set<String>> VARIANTS = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * The path as given and resolved. Cached: the title and panel timers ask every second on the EDT, and toRealPath is
   * disk I/O. shortcut: a symlink re-pointed while the IDE runs keeps its old target until restart.
   */
  static Set<String> variants(String basePath) {
    Set<String> cached = VARIANTS.get(basePath);
    if (cached != null) return cached;
    Set<String> s = new LinkedHashSet<>();
    s.add(basePath);
    try {
      s.add(Path.of(basePath).toRealPath().toString());
      VARIANTS.put(basePath, java.util.Collections.unmodifiableSet(s));
    } catch (IOException e) {
      // a folder that is gone keeps only its own path, and is resolved again next time
    }
    return s;
  }

  /** True when Claude Code has an earlier conversation for the folder, so `claude -c` has something to continue. */
  static boolean hasTranscript(String basePath) {
    return basePath != null && transcript(variants(basePath)).isPresent();
  }

  /** The folder's newest transcript, if it has one. */
  static Optional<Path> transcript(String basePath) {
    return basePath == null ? Optional.empty() : transcript(variants(basePath));
  }

  // Claude Code names the folder after the launch directory with every non-alphanumeric character turned into '-'
  private static Optional<Path> transcript(Set<String> paths) {
    Path root = Path.of(System.getProperty("user.home"), ".claude", "projects");
    for (String p : paths) {
      Path dir = root.resolve(p.replaceAll("[^A-Za-z0-9]", "-"));
      if (!Files.isDirectory(dir)) continue;
      try (Stream<Path> s = Files.list(dir)) {
        Optional<Path> newest = s.filter(f -> f.toString().endsWith(".jsonl"))
            .max(Comparator.comparingLong(f -> f.toFile().lastModified()));
        if (newest.isPresent()) return newest;
      } catch (IOException ignored) {
        // unreadable folder: try the next path
      }
    }
    return Optional.empty();
  }

  // Last assistant line with real usage from the tail of the file: only while `totals` is still draining a backlog
  private static String lastUsage(Path f) {
    try (RandomAccessFile raf = new RandomAccessFile(f.toFile(), "r")) {
      long len = raf.length(), from = Math.max(0, len - TAIL);
      byte[] buf = new byte[(int) (len - from)];
      raf.seek(from);
      raf.readFully(buf);
      String[] lines = new String(buf, StandardCharsets.UTF_8).split("\n");
      for (int i = lines.length - 1; i >= 0; i--) {
        String l = lines[i];
        if (l.contains("\"type\":\"assistant\"") && l.contains("\"usage\"") && !l.contains("\"model\":\"<synthetic>\"")) return l;
      }
    } catch (IOException ignored) {
      // transcript rotated or locked: no data this round
    }
    return null;
  }

  private static long num(Pattern p, String s) {
    Matcher m = p.matcher(s);
    return m.find() ? Long.parseLong(m.group(1)) : 0;
  }
}
