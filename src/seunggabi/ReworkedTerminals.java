package seunggabi;

import com.intellij.openapi.project.Project;
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTab;
import com.intellij.terminal.frontend.toolwindow.TerminalToolWindowTabsManager;
import com.intellij.terminal.frontend.view.TerminalView;
import com.intellij.terminal.frontend.view.TerminalViewSessionState;
import com.intellij.ui.content.Content;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;

/** The reworked terminal (2025.3+) has no classic TerminalWidget on its tabs; kept apart so a missing class only fails here. */
final class ReworkedTerminals {
  private ReworkedTerminals() {}

  /** EDT. The tab's view, or null when the content is not a reworked terminal tab. */
  static TerminalView view(Project p, Content c) {
    for (TerminalToolWindowTab t : TerminalToolWindowTabsManager.getInstance(p).getTabs()) if (t.getContent() == c) return t.getView();
    return null;
  }

  /** Off the EDT. A shell not connected yet answers "no children", so anything but a running session counts as busy. */
  static boolean running(Object view) throws InterruptedException {
    TerminalView v = (TerminalView) view;
    if (!(v.getSessionState().getValue() instanceof TerminalViewSessionState.Running)) return true;
    return BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, cont) -> v.hasChildProcesses(cont));
  }
}
