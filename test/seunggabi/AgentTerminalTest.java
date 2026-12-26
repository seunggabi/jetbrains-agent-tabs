package seunggabi;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import seunggabi.AgentTerminal.Result;
import seunggabi.AgentTerminal.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AgentTerminalTest {
  private static final String RULE = "─".repeat(110);

  // Screens of Claude Code 2.1.358
  private static final String INPUT = RULE + "\n❯ Try \"create a util logging.py that…\"\n" + RULE + "\n  ⏸ manual mode on · ← for agents";
  private static final String TRUST = RULE + """

       Trust this folder?
       ❯ No, exit
         Yes, I trust this folder
       enter to confirm · esc to cancel""";
  private static final String PERMISSION = "❯ do 1. this 2. that\n 1. a list in the talk\n" + RULE + """

       Bash command
       chmod 640 a.txt
       Do you want to proceed?
       ❯ 1. Yes
         2. Yes, and don’t ask again for: chmod 640 *
         3. Yes, and switch to auto mode · auto mode handles these prompts for you
         4. No
       tab to amend · ctrl+x r to report unwanted prompt · esc to cancel""";

  @Test void typesOnlyIntoTheInputBox() {
    assertTrue(new Screen(INPUT).ready());
    assertTrue(new Screen("talk about: esc to cancel\n" + INPUT).ready());
    assertTrue(new Screen(RULE + "\n❯ two\n  lines\n" + RULE + "\n hud 1\n hud 2\n hud 3").ready());
    for (String s : List.of(TRUST, PERMISSION, INPUT + "\n" + PERMISSION, "$ ls", "")) assertFalse(new Screen(s).ready(), s);
  }

  @Test void openQuestionOffersItsOwnAnswers() {
    assertEquals(List.of("1", "2", "3", "4"), new Screen(PERMISSION).options());
    assertEquals(List.of(), new Screen(TRUST).options(), "no numbers: arrows and Enter");
    assertTrue(new Screen(TRUST).asks());
    assertTrue(new Screen(PERMISSION).asks());
    assertFalse(new Screen("talk about: esc to cancel\n" + INPUT).asks());
    assertFalse(new Screen("").asks());
  }

  @Test void trailingSemicolonIsNotATmuxSeparator() {
    assertEquals("a; b\\;", AgentTerminal.literal("a; b;"));
    assertEquals("a; b", AgentTerminal.literal("a; b"));
    assertEquals("a\nb\nc    d", AgentTerminal.literal("a\r\nb\rc\td\u001b\u0003"), "no pasted key may submit or interrupt");
  }

  /** A stand-in for the agent on its own tmux server: draws `first`, and `then` once a key arrives; logs every key. */
  private AgentTerminal fake(Path dir, String first, String then) throws Exception {
    Files.writeString(dir.resolve("first"), first);
    Files.writeString(dir.resolve("then"), then);
    Files.writeString(dir.resolve("agent.sh"), """
        cd "$1"; stty -echo -icanon min 1; printf '\\033[2J\\033[H'; cat first
        while IFS= read -r -n1 -d '' c; do
          printf '%s' "$c" >> keys
          [ -s then ] && { printf '\\033[2J\\033[H'; cat then; }
        done
        """);
    // Not through AgentTerminal.tmux: it does not call tmux on a machine where no server ever ran (a CI runner)
    List<String> cmd = new ArrayList<>(List.of(AgentTerminal.executable(), "-u"));
    cmd.addAll(AgentTerminal.server);
    cmd.addAll(List.of("new-session", "-d", "-P", "-F", "#{pane_id}", "-x", "120", "-y", "40", "bash " + dir.resolve("agent.sh") + " " + dir));
    String id = Procs.output(new ProcessBuilder(cmd), 5);
    assertNotNull(id, "tmux new-session");
    AgentTerminal t = new AgentTerminal(id.strip());
    for (int i = 0; i < 100 && !t.screen().text().equals(first); i++) Thread.sleep(50);
    assertEquals(first, t.screen().text(), "the stand-in has drawn its screen");
    return t;
  }

  private static String keys(Path dir, String expected) throws Exception {
    Path f = dir.resolve("keys");
    for (int i = 0; i < 40 && !(Files.exists(f) && Files.readString(f).equals(expected)); i++) Thread.sleep(25);
    return Files.exists(f) ? Files.readString(f) : "";
  }

  @BeforeEach void ownServer() {
    AgentTerminal.server = List.of("-L", "agent-tabs-test-" + ProcessHandle.current().pid(), "-f", "/dev/null");
  }

  @AfterEach void stopServer() throws Exception {
    String socket = AgentTerminal.tmux("display-message", "-p", "#{socket_path}"); // null when this test started no server
    if (socket != null) {
      AgentTerminal.tmux("kill-server"); // the test's own, by its -L name
      Files.deleteIfExists(Path.of(socket.strip()));
    }
    AgentTerminal.server = List.of();
  }

  @Test void textAndEnterGoIntoTheInputBox(@TempDir Path dir) throws Exception {
    assumeTrue(AgentTerminal.executable() != null, "no tmux");
    assertEquals(Result.SENT, fake(dir, INPUT, "").type("-한글 $HOME `id`;"));
    assertEquals("-한글 $HOME `id`;\n", keys(dir, "-한글 $HOME `id`;\n"));
  }

  @Test void nothingIsTypedIntoAQuestion(@TempDir Path dir) throws Exception {
    assumeTrue(AgentTerminal.executable() != null, "no tmux");
    assertEquals(Result.REFUSED, fake(dir, TRUST, "").type("hello"));
    Thread.sleep(200);
    assertEquals("", keys(dir, ""));
  }

  @Test void noEnterWhenAQuestionOpensWhileTyping(@TempDir Path dir) throws Exception {
    assumeTrue(AgentTerminal.executable() != null, "no tmux");
    assertEquals(Result.REFUSED, fake(dir, INPUT, PERMISSION).type("hello"));
    Thread.sleep(200);
    assertEquals("hello", keys(dir, "hello"));
  }

  @Test void aKeyAnswersOnlyTheQuestionThatWasSeen(@TempDir Path dir) throws Exception {
    assumeTrue(AgentTerminal.executable() != null, "no tmux");
    AgentTerminal t = fake(dir, PERMISSION, "");
    assertEquals(Result.REFUSED, t.press("1", TRUST));
    assertEquals(Result.SENT, t.press("4", t.screen().text()));
    assertEquals("4", keys(dir, "4"));
  }

  @Test void noAgentOrNoScreenSendsNothing() {
    assertEquals(Result.NO_AGENT, AgentTerminal.NONE.type("x"));
    assertEquals(Result.NO_AGENT, AgentTerminal.at(null).press("1", ""));
    assertEquals(Result.UNREADABLE, new AgentTerminal("%99999").type("x"));
  }

  @Test void noAgentOnlyWhenNoPaneRunsOne() {
    List<String[]> panes = List.of(new String[]{"%1", "/w/a", "zsh"}, new String[]{"%2", "/w/b/x", "node"}, new String[]{"%3", "/w/b/y", "node"});
    assertTrue(AgentTerminal.none("/w/a", panes), "only a shell");
    assertFalse(AgentTerminal.none("/w/b", panes), "agents in subfolders");
    assertFalse(AgentTerminal.none("/w/b/x", panes));
    assertFalse(AgentTerminal.none("/w/a", List.of()), "no tmux: unknown");
    assertFalse(AgentTerminal.none(null, panes));
  }

  @Test void noTmuxFolderMeansNoServer(@TempDir Path dir) throws Exception {
    assertFalse(AgentTerminal.serverMayRun(dir.toString(), 501), "no tmux-<uid> folder: skip the spawn");
    Files.createDirectory(dir.resolve("tmux-501"));
    assertTrue(AgentTerminal.serverMayRun(dir.toString(), 501));
    assertFalse(AgentTerminal.serverMayRun(dir.toString(), 502), "another user's server is not ours");
  }

  @Test void panelsShareOnePaneRead() {
    assertSame(AgentTerminal.panes(), AgentTerminal.panes(), "a second panel within 2.5 s reuses the list, no new tmux");
  }

  @Test void paneIsInTheFolderElseTheOnlyOneBelow() {
    List<String[]> panes = List.of(
        new String[]{"%1", "/w/h/airflow/batch", "2.1.347"}, new String[]{"%2", "/w/h", "zsh"}, new String[]{"%3", "/w/a", "2.1.347"});
    assertEquals("%3", AgentTerminal.pane(Set.of("/w/a"), panes));
    assertEquals("%1", AgentTerminal.pane(Set.of("/w/h"), panes), "agent in a subfolder, the folder's own pane is a shell");
    assertEquals("", AgentTerminal.pane(Set.of("/w"), panes), "two below: ambiguous");
    assertEquals("", AgentTerminal.pane(Set.of("/w/ha"), panes), "a sibling with the same prefix is not below");
  }

  @Test void severalTypedLinesAreStillTheInputBox() {
    String line = "─".repeat(40);
    assertTrue(new AgentTerminal.Screen(line + "\n❯ first line\n  second line\n  fourth line\n" + line + "\n  /p\n  ⏵⏵ mode").ready(),
        "or Enter would never follow a message of several lines");
  }
}
