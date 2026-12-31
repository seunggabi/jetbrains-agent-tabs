package seunggabi;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AgentStarterTest {
  @Test void startsInGitRepoWithoutSession() {
    assertTrue(AgentStarter.autostart(true, false, false));
  }

  @Test void startsWithoutGitWhenSessionExists() {
    assertTrue(AgentStarter.autostart(false, false, true));
  }

  @Test void skipsWithoutGitAndSession() {
    assertFalse(AgentStarter.autostart(false, false, false));
  }

  @Test void neverInWelcomeProject() {
    assertFalse(AgentStarter.autostart(false, true, true));
    assertFalse(AgentStarter.autostart(true, true, false));
  }

  @Test void continuesLastConversationOnlyWhenThereIsOne() {
    assertEquals("'/opt/homebrew/bin/claude-dashboard' new --args \"-c\"", AgentStarter.command("/opt/homebrew/bin/claude-dashboard", true));
    assertEquals("'/opt/homebrew/bin/agent9s' new", AgentStarter.command("/opt/homebrew/bin/agent9s", false));
    assertEquals("'/opt/homebrew/bin/claude-dashboard' new", AgentStarter.command("/opt/homebrew/bin/claude-dashboard", false));
  }

  static final String LIST = """
      cd--private-tmp-claude-501-s-681315066423-scratchpad-ii-test\t/private/tmp/claude-501/s/681315066423/scratchpad/ii-test
      cd-seunggabi\t/Users/seunggabi
      work\t/Users/seunggabi/notes
      """;

  @Test void findsSessionWithoutState() {
    assertTrue(ClaudeSessions.hasSession(LIST, Set.of("/private/tmp/claude-501/s/681315066423/scratchpad/ii-test")));
    assertTrue(ClaudeSessions.hasSession(LIST, Set.of("/Users/seunggabi")));
  }

  @Test void ignoresSessionsNotFromClaudeDashboard() {
    assertFalse(ClaudeSessions.hasSession(LIST, Set.of("/Users/seunggabi/notes")));
  }

  @Test void ignoresOtherPathsAndEmptyOutput() {
    assertFalse(ClaudeSessions.hasSession(LIST, Set.of("/private/tmp/other")));
    assertFalse(ClaudeSessions.hasSession("", Set.of("/Users/seunggabi")));
    assertFalse(ClaudeSessions.hasSession("no server running on /tmp/tmux-501/default\n", Set.of("/tmp/tmux-501/default")));
  }

  @Test void findsSessionByResolvedPath(@TempDir Path dir) throws Exception {
    Path real = Files.createDirectory(dir.resolve("real"));
    Path link = Files.createSymbolicLink(dir.resolve("link"), real);
    String list = "cd-x\t" + real.toRealPath() + "\n";
    assertTrue(ClaudeSessions.hasSession(list, ClaudeSessions.variants(link.toString())));
  }

  @Test void quoteInDashboardPathStaysOneShellWord() {
    assertEquals("'/Users/o'\\''brien/bin/claude-dashboard' new", AgentStarter.command("/Users/o'brien/bin/claude-dashboard", false));
  }
}
