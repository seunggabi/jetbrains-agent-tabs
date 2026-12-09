package seunggabi;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TerminalsTest {
  @Test void keepsSelectedWhenAllIdle() {
    assertEquals(List.of(0, 2), Terminals.toClose(new boolean[]{false, false, false}, 1));
  }

  @Test void keepsFirstWhenNothingSelected() {
    assertEquals(List.of(1, 2), Terminals.toClose(new boolean[]{false, false, false}, -1));
  }

  @Test void runningTabsStayAndIdleOnesClose() {
    assertEquals(List.of(0, 2), Terminals.toClose(new boolean[]{false, true, false, true}, 0));
  }

  @Test void nothingToCloseWithOneOrNone() {
    assertEquals(List.of(), Terminals.toClose(new boolean[]{false}, 0));
    assertEquals(List.of(), Terminals.toClose(new boolean[]{}, -1));
    assertEquals(List.of(), Terminals.toClose(new boolean[]{true, true}, 0));
  }
}
