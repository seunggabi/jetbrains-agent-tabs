package seunggabi;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

/**
 * Shortcut logic shared by macOS and Windows/Linux, kept free of IDE state so it can be unit tested. macOS uses Cmd
 * (⌘1…⌘9, ⌘[ / ⌘], ⌘', ⌘0, ⌘T); Windows and Linux use Ctrl+Alt, whose keys are keymap actions (rebindable) because
 * Ctrl+digit, Alt+digit and Ctrl+T already mean something in the IDE and in shells.
 */
final class Shortcuts {
  enum Os { MAC, WINDOWS, LINUX }

  private Shortcuts() {}

  static Os os(boolean mac, boolean windows) {
    return mac ? Os.MAC : windows ? Os.WINDOWS : Os.LINUX;
  }

  /**
   * Tab (or window) to switch to for a key: 1…8 = n-th, 9 = last, [ / ] = previous / next (wrapping); -1 for any other
   * key or a tab that does not exist. `current` is -1 when the tab on screen is not known.
   */
  static int index(int keyCode, int current, int size) {
    if (size < 1) return -1;
    int i;
    if (keyCode == KeyEvent.VK_OPEN_BRACKET) i = (Math.max(current, 0) - 1 + size) % size;
    else if (keyCode == KeyEvent.VK_CLOSE_BRACKET) i = (current + 1) % size;
    else if (keyCode == KeyEvent.VK_9) i = size - 1;
    else if (keyCode >= KeyEvent.VK_1 && keyCode <= KeyEvent.VK_8) i = keyCode - KeyEvent.VK_1;
    else return -1;
    return i < size ? i : -1;
  }

  /**
   * True when Ctrl+Alt+key types a character instead of being a shortcut: Windows reports AltGr as Ctrl+Alt, so on a
   * German layout AltGr+8 (`[`) arrives as Ctrl+Alt+8. Such keys are left to the editor and the terminal.
   */
  static boolean typesChar(int modifiersEx, char keyChar, int keyCode) {
    if ((modifiersEx & InputEvent.ALT_GRAPH_DOWN_MASK) != 0) return true;
    if (keyChar == KeyEvent.CHAR_UNDEFINED || Character.isISOControl(keyChar)) return false;
    char base = base(keyCode);
    return base == 0 || Character.toLowerCase(keyChar) != Character.toLowerCase(base);
  }

  // The character a key types without modifiers on a US layout; 0 when unknown
  private static char base(int keyCode) {
    if (keyCode >= KeyEvent.VK_0 && keyCode <= KeyEvent.VK_9 || keyCode >= KeyEvent.VK_A && keyCode <= KeyEvent.VK_Z) return (char) keyCode;
    return switch (keyCode) {
      case KeyEvent.VK_OPEN_BRACKET -> '[';
      case KeyEvent.VK_CLOSE_BRACKET -> ']';
      case KeyEvent.VK_QUOTE -> '\'';
      case KeyEvent.VK_BACK_QUOTE -> '`';
      default -> 0;
    };
  }

  /**
   * True when a key's actions are ours alone: at least one Agent Tabs action, and no other action except the IDE's
   * Previous / Next Project Window, which do the same job (Ctrl+Alt+[ / ]).
   */
  static boolean ours(java.util.List<String> actionIds) {
    boolean any = false;
    for (String id : actionIds) {
      if (id.startsWith("BranchTab.")) any = true;
      else if (!id.equals("PreviousProjectWindow") && !id.equals("NextProjectWindow")) return false;
    }
    return any;
  }

  /** The default keys, for the getting-started notification and the settings page. */
  static String summary(Os os) {
    return switch (os) {
      case MAC -> "⌘1…⌘8 tab, ⌘9 last, ⌘[ / ⌘] previous / next, ⌘' longest waiting, ⌘0 tab manager, ⌘T terminal";
      case WINDOWS -> "Ctrl+Alt+1…8 window, Ctrl+Alt+9 last, Ctrl+Alt+[ / ] previous / next, Ctrl+Alt+' longest waiting,"
          + " Ctrl+Alt+0 Project Tabs, Ctrl+Alt+` terminal (Settings → Keymap → Plugins → Agent Tabs to change)";
      case LINUX -> "Ctrl+Alt+1…3 window (4…9 are debugger keys: assign them in Keymap), Ctrl+Alt+[ / ] previous / next,"
          + " Ctrl+Alt+' longest waiting, Ctrl+Alt+0 Project Tabs, Ctrl+Alt+` terminal";
    };
  }
}
