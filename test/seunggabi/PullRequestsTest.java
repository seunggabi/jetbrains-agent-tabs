package seunggabi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PullRequestsTest {
  @Test void labelsAndSuffixes() {
    assertEquals("", PullRequests.Pr.NONE.label());
    assertEquals("", PullRequests.Pr.NONE.suffix());
    assertEquals("#123 ✓", new PullRequests.Pr(123, "✓").label());
    assertEquals(" #123✓", new PullRequests.Pr(123, "✓").suffix());
    assertEquals("#7", new PullRequests.Pr(7, "").label());
    assertEquals(" #7", new PullRequests.Pr(7, "").suffix());
  }

  @Test void parsesOpenPrWithPassingChecks() {
    String json = "{\"number\":42,\"state\":\"OPEN\",\"statusCheckRollup\":[{\"__typename\":\"CheckRun\",\"conclusion\":\"SUCCESS\","
        + "\"status\":\"COMPLETED\"},{\"__typename\":\"StatusContext\",\"state\":\"SUCCESS\"}]}";
    assertEquals(new PullRequests.Pr(42, "✓"), PullRequests.parse(json));
  }

  @Test void prStateAfterTheRollupIsFound() {
    String json = "{\"number\":5,\"statusCheckRollup\":[{\"state\":\"PENDING\"}],\"state\":\"OPEN\"}";
    assertEquals(new PullRequests.Pr(5, "⏳"), PullRequests.parse(json));
  }

  @Test void mergedOrClosedPrIsNone() {
    assertEquals(PullRequests.Pr.NONE, PullRequests.parse("{\"number\":5,\"state\":\"MERGED\",\"statusCheckRollup\":[]}"));
    assertEquals(PullRequests.Pr.NONE, PullRequests.parse("{\"number\":5,\"statusCheckRollup\":[{\"state\":\"SUCCESS\"}],\"state\":\"CLOSED\"}"));
    assertEquals(PullRequests.Pr.NONE, PullRequests.parse(""));
  }

  @Test void noChecksIsEmptyCi() {
    assertEquals(new PullRequests.Pr(9, ""), PullRequests.parse("{\"number\":9,\"state\":\"OPEN\",\"statusCheckRollup\":[]}"));
    assertEquals(new PullRequests.Pr(9, ""), PullRequests.parse("{\"number\":9,\"state\":\"OPEN\"}"));
  }

  @Test void ciFailureWinsOverPending() {
    assertEquals("✗", PullRequests.ci("{\"status\":\"IN_PROGRESS\",\"conclusion\":\"\"},{\"status\":\"COMPLETED\",\"conclusion\":\"FAILURE\"}"));
    assertEquals("✗", PullRequests.ci("{\"state\":\"ERROR\"}"));
    assertEquals("✗", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"TIMED_OUT\"}"));
    assertEquals("✗", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"CANCELLED\"}"));
  }

  @Test void ciPendingStates() {
    assertEquals("⏳", PullRequests.ci("{\"status\":\"QUEUED\",\"conclusion\":\"\"}"));
    assertEquals("⏳", PullRequests.ci("{\"state\":\"EXPECTED\"}"));
    assertEquals("⏳", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"SUCCESS\"},{\"state\":\"PENDING\"}"));
  }

  @Test void ciPassingAndSkipped() {
    assertEquals("✓", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"SUCCESS\"},{\"status\":\"COMPLETED\",\"conclusion\":\"SKIPPED\"}"));
    assertEquals("", PullRequests.ci(""));
  }

  @Test void actionRequiredAndStartupFailureAreFailures() {
    assertEquals("✗", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"ACTION_REQUIRED\"}"));
    assertEquals("✗", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"STARTUP_FAILURE\"}"));
    assertEquals("✓", PullRequests.ci("{\"status\":\"COMPLETED\",\"conclusion\":\"SUCCESS\"}"));
  }
}
