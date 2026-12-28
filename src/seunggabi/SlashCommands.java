package seunggabi;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** The slash commands Claude Code would offer in a folder: its own, yours, the project's and the installed plugins'. */
final class SlashCommands {
  private SlashCommands() {}

  // shortcut: Claude Code's own commands are not on disk, so this list ages; replace it when Claude Code can list them
  static final Map<String, String> BUILT_IN = new java.util.TreeMap<>(Map.ofEntries(
      Map.entry("add-dir", "Add a working directory"), Map.entry("agents", "Manage agent configurations"),
      Map.entry("clear", "Clear the conversation and free up context"), Map.entry("compact", "Keep a summary of the conversation in context"),
      Map.entry("config", "Open settings"), Map.entry("context", "Show what uses the context window"),
      Map.entry("cost", "Show the cost and duration of this session"), Map.entry("doctor", "Check the installation"),
      Map.entry("export", "Export the conversation"), Map.entry("help", "Show help"), Map.entry("hooks", "Manage hooks"),
      Map.entry("init", "Write a CLAUDE.md for this codebase"), Map.entry("mcp", "Manage MCP servers"),
      Map.entry("memory", "Edit memory files"), Map.entry("model", "Choose the model"),
      Map.entry("permissions", "Manage tool permission rules"), Map.entry("plugin", "Manage plugins"),
      Map.entry("resume", "Resume a conversation"), Map.entry("review", "Review a pull request"),
      Map.entry("rewind", "Go back to an earlier point"), Map.entry("status", "Show version, model and account"),
      Map.entry("usage", "Show plan usage limits")));

  private record Cached(long at, Map<String, String> names) {}

  private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

  /** Reads the disk at most once a minute per folder. Not for the UI thread. */
  static Map<String, String> cached(String base) {
    String key = base == null ? "" : base;
    Cached c = CACHE.get(key);
    if (c == null || System.currentTimeMillis() - c.at > 60_000) {
      Map<String, String> names = scan(Path.of(System.getProperty("user.home"), ".claude"), base);
      try {
        Optional<Path> f = ClaudeSessions.transcript(base);
        // shortcut: the list is written when a session starts, so only the head is read; read on if Claude Code moves it
        if (f.isPresent()) listed(read(f.get(), 4 << 20)).forEach((k, v) -> names.merge(k, v, (disk, said) -> disk.isEmpty() ? said : disk));
      } catch (Exception ignored) { // no transcript yet: the folders' commands still show
      }
      c = new Cached(System.currentTimeMillis(), names);
      CACHE.put(key, c);
    }
    return c.names;
  }

  /** Name without the slash → its description ("" when it has none), sorted. claude: ~/.claude; base: the project folder or null. */
  static Map<String, String> scan(Path claude, String base) {
    java.util.TreeMap<String, String> names = new java.util.TreeMap<>(BUILT_IN);
    add(names, claude, "");
    if (base != null) add(names, Path.of(base, ".claude"), "");
    // enabledPlugins: {"name@marketplace": false} turns a plugin off; the project's settings win over yours
    Map<String, Boolean> enabled = new java.util.HashMap<>();
    enabled(enabled, claude.resolve("settings.json"));
    if (base != null) for (String f : List.of("settings.json", "settings.local.json")) enabled(enabled, Path.of(base, ".claude", f));
    try {
      JsonObject plugins = JsonParser.parseString(Files.readString(claude.resolve("plugins/installed_plugins.json")))
          .getAsJsonObject().getAsJsonObject("plugins");
      for (Map.Entry<String, JsonElement> e : plugins.entrySet()) {
        if (!enabled.getOrDefault(e.getKey(), true)) continue;
        String plugin = e.getKey().replaceFirst("@.*", "");
        if (!NAME.matcher(plugin).matches()) continue;
        String prefix = plugin + ":";
        for (JsonElement i : e.getValue().getAsJsonArray()) {
          JsonObject o = i.getAsJsonObject();
          boolean here = "user".equals(text(o, "scope")) || (base != null && base.equals(text(o, "projectPath")));
          if (here && o.has("installPath")) add(names, Path.of(text(o, "installPath")), prefix);
        }
      }
    } catch (Exception ignored) { // no plugins, or a file format this does not know: the other commands still show
    }
    return names;
  }

  /**
   * The skills a session listed when it started, from its transcript: Claude Code's bundled ones (/code-review, /loop) are
   * in no folder. Name → description ("" when the list gives none).
   */
  static Map<String, String> listed(String transcript) {
    Map<String, String> out = new java.util.TreeMap<>();
    for (String line : transcript.split("\n")) {
      if (!line.contains("\"type\":\"skill_listing\"")) continue;
      try {
        JsonObject a = JsonParser.parseString(line).getAsJsonObject().getAsJsonObject("attachment");
        String content = "\n" + text(a, "content") + "\n";
        for (JsonElement e : a.getAsJsonArray("names")) {
          String n = e.getAsString();
          if (!n.matches(NAME + "(:" + NAME + ")*")) continue;
          int i = content.indexOf("\n- " + n + ": ");
          out.put(n, i < 0 ? "" : content.substring(i + n.length() + 5, content.indexOf('\n', i + 1)).strip());
        }
      } catch (Exception ignored) { // a line cut off at the end of the head, or one that only quotes the words
      }
    }
    return out;
  }

  private static void enabled(Map<String, Boolean> into, Path settings) {
    try {
      JsonObject o = JsonParser.parseString(read(settings)).getAsJsonObject().getAsJsonObject("enabledPlugins");
      for (Map.Entry<String, JsonElement> e : o.entrySet()) into.put(e.getKey(), e.getValue().getAsBoolean());
    } catch (Exception ignored) { // no such file, or no such key
    }
  }

  private static String text(JsonObject o, String key) {
    return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
  }

  // commands/<name>.md and skills/<name>/SKILL.md; a skill that says user-invocable: false is not typed by you
  // A name is typed into the agent on Enter: a file named by someone else's repository must not carry spaces or line breaks
  private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

  // Files of a cloned project are not yours: only a regular file (not a link to a device), and no more than its head
  private static String read(Path f) throws java.io.IOException {
    return read(f, 256 * 1024);
  }

  private static String read(Path f, int max) throws java.io.IOException {
    if (!Files.isRegularFile(f)) throw new java.io.IOException("not a file: " + f);
    try (var in = Files.newInputStream(f)) {
      return new String(in.readNBytes(max), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  private static void add(Map<String, String> names, Path dir, String prefix) {
    for (Path f : list(dir.resolve("commands"))) {
      String n = f.getFileName().toString();
      try {
        String name = n.endsWith(".md") ? n.substring(0, n.length() - 3) : "";
        if (NAME.matcher(name).matches()) names.put(prefix + name, description(read(f)));
      } catch (Exception ignored) { // unreadable: not offered
      }
    }
    for (Path d : list(dir.resolve("skills"))) {
      try {
        String text = NAME.matcher(d.getFileName().toString()).matches() ? read(d.resolve("SKILL.md")) : null;
        if (text != null && !text.matches("(?s)---.*?\\buser-invocable:\\s*false\\b.*?\\n---.*")) names.put(prefix + d.getFileName(), description(text));
      } catch (Exception ignored) { // not a skill folder
      }
    }
  }

  private static final java.util.regex.Pattern DESCRIPTION = java.util.regex.Pattern.compile("(?s)\\A---\\R(?:.*?\\R)??description:[ \t]*([^\\r\\n]*)\\R.*?^---", java.util.regex.Pattern.MULTILINE);

  /** The description: line of the frontmatter, without quotes; else the first line of the text below it, without its #. */
  static String description(String text) {
    var m = DESCRIPTION.matcher(text);
    String d = m.find() ? m.group(1).strip().replaceAll("^([\"'])(.*)\\1$", "$2") : "";
    if (!d.isEmpty() && !d.matches("[>|][-+]?")) return d;
    return text.replaceFirst("(?s)\\A---\\R.*?\\R---[ \t]*(\\R|\\z)", "").lines().map(l -> l.replaceFirst("^#+", "").strip())
        .filter(l -> !l.isEmpty()).findFirst().orElse("");
  }

  private static List<Path> list(Path dir) {
    try (Stream<Path> s = Files.list(dir)) {
      return s.toList();
    } catch (Exception e) {
      return List.of();
    }
  }

  /** True while the text is one word that starts with a slash: the command name is still being typed. */
  static boolean typing(String text) {
    return text.startsWith("/") && text.chars().noneMatch(Character::isWhitespace);
  }

  /** True when the name, or its part after a plugin's "name:", begins with what is typed after the slash. */
  static boolean begins(String name, String typed) {
    String l = name.toLowerCase(), q = typed.substring(1).toLowerCase();
    return l.startsWith(q) || l.substring(l.indexOf(':') + 1).startsWith(q);
  }

  /** The name that is typed whole, then names that begin with it (also after a plugin's "name:"), then names that contain it. */
  static List<String> matching(java.util.Collection<String> all, String typed) {
    if (!typing(typed)) return List.of();
    String q = typed.substring(1).toLowerCase();
    List<String> first = new ArrayList<>(), rest = new ArrayList<>();
    for (String n : all) {
      String l = n.toLowerCase();
      if (l.equals(q)) first.add(0, n); // Enter must send what you typed, not a longer name sorted before it
      else if (begins(n, typed)) first.add(n);
      else if (l.contains(q)) rest.add(n);
    }
    first.addAll(rest);
    return first;
  }
}
