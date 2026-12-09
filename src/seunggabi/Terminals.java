package seunggabi;

import com.intellij.openapi.application.ApplicationManager;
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
    TtyConnector[] tty = new TtyConnector[tabs.length];
    for (int i = 0; i < tabs.length; i++) {
      TerminalWidget w = TerminalToolWindowManager.findWidgetByContent(tabs[i]);
      tty[i] = w == null ? null : w.getTtyConnector();
    }
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      boolean[] running = new boolean[tabs.length];
      for (int i = 0; i < tabs.length; i++) running[i] = running(tty[i]);
      List<Integer> close = toClose(running, selected);
      ApplicationManager.getApplication().invokeLater(() -> {
        int n = 0;
        for (int i : close) if (!p.isDisposed() && cm.getIndexOfContent(tabs[i]) >= 0 && cm.removeContent(tabs[i], true)) n++;
        done.accept(n);
      });
    });
  }

  // Unknown (not a terminal, no process, lookup failed) counts as running: such a tab is kept
  private static boolean running(TtyConnector tty) {
    try {
      return tty == null || TerminalUtil.hasRunningCommands(tty);
    } catch (RuntimeException e) {
      return true;
    }
  }
}
