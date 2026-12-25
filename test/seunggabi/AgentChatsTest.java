package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentChatsTest {
  @Test void rowsFillAGrid() {
    assertEquals(List.of(1), AgentChats.rows(1));
    assertEquals(List.of(2), AgentChats.rows(2));
    assertEquals(List.of(2, 1), AgentChats.rows(3));
    assertEquals(List.of(3, 2), AgentChats.rows(5));
    assertEquals(17, AgentChats.rows(17).stream().mapToInt(i -> i).sum());
  }

  @Test void savedRoomsWaitForTheirProject() {
    assertEquals(List.of("B", "A"), AgentChats.open(List.of("/b", "/closed", "/a"), java.util.Map.of("/a", "A", "/b", "B", "/c", "C")));
  }

  @Test void waitingComesFirst() {
    assertTrue(AgentChats.urgency("🔴 waiting") < AgentChats.urgency("🟡 working"));
    assertTrue(AgentChats.urgency("🟢 idle") < AgentChats.urgency("⚪ no agent"));
  }

  @Test void messagesKeepTalkAndFoldTools() {
    String jsonl = String.join("\n",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"고쳐줘 \\\"x\\\"\\n둘째 줄\"}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t1\",\"name\":\"Bash\",\"input\":{}}]}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":[{\"tool_use_id\":\"t1\",\"type\":\"tool_result\",\"content\":[{\"type\":\"text\",\"text\":\"out\"}]}]}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t2\",\"name\":\"Bash\",\"input\":{}}]}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"tool_use\",\"id\":\"t3\",\"name\":\"Edit\",\"input\":{}}]}}",
        "{\"type\":\"user\",\"isMeta\":true,\"message\":{\"role\":\"user\",\"content\":\"hidden\"}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":\"<bash-stdout></bash-stdout>\"}}",
        "{\"type\":\"assistant\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"했습니다\"}]}}",
        "{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":[{\"type\":\"text\",\"text\":\"이미지와 함께\"}]}}");
    assertEquals(List.of(new ClaudeSessions.Msg("user", "고쳐줘 \"x\"\n둘째 줄"), new ClaudeSessions.Msg("tool", "Bash, Edit"),
        new ClaudeSessions.Msg("agent", "했습니다"), new ClaudeSessions.Msg("user", "이미지와 함께")), ClaudeSessions.messages(jsonl));
  }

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
    assertTrue(ClaudeSessions.ready(INPUT));
    assertTrue(ClaudeSessions.ready("talk about: esc to cancel\n" + INPUT));
    assertTrue(ClaudeSessions.ready(RULE + "\n❯ two\n  lines\n" + RULE + "\n hud 1\n hud 2\n hud 3"));
    for (String s : List.of(TRUST, PERMISSION, INPUT + "\n" + PERMISSION, "$ ls", "")) assertFalse(ClaudeSessions.ready(s), s);
  }

  @Test void openQuestionOffersItsOwnAnswers() {
    assertEquals(List.of("1", "2", "3", "4"), ClaudeSessions.options(PERMISSION));
    assertEquals(List.of(), ClaudeSessions.options(TRUST), "no numbers: arrows and Enter");
    assertTrue(ClaudeSessions.asks(TRUST));
    assertTrue(ClaudeSessions.asks(PERMISSION));
    assertFalse(ClaudeSessions.asks("talk about: esc to cancel\n" + INPUT));
    assertFalse(ClaudeSessions.asks(""));
    assertEquals("menu", ChatRoom.card("🔴 waiting", TRUST));
    assertEquals("text", ChatRoom.card("🔴 waiting", ""));
    assertEquals("start", ChatRoom.card("⚪ no agent", ""));
  }

  @Test void trailingSemicolonIsNotATmuxSeparator() {
    assertEquals("a; b\\;", ClaudeSessions.literal("a; b;"));
    assertEquals("a; b", ClaudeSessions.literal("a; b"));
  }
}
