package seunggabi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SlashCommandsTest {
  private static void file(Path p, String text) throws Exception {
    Files.createDirectories(p.getParent());
    Files.writeString(p, text);
  }

  @Test
  void scanFindsCommandsSkillsAndPlugins(@TempDir Path tmp) throws Exception {
    Path claude = tmp.resolve("home/.claude"), base = tmp.resolve("proj"), other = tmp.resolve("other");
    file(claude.resolve("commands/done.md"), "---\ndescription: \"Merge the PR\"\n---\nbody\ndescription: no\n");
    file(claude.resolve("commands/.omc/sessions/a.json"), "{}"); // not a command
    file(claude.resolve("skills/graphify/SKILL.md"), "---\nname: graphify\ndescription: any input to a graph\n---\n");
    file(claude.resolve("skills/hidden/SKILL.md"), "---\nname: hidden\nuser-invocable: false\n---\n");
    file(claude.resolve("skills/logs/x.txt"), "x"); // no SKILL.md
    file(base.resolve(".claude/commands/deploy.md"), "x");
    file(base.resolve(".claude/commands/rm -rf now.md"), "x"); // would be typed into the agent
    file(base.resolve(".claude/skills/a b/SKILL.md"), "x");
    Files.createDirectories(base.resolve(".claude/skills/linked"));
    Files.createSymbolicLink(base.resolve(".claude/skills/linked/SKILL.md"), Path.of("/dev/zero")); // must not be read
    Path mine = tmp.resolve("cache/commit-commands"), theirs = tmp.resolve("cache/figma");
    file(mine.resolve("commands/commit.md"), "x");
    file(mine.resolve("skills/plan/SKILL.md"), "body says user-invocable: false but has no frontmatter");
    file(theirs.resolve("skills/draw/SKILL.md"), "x");
    file(claude.resolve("plugins/installed_plugins.json"), ("{\"version\":2,\"plugins\":{"
        + "\"commit-commands@official\":[{\"scope\":\"user\",\"installPath\":\"" + mine + "\"}],"
        + "\"figma@official\":[{\"scope\":\"project\",\"projectPath\":\"" + other + "\",\"installPath\":\"" + theirs + "\"}]}}")
        .replace("\\", "\\\\"));

    java.util.Map<String, String> found = SlashCommands.scan(claude, base.toString());
    assertEquals("Merge the PR", found.get("done"));
    assertEquals("any input to a graph", found.get("graphify"));
    assertEquals("x", found.get("deploy"));
    assertEquals("", SlashCommands.description("---\ndescription: >\n  folded\n---\n"));
    assertEquals("Done - merge", SlashCommands.description("\n# Done - merge\n\ndescription: x\n"));
    java.util.Set<String> names = found.keySet();
    assertTrue(names.containsAll(List.of("compact", "done", "graphify", "deploy", "commit-commands:commit", "commit-commands:plan")), names.toString());
    for (String no : List.of("hidden", "logs", ".omc", "a", "figma:draw", "rm -rf now", "a b", "linked")) assertFalse(names.contains(no), no);
    assertTrue(SlashCommands.scan(claude, other.toString()).containsKey("figma:draw"));
    file(other.resolve(".claude/settings.local.json"), "{\"enabledPlugins\":{\"figma@official\":false}}");
    assertFalse(SlashCommands.scan(claude, other.toString()).containsKey("figma:draw"));
    file(claude.resolve("settings.json"), "{\"enabledPlugins\":{\"commit-commands@official\":false}}");
    assertFalse(SlashCommands.scan(claude, base.toString()).containsKey("commit-commands:commit"));
    assertEquals(SlashCommands.BUILT_IN, SlashCommands.scan(tmp.resolve("none"), null));
  }

  @Test
  void listedReadsTheSessionsOwnSkillList() {
    String line = "{\"type\":\"attachment\",\"attachment\":{\"type\":\"skill_listing\",\"content\":"
        + "\"- loop: Run a prompt on an interval\\n- a:docx: Word files\\n- ship-local (ship): Push it\","
        + "\"names\":[\"loop\",\"a:docx\",\"ship-local\",\"bad name\",\"x:\"]}}";
    String quoted = "{\"type\":\"user\",\"text\":\"grep \\\"type\\\":\\\"skill_listing\\\"\"}";
    String cut = line.substring(0, line.length() / 2);
    assertEquals(java.util.Map.of("loop", "Run a prompt on an interval", "a:docx", "Word files", "ship-local", ""),
        SlashCommands.listed("{\"type\":\"user\"}\n" + quoted + "\n" + line + "\n" + cut));
    assertEquals(java.util.Map.of(), SlashCommands.listed(""));
  }

  @Test
  void matchingOnlyWhileTheNameIsTyped() {
    List<String> all = List.of("compact", "done", "omc:plan", "plan-b", "replan");
    assertEquals(List.of("omc:plan", "plan-b", "replan"), SlashCommands.matching(all, "/pl"));
    assertEquals(all, SlashCommands.matching(all, "/"));
    assertEquals(List.of("plan", "omc:plan", "plan-b"), SlashCommands.matching(List.of("omc:plan", "plan", "plan-b"), "/plan"));
    assertEquals(List.of("done"), SlashCommands.matching(all, "/DO"));
    assertTrue(SlashCommands.begins("omc:plan", "/PL"));
    assertTrue(SlashCommands.begins("omc:plan", "/omc:p"));
    assertFalse(SlashCommands.begins("replan", "/pl")); // listed, but Enter must not run it
    assertEquals(List.of(), SlashCommands.matching(all, "/done now"));
    assertEquals(List.of(), SlashCommands.matching(all, "/done\n"));
    assertEquals(List.of(), SlashCommands.matching(all, "say /done"));
    assertEquals(List.of(), SlashCommands.matching(all, "/Users/me/file.txt"));
  }
}
