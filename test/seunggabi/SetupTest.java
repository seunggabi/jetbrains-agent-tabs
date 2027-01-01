package seunggabi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SetupTest {
  @Test void tabbingDomainIsTheRunningIde() {
    assertEquals("com.jetbrains.pycharm", Setup.bundleId(
        "<dict>\n  <key>CFBundleName</key>\n  <string>PyCharm</string>\n  <key>CFBundleIdentifier</key>\n  <string>com.jetbrains.pycharm</string>"));
    assertEquals("com.jetbrains.intellij.ce", Setup.bundleId("<key>CFBundleIdentifier</key><string>com.jetbrains.intellij.ce</string>"));
    assertEquals("com.jetbrains.intellij", Setup.bundleId(null), "no Info.plist: IDEA");
    assertEquals("com.jetbrains.intellij", Setup.bundleId("<dict></dict>"));
  }

  @Test void hooksCountUnderEitherName() {
    assertTrue(Setup.hooked("{\"command\": \"agent9s hook active\"}"));
    assertTrue(Setup.hooked("{\"command\": \"claude-dashboard hook active\"}"), "set up by v0.27.1 or older");
    assertTrue(Setup.hooked("{\"command\": \"/opt/homebrew/bin/agent9s hook idle\"}"));
    assertFalse(Setup.hooked("{\"command\": \"agent9s status\"}"));
    assertFalse(Setup.hooked("{}"));
  }

  @Test void agent9sIsLookedForInEveryFolderBeforeTheOldName() {
    List<String> c = List.of(Setup.dashboardCandidates("/Users/me"));
    assertEquals(10, c.size());
    assertTrue(c.subList(0, 5).stream().allMatch(f -> f.endsWith("/agent9s")), c.toString());
    assertTrue(c.subList(5, 10).stream().allMatch(f -> f.endsWith("/claude-dashboard")), c.toString());
    assertTrue(c.contains("/Users/me/.local/bin/agent9s") && c.contains("/Users/me/go/bin/claude-dashboard"), c.toString());
  }

  @Test void commandsExistInTheInstalledVersion() {
    assertEquals("'/opt/homebrew/bin/brew' install seunggabi/tap/claude-dashboard && claude-dashboard setup",
        Setup.installCommand("/opt/homebrew/bin/brew"), "the command that every version has");
    assertEquals("agent9s", Setup.commandName("/opt/homebrew/bin/agent9s"));
    assertEquals("claude-dashboard", Setup.commandName("/Users/me/go/bin/claude-dashboard"));
  }

  @Test void theOldCommandIsUsedUntilAgent9sIsThere(@TempDir Path dir) throws IOException {
    String now = dir.resolve("agent9s").toString(), old = dir.resolve("claude-dashboard").toString();
    String[] candidates = {now, old};
    assertNull(Setup.executable(candidates));
    assertTrue(Files.createFile(Path.of(old)).toFile().setExecutable(true));
    assertEquals(old, Setup.executable(candidates));
    assertTrue(Files.createFile(Path.of(now)).toFile().setExecutable(true));
    assertEquals(now, Setup.executable(candidates));
  }
}
