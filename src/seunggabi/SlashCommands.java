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

  // shortcut: Claude Code's own commands are not on disk, so this list (resources/slash-commands.tsv, taken from
  // https://code.claude.com/docs/en/commands.md) ages; replace it when Claude Code can list them
  static final Map<String, String> BUILT_IN = builtIn();

  private static Map<String, String> builtIn() {
    Map<String, String> m = new java.util.TreeMap<>();
    try (var in = SlashCommands.class.getResourceAsStream("/slash-commands.tsv")) {
      for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
        int tab = line.indexOf('\t');
        if (tab > 0) m.put(line.substring(0, tab), line.substring(tab + 1).strip());
      }
    } catch (Exception ignored) { // a jar without the list: the folders' commands still show
    }
    return java.util.Collections.unmodifiableMap(m);
  }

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
        for (JsonElement i : e.getValue().getAsJsonArray()) {
          JsonObject o = i.getAsJsonObject();
          boolean here = "user".equals(text(o, "scope")) || (base != null && base.equals(text(o, "projectPath")));
          if (here && o.has("installPath")) plugin(names, Path.of(text(o, "installPath")), e.getKey().replaceFirst("@.*", ""));
        }
      }
    } catch (Exception ignored) { // no plugins, or a file format this does not know: the other commands still show
    }
    return names;
  }

  // .claude-plugin/plugin.json: name is the prefix (the marketplace may list the plugin under another), commands replaces
  // the commands/ folder, skills adds to the skills/ folder. listed: the plugin's name in installed_plugins.json
  private static void plugin(Map<String, String> names, Path root, String listed) {
    JsonObject m = new JsonObject();
    try {
      m = JsonParser.parseString(read(root.resolve(".claude-plugin/plugin.json"))).getAsJsonObject();
    } catch (Exception ignored) { // no manifest: the default folders under the listed name
    }
    String name = NAME.matcher(text(m, "name")).matches() ? text(m, "name") : listed;
    if (!NAME.matcher(name).matches()) return;
    String prefix = name + ":";
    JsonElement commands = m.get("commands");
    if (commands == null) commands(names, root.resolve("commands"), prefix);
    else if (commands.isJsonObject()) { // each key is a command name
      for (String k : commands.getAsJsonObject().keySet()) if (NAME.matcher(k).matches()) names.putIfAbsent(prefix + k, "");
    } else for (Path p : paths(root, commands)) commands(names, p, prefix);
    skills(names, root.resolve("skills"), prefix, "");
    if (Files.isRegularFile(root.resolve("SKILL.md"))) skills(names, root, prefix, name); // one skill at the plugin's root
    for (Path p : paths(root, m.get("skills"))) skills(names, p, prefix, p.equals(root.normalize()) ? name : "");
  }

  // A path or an array of paths of a manifest, kept only while inside the plugin's folder
  private static List<Path> paths(Path root, JsonElement e) {
    List<Path> out = new ArrayList<>();
    if (e == null) return out;
    for (JsonElement p : e.isJsonArray() ? e.getAsJsonArray() : List.of(e)) {
      if (!p.isJsonPrimitive()) continue;
      Path path = root.resolve(p.getAsString()).normalize();
      if (path.startsWith(root.normalize())) out.add(path);
    }
    return out;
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
          if (i >= 0) {
            out.put(n, content.substring(i + n.length() + 5, content.indexOf('\n', i + 1)).strip());
            continue;
          }
          // "- ship-local (ship): …": the name in brackets is the one the / menu shows and you type
          var alias = java.util.regex.Pattern.compile("\n- " + java.util.regex.Pattern.quote(n) + " \\(([^)\n]+)\\): ([^\n]*)").matcher(content);
          if (!alias.find()) out.put(n, "");
          else if (alias.group(1).matches(NAME + "(:" + NAME + ")*")) out.put(alias.group(1), alias.group(2).strip());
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
    commands(names, dir.resolve("commands"), prefix);
    skills(names, dir.resolve("skills"), prefix, "");
  }

  // One .md file, or a folder of them: commands/frontend/component.md is typed /frontend:component
  private static void commands(Map<String, String> names, Path path, String prefix) {
    if (Files.isRegularFile(path)) {
      command(names, path.getFileName().toString(), path, prefix);
      return;
    }
    try (Stream<Path> s = Files.walk(path, 5)) { // links to folders are not followed
      for (Path f : s.limit(5000).toList()) command(names, path.relativize(f).toString().replace(java.io.File.separatorChar, ':'), f, prefix);
    } catch (Exception ignored) { // no such folder
    }
  }

  private static void command(Map<String, String> names, String file, Path f, String prefix) {
    String name = file.endsWith(".md") ? file.substring(0, file.length() - 3) : "";
    try {
      if (name.matches(NAME + "(:" + NAME + ")*")) names.put(prefix + name, description(read(f)));
    } catch (Exception ignored) { // unreadable, or a folder named x.md: not offered
    }
  }

  // A folder that holds SKILL.md, or a folder of such folders. alone: the name of a skill that is the folder itself and
  // has no name: of its own ("" for a folder of skills: then the skill's own folder names it)
  private static void skills(Map<String, String> names, Path dir, String prefix, String alone) {
    if (Files.isRegularFile(dir.resolve("SKILL.md"))) skill(names, dir, prefix, alone.isEmpty() ? dir.getFileName().toString() : alone);
    else for (Path d : list(dir)) skill(names, d, prefix, d.getFileName().toString());
  }

  // The frontmatter's name: is what the / menu shows; the folder's name when it has none. user-invocable: false is not typed by you
  private static void skill(Map<String, String> names, Path d, String prefix, String folder) {
    try {
      String text = read(d.resolve("SKILL.md"));
      if (text.matches("(?s)---.*?\\buser-invocable:\\s*false\\b.*?\\n---.*")) return;
      String name = field(text, "name");
      if (!prefix.isEmpty() && name.startsWith(prefix)) name = name.substring(prefix.length()); // a name that carries the plugin's prefix already
      if (!NAME.matcher(name).matches()) name = folder;
      if (NAME.matcher(name).matches()) names.put(prefix + name, description(text));
    } catch (Exception ignored) { // not a skill folder
    }
  }

  /** A one-line key: of the frontmatter, without quotes; "" for none or a YAML block (> or |). */
  static String field(String text, String key) {
    var m = java.util.regex.Pattern.compile("(?s)\\A---\\R(?:.*?\\R)??" + key + ":[ \t]*([^\\r\\n]*)\\R.*?^---", java.util.regex.Pattern.MULTILINE).matcher(text);
    String d = m.find() ? m.group(1).strip().replaceAll("^([\"'])(.*)\\1$", "$2") : "";
    return d.matches("[>|][-+]?") ? "" : d;
  }

  /** The description: line of the frontmatter, without quotes; else the first line of the text below it, without its #. */
  static String description(String text) {
    String d = field(text, "description");
    if (!d.isEmpty()) return d;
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
