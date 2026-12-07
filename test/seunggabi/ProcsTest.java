package seunggabi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProcsTest {
  @Test void returnsStdout() {
    assertEquals("hi\n", Procs.output(new ProcessBuilder("echo", "hi"), 5));
  }

  @Test void nonZeroExitIsNull() {
    assertNull(Procs.output(new ProcessBuilder("sh", "-c", "echo out; exit 3"), 5));
  }

  @Test void missingCommandIsNull() {
    assertNull(Procs.output(new ProcessBuilder("/no/such/command"), 5));
  }

  // The old code read stdout before waitFor(timeout), so a stalled tmux / gh / git blocked the caller forever
  @Test void stalledChildIsKilledAtTheLimit() {
    long t = System.nanoTime();
    assertNull(Procs.output(new ProcessBuilder("sleep", "30"), 1));
    assertTrue(System.nanoTime() - t < 10_000_000_000L, "returned at the limit, not after the child");
  }

  @Test void grandchildHoldingThePipeIsKilledToo() {
    long t = System.nanoTime();
    assertNull(Procs.output(new ProcessBuilder("sh", "-c", "sleep 30; true"), 1));
    assertTrue(System.nanoTime() - t < 10_000_000_000L);
  }

  @Test void orphanHoldingThePipeAfterTheChildExitedDoesNotBlock() {
    long t = System.nanoTime();
    // macOS: the job keeps stdout open and the read times out (null); Linux sh detaches it ("") — neither may block
    Procs.output(new ProcessBuilder("sh", "-c", "sleep 30 & exit 0"), 1);
    assertTrue(System.nanoTime() - t < 10_000_000_000L, "the child exited at once, but its background job may keep stdout open");
  }

  @Test void largeOutputIsReadWhole() {
    String out = Procs.output(new ProcessBuilder("sh", "-c", "head -c 300000 /dev/zero | tr '\\0' x"), 10);
    assertNotNull(out);
    assertEquals(300_000, out.length(), "more than a pipe buffer: reading must not wait for exit first");
  }
}
