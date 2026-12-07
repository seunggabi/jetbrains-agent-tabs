package seunggabi;

import org.junit.jupiter.api.Test;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShortcutsTest {
  private static final int CTRL_ALT = InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK;

  @Test void osFromFlags() {
    assertEquals(Shortcuts.Os.MAC, Shortcuts.os(true, false));
    assertEquals(Shortcuts.Os.WINDOWS, Shortcuts.os(false, true));
    assertEquals(Shortcuts.Os.LINUX, Shortcuts.os(false, false));
  }

  @Test void digitsPickTheNthAndNineTheLast() {
    assertEquals(0, Shortcuts.index(KeyEvent.VK_1, 2, 5));
    assertEquals(4, Shortcuts.index(KeyEvent.VK_5, 0, 5));
    assertEquals(-1, Shortcuts.index(KeyEvent.VK_6, 0, 5)); // no 6th window
    assertEquals(7, Shortcuts.index(KeyEvent.VK_8, 0, 10));
    assertEquals(9, Shortcuts.index(KeyEvent.VK_9, 0, 10)); // last, not the 9th
    assertEquals(2, Shortcuts.index(KeyEvent.VK_9, 0, 3));
  }

  @Test void bracketsWrapAround() {
    assertEquals(1, Shortcuts.index(KeyEvent.VK_CLOSE_BRACKET, 0, 3));
    assertEquals(0, Shortcuts.index(KeyEvent.VK_CLOSE_BRACKET, 2, 3));
    assertEquals(2, Shortcuts.index(KeyEvent.VK_OPEN_BRACKET, 0, 3));
    assertEquals(0, Shortcuts.index(KeyEvent.VK_OPEN_BRACKET, 1, 3));
    // tab on screen unknown (-1): ] goes to the first, [ to the last
    assertEquals(0, Shortcuts.index(KeyEvent.VK_CLOSE_BRACKET, -1, 3));
    assertEquals(2, Shortcuts.index(KeyEvent.VK_OPEN_BRACKET, -1, 3));
  }

  @Test void otherKeysAndNoTabsAreNone() {
    assertEquals(-1, Shortcuts.index(KeyEvent.VK_0, 0, 3));
    assertEquals(-1, Shortcuts.index(KeyEvent.VK_QUOTE, 0, 3));
    assertEquals(-1, Shortcuts.index(KeyEvent.VK_1, -1, 0));
  }

  @Test void altGrCharactersAreNotShortcuts() {
    // German layout on Windows: AltGr+8 = '[' arrives as Ctrl+Alt+8
    assertTrue(Shortcuts.typesChar(CTRL_ALT, '[', KeyEvent.VK_8));
    assertTrue(Shortcuts.typesChar(CTRL_ALT, '{', KeyEvent.VK_7));
    assertTrue(Shortcuts.typesChar(CTRL_ALT | InputEvent.ALT_GRAPH_DOWN_MASK, KeyEvent.CHAR_UNDEFINED, KeyEvent.VK_8));
  }

  @Test void plainCtrlAltKeysAreShortcuts() {
    assertFalse(Shortcuts.typesChar(CTRL_ALT, KeyEvent.CHAR_UNDEFINED, KeyEvent.VK_8));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, '8', KeyEvent.VK_8));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, '[', KeyEvent.VK_OPEN_BRACKET));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, '\'', KeyEvent.VK_QUOTE));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, '`', KeyEvent.VK_BACK_QUOTE));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, 'p', KeyEvent.VK_P));
    assertFalse(Shortcuts.typesChar(CTRL_ALT, (char) 0x10, KeyEvent.VK_P)); // control character
  }

  @Test void keyIsOursOnlyWithoutOtherActions() {
    assertTrue(Shortcuts.ours(List.of("BranchTab.Tab1")));
    assertTrue(Shortcuts.ours(List.of("PreviousProjectWindow", "BranchTab.Previous")));
    assertFalse(Shortcuts.ours(List.of("BranchTab.Tab7", "ShowUsages"))); // Linux keymap: Ctrl+Alt+7
    assertFalse(Shortcuts.ours(List.of("NextProjectWindow")));
    assertFalse(Shortcuts.ours(List.of()));
  }

  @Test void summaryNamesEachPlatformsKeys() {
    assertTrue(Shortcuts.summary(Shortcuts.Os.MAC).startsWith("⌘1…⌘8"));
    for (Shortcuts.Os os : List.of(Shortcuts.Os.WINDOWS, Shortcuts.Os.LINUX)) {
      String s = Shortcuts.summary(os);
      assertFalse(s.contains("⌘"), s);
      assertTrue(s.contains("Ctrl+Alt+[ / ]") && s.contains("Ctrl+Alt+'") && s.contains("Ctrl+Alt+0") && s.contains("Ctrl+Alt+`"), s);
    }
    assertTrue(Shortcuts.summary(Shortcuts.Os.WINDOWS).contains("Ctrl+Alt+9 last"));
    assertFalse(Shortcuts.summary(Shortcuts.Os.LINUX).contains("Ctrl+Alt+9")); // 4…9 are debugger keys in the Linux keymaps
  }

  @Test void findsExecutableOnPath(@org.junit.jupiter.api.io.TempDir Path dir) throws IOException {
    Path a = Files.createDirectory(dir.resolve("a")), b = Files.createDirectory(dir.resolve("b"));
    Path gh = Files.createFile(b.resolve("gh"));
    gh.toFile().setExecutable(true);
    Path exe = Files.createFile(a.resolve("gh.exe"));
    exe.toFile().setExecutable(true);
    assertEquals(gh.toString(), Setup.onPath("gh", a + ":" + b, false));
    assertEquals(exe.toString(), Setup.onPath("gh", a + ";" + b, true));
    assertNull(Setup.onPath("tmux", a + ":" + b, false));
    assertNull(Setup.onPath("gh", null, false));
    assertNull(Setup.onPath("gh", "::", false));
  }

  @Test void firstExecutableCandidate(@org.junit.jupiter.api.io.TempDir Path dir) throws IOException {
    Path x = Files.createFile(dir.resolve("brew"));
    x.toFile().setExecutable(true);
    assertEquals(x.toString(), Setup.executable(new String[]{dir.resolve("missing").toString(), x.toString()}));
    assertNull(Setup.executable(new String[]{dir.resolve("missing").toString()}));
  }
}
