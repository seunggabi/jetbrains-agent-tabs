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

  @Test void countsSkipEmptyStates() {
    assertEquals("🔴 1  🟢 2  ⚪ 1", ProjectLoad.counts(List.of("🟢 idle", "🔴 waiting 3m", "🟢 idle idx", "⚪ no agent")));
    assertEquals("", ProjectLoad.counts(List.of()));
  }
}
