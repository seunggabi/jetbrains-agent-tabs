package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectLoadTest {
  @Test void labelTellsStatesApart() {
    assertEquals("🔴 waiting", ProjectLoad.label("❓", true, true));
    assertEquals("🟡 working", ProjectLoad.label("⏳", true, true));
    assertEquals("🔵 done", ProjectLoad.label("✓", true, true));
    assertEquals("🟢 idle", ProjectLoad.label("✓", false, false));
    assertEquals("⚪ no agent", ProjectLoad.label("✓", false, true));
  }

  @Test void noAgentOnlyWhenNoPaneRunsOne() {
    List<String[]> panes = List.of(new String[]{"%1", "/w/a", "zsh"}, new String[]{"%2", "/w/b/x", "node"}, new String[]{"%3", "/w/b/y", "node"});
    assertTrue(ClaudeSessions.noAgent("/w/a", panes), "only a shell");
    assertFalse(ClaudeSessions.noAgent("/w/b", panes), "agents in subfolders");
    assertFalse(ClaudeSessions.noAgent("/w/b/x", panes));
    assertFalse(ClaudeSessions.noAgent("/w/a", List.of()), "no tmux: unknown");
    assertFalse(ClaudeSessions.noAgent(null, panes));
  }

  @Test void lastUsedButtonMovesToTheFront() {
    assertEquals(List.of("Wake", "Go", "Me"), ProjectLoad.recent(List.of("Wake"), List.of("Go", "Wake", "Me")));
    assertEquals(List.of("Go", "Me"), ProjectLoad.recent(List.of(), List.of("Go", "Me")));
  }

  @Test void buttonsFollowTheRecentOrder() {
    javax.swing.JPanel p = new javax.swing.JPanel();
    for (String t : List.of("Go", "Me", "Chats", "Wake")) p.add(new javax.swing.JButton(t));
    ProjectLoad.Panel.reorder(p, List.of("Wake", "gone in this version", "Chats"));
    assertEquals(List.of("Wake", "Chats", "Go", "Me"),
        java.util.Arrays.stream(p.getComponents()).map(c -> ((javax.swing.JButton) c).getText()).toList());
  }

  @Test void countsSkipEmptyStates() {
    assertEquals(List.of("🔴 1", "🟢 2", "⚪ 1"), ProjectLoad.counts(List.of("🟢 idle", "🔴 waiting 3m", "🟢 idle idx", "⚪ no agent")));
    assertEquals(List.of(), ProjectLoad.counts(List.of()));
  }
}
