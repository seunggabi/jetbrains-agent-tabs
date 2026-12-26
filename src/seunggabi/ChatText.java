package seunggabi;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The little Markdown agents write, as styled runs. Never HTML; what it does not know stays as written. */
final class ChatText {
  enum Style { PLAIN, BOLD, HEADING, CODE, BLOCK }

  /** link: a web address or file[:line], "" for plain text. */
  record Run(String text, Style style, String link) {}

  private static final String FILE = "(?<![\\w.@~/-])[\\w.@~/-]{1,200}\\.[A-Za-z]\\w{0,7}(?::\\d+)?(?![\\w/])";
  // $...$ needs a \\command or ^ in it: "$HOME/$USER" and "$5 or $10" are not math
  private static final String MATH = "\\\\\\((.+?)\\\\\\)|\\\\\\[(.+?)\\\\\\]|\\$\\$(.+?)\\$\\$|\\$(?=\\S)([^$]*(?:\\\\[A-Za-z]|\\^)[^$]*)(?<=\\S)\\$(?!\\w)";
  private static final Pattern INLINE = Pattern.compile("`([^`]+)`|\\*\\*([^*]+)\\*\\*|\\[([^\\]\\[]+)]\\((https?://[^\\s)]+)\\)|(https?://[^\\s<>\"'`*)\\]|가-힣]+(?<![.,:;!?]))|(" + FILE + ")|" + MATH);
  private static final Pattern FILE_ONLY = Pattern.compile(FILE);
  private static final Pattern HEAD = Pattern.compile("#{1,6}\\s+(.*)");
  private static final Pattern BULLET = Pattern.compile("(\\s*)[-*]\\s+(.*)");
  private static final Pattern RULE = Pattern.compile("\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?");

  private ChatText() {}

  static List<Run> runs(String markdown) {
    List<Run> out = new ArrayList<>();
    String[] lines = markdown.split("\n", -1);
    boolean block = false, math = false, first = true;
    for (int i = 0; i < lines.length; i++) {
      String l = lines[i];
      if (l.stripLeading().startsWith("```")) {
        block = !block;
        continue;
      }
      if (!block && l.strip().matches("\\$\\$|\\\\\\[|\\\\]")) { // a formula on its own lines
        math = !l.strip().equals("\\]") && !math;
        continue;
      }
      boolean row = !block && l.strip().startsWith("|") && l.strip().length() > 1;
      if (row && RULE.matcher(l.strip()).matches()) continue; // the line under a table's header
      if (!first) out.add(new Run("\n", Style.PLAIN, ""));
      first = false;
      Matcher h = HEAD.matcher(l), b = BULLET.matcher(l);
      if (block) out.add(new Run(l, Style.BLOCK, ""));
      else if (math) out.add(new Run("  " + ChatMath.unicode(l), Style.PLAIN, ""));
      else if (row) inline(out, cells(l), i + 1 < lines.length && RULE.matcher(lines[i + 1].strip()).matches() ? Style.BOLD : Style.PLAIN);
      else if (h.matches()) inline(out, h.group(1), Style.HEADING);
      else if (b.matches()) inline(out, b.group(1) + "• " + b.group(2), Style.PLAIN);
      else inline(out, l, Style.PLAIN);
    }
    return out;
  }

  // A room is too narrow for columns: a row reads as "a │ b"
  private static String cells(String l) {
    String s = l.strip().substring(1);
    if (s.endsWith("|")) s = s.substring(0, s.length() - 1);
    return String.join("  │  ", java.util.Arrays.stream(s.split("(?<!\\\\)\\|")).map(String::strip).toList());
  }

  private static void inline(List<Run> out, String s, Style base) {
    Matcher m = INLINE.matcher(s);
    int at = 0;
    while (m.find()) {
      Run r = m.group(1) != null ? new Run(m.group(1), Style.CODE, FILE_ONLY.matcher(m.group(1)).matches() ? file(m.group(1)) : "")
          : m.group(2) != null ? new Run(m.group(2).replace("`", ""), base == Style.HEADING ? base : Style.BOLD, "")
          : m.group(3) != null ? new Run(m.group(3), base, m.group(4))
          : m.group(5) != null ? new Run(m.group(5), base, m.group(5))
          : m.group(6) != null ? new Run(m.group(6), base, file(m.group(6)))
          : new Run(ChatMath.unicode(first(m, 7, 8, 9, 10)), base, "");
      if (m.start() > at) out.add(new Run(s.substring(at, m.start()), base, ""));
      out.add(r);
      at = m.end();
    }
    if (at < s.length()) out.add(new Run(s.substring(at), base, ""));
  }

  private static String first(Matcher m, int... groups) {
    for (int g : groups) if (m.group(g) != null) return m.group(g);
    return "";
  }

  // "e.g" or "v1.x" is no file: it takes a folder or a line number
  private static String file(String s) {
    return s.contains("/") || s.contains(":") ? s : "";
  }

  /** The file a link names, or null when it is outside the project folder: an agent's text must not open others. */
  static Path inside(String base, String link) {
    Path root = Path.of(base).normalize(), p = root.resolve(link.replaceFirst(":\\d+$", "")).normalize();
    return p.startsWith(root) ? p : null;
  }

  /** Zero-based line of file:line; 0 without one. */
  static int line(String link) {
    Matcher m = Pattern.compile(":(\\d{1,8})$").matcher(link);
    return m.find() ? Math.max(0, Integer.parseInt(m.group(1)) - 1) : 0;
  }
}
