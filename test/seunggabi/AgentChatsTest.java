package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

  @Test void inputFollowsTheState() {
    assertEquals("menu", ChatRoom.card("🔴 waiting", "Trust this folder?"));
    assertEquals("text", ChatRoom.card("🔴 waiting", ""));
    assertEquals("start", ChatRoom.card("⚪ no agent", ""));
  }
}
