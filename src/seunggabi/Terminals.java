package seunggabi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.terminal.ui.TerminalWidget;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.jediterm.terminal.TtyConnector;
import org.jetbrains.plugins.terminal.TerminalToolWindowManager;
import org.jetbrains.plugins.terminal.TerminalUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * "Close Terminals" (and, opt-in, tabs left alone once a minute): closes a project's idle terminal tabs (a shell prompt, no command running) and keeps one. A tab
 * running a command (the agent, a tmux attach, a server) is never closed. Callers catch NoClassDefFoundError (no terminal plugin).
 */
final class Terminals {
  private static final Logger LOG = Logger.getInstance(Terminals.class);

  private Terminals() {}

  /** Indexes to close: every idle tab, except one kept when none is running (the selected one, else the first). */
  static List<Integer> toClose(boolean[] running, int selected) {
    boolean any = false;
    for (boolean r : running) any |= r;
    int keep = any ? -1 : (selected >= 0 && selected < running.length ? selected : 0);
    List<Integer> out = new ArrayList<>();
    for (int i = 0; i < running.length; i++) if (!running[i] && i != keep) out.add(i);
    return out;
  }

  /** EDT. Checks the tabs off the EDT (process lookup), closes back on it; done gets the number closed. */
  static void closeIdle(Project p, IntConsumer done) {
    ToolWindow tw = p.isDisposed() ? null : ToolWindowManager.getInstance(p).getToolWindow("Terminal");
    if (tw == null) {
      done.accept(0);
      return;
    }
    ContentManager cm = tw.getContentManager();
    Content[] tabs = cm.getContents();
    if (tabs.length < 2) {
      done.accept(0);
      return;
    }
    int selected = List.of(tabs).indexOf(cm.getSelectedContent());
    // a classic tab has a TtyConnector, a reworked one (2025.3+) only a view
    Object[] tab = new Object[tabs.length];
    for (int i = 0; i < tabs.length; i++) {
      TerminalWidget w = TerminalToolWindowManager.findWidgetByContent(tabs[i]);
      tab[i] = w != null ? w.getTtyConnector() : reworked(p, tabs[i]);
    }
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      boolean[] running = new boolean[tabs.length];
      for (int i = 0; i < tabs.length; i++) running[i] = running(tab[i]);
      long unknown = java.util.Arrays.stream(tab).filter(java.util.Objects::isNull).count();
      List<Integer> close = toClose(running, selected);
      int busy = (int) java.util.stream.IntStream.range(0, running.length).filter(i -> running[i]).count();
      ApplicationManager.getApplication().invokeLater(() -> {
        int n = 0;
        for (int i : close) if (!p.isDisposed() && cm.getIndexOfContent(tabs[i]) >= 0 && cm.removeContent(tabs[i], true)) n++;
        LOG.info("Close Terminals in " + p.getName() + ": " + tabs.length + " tabs, " + busy + " running or unknown (" + unknown + " unknown), " + n + " closed");
        done.accept(n);
      });
    });
  }

  private static Object reworked(Project p, Content c) {
    try {
      return ReworkedTerminals.view(p, c);
    } catch (LinkageError | RuntimeException e) {
      return null;
    }
  }

  // Unknown (not a terminal, no process, lookup failed) counts as running: such a tab is kept
  private static boolean running(Object tab) {
    try {
      if (tab instanceof TtyConnector tty) return TerminalUtil.hasRunningCommands(tty);
      if (tab != null) return ReworkedTerminals.running(tab);
      return true;
    } catch (LinkageError | RuntimeException | InterruptedException e) {
      return true;
    }
  }
}
