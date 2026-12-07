package seunggabi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Child processes with a time limit that holds even while their output is being read. */
final class Procs {
  /** Readers may stay blocked on a pipe an orphaned grandchild keeps open: daemon threads, never the shared pools. */
  private static final ExecutorService READERS = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r, "agent-tabs process reader");
    t.setDaemon(true);
    return t;
  });

  private Procs() {}

  /**
   * The process's stdout as UTF-8, or null on a non-zero exit, an I/O error or the time limit. A read blocks until every
   * process holding the pipe closes it, so a waitFor(timeout) after the read never fires: the read itself is bounded,
   * and on the limit the child and its children (tmux, gh, git) are killed.
   */
  static String output(ProcessBuilder pb, long seconds) {
    Process p;
    try {
      p = pb.start();
    } catch (IOException e) {
      return null;
    }
    CompletableFuture<byte[]> read = CompletableFuture.supplyAsync(() -> {
      try {
        return p.getInputStream().readAllBytes();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }, READERS);
    try {
      byte[] out = read.get(seconds, TimeUnit.SECONDS);
      if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
        kill(p);
        return null;
      }
      return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
    } catch (TimeoutException | ExecutionException e) {
      kill(p);
      return null;
    } catch (InterruptedException e) {
      kill(p);
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private static void kill(Process p) {
    p.descendants().forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
  }
}
