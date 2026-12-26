package seunggabi;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;

import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextPane;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.LabelView;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Messages as in a messenger: yours in yellow on the right, the agent's on the left, time beside them, a line per day. */
final class ChatBubbles extends JPanel implements Scrollable {
  private static final Color MINE = new Color(0xFEE500);
  private static final Color MINE_TEXT = new Color(0x1E1F22);
  private static final Color THEIRS = new JBColor(new Color(0xE4E6EB), new Color(0x4A4D54));
  // Set on every message: a text pane does not reliably take the dark theme's text color
  private static final Color THEIRS_TEXT = new JBColor(new Color(0x1E1F22), new Color(0xF0F1F2));
  private static final Color FAINT = new JBColor(new Color(0x6C707E), new Color(0xA8ADBD));
  private static final Color LINK = new JBColor(new Color(0x2B5FD9), new Color(0x8AB4FF));
  private static final Color CODE = new JBColor(new Color(0xD3D6DE), new Color(0x35383E));
  private static final String SIZE = "agent.chats.text.size";
  private static final int MIN_SIZE = 10, MAX_SIZE = 24;
  private static final Object LINK_KEY = new Object();
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT);
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL);
  private static final int MAX = 100; // each is a component laid out on the EDT

  private final MouseListener click;
  private final Consumer<String> open, quote;
  private int size = textSize();
  private List<ClaudeSessions.Msg> shown = List.of(), messages = List.of();

  /** Styled text, never HTML: messages hold whatever the agent or a web page wrote. */
  private final class Bubble extends JTextPane {
    final ClaudeSessions.Msg msg; // who "day" is a date line
    String time = "";
    private int measuredFor = -1;
    private Dimension measured;

    Bubble(ClaudeSessions.Msg m) {
      msg = m;
      setEditorKit(new WrapKit());
      setEditable(false);
      setOpaque(false);
      ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE); // or a new bubble scrolls the room
      setFont(JBUI.Fonts.label(plain() ? size - 2 : size));
      setBorder(plain() ? JBUI.Borders.empty(2, 4) : JBUI.Borders.empty(7, 11));
      // Only the agent writes Markdown; what you typed stays as typed
      for (ChatText.Run r : m.who().equals("agent") ? ChatText.runs(m.text())
          : List.of(new ChatText.Run((m.who().equals("tool") ? "🔧 " : "") + m.text(), ChatText.Style.PLAIN, ""))) append(r);
      SimpleAttributeSet spacing = new SimpleAttributeSet();
      StyleConstants.setLineSpacing(spacing, 0.15f);
      getStyledDocument().setParagraphAttributes(0, getDocument().getLength() + 1, spacing, false);
      MouseAdapter mouse = new MouseAdapter() {
        @Override public void mouseMoved(MouseEvent e) {
          String link = link(e);
          setCursor(Cursor.getPredefinedCursor(link.isEmpty() ? Cursor.TEXT_CURSOR : Cursor.HAND_CURSOR));
          setToolTipText(link.isEmpty() ? null : link); // the real target: the text may say something else
        }

        @Override public void mouseClicked(MouseEvent e) {
          String link = SwingUtilities.isLeftMouseButton(e) && getSelectionStart() == getSelectionEnd() ? link(e) : "";
          if (!link.isEmpty()) open.accept(link);
        }
      };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
    }

    private void append(ChatText.Run r) {
      SimpleAttributeSet a = new SimpleAttributeSet();
      Color c = plain() ? FAINT : mine() ? MINE_TEXT : THEIRS_TEXT;
      ChatText.Style s = r.style();
      StyleConstants.setForeground(a, r.link().isEmpty() ? c : LINK);
      StyleConstants.setUnderline(a, !r.link().isEmpty());
      StyleConstants.setBold(a, s == ChatText.Style.BOLD || s == ChatText.Style.HEADING);
      if (s == ChatText.Style.HEADING) StyleConstants.setFontSize(a, getFont().getSize() + JBUI.scale(2));
      if (s == ChatText.Style.CODE || s == ChatText.Style.BLOCK) {
        StyleConstants.setFontFamily(a, Font.MONOSPACED);
        StyleConstants.setBackground(a, CODE);
      }
      if (!r.link().isEmpty()) a.addAttribute(LINK_KEY, r.link());
      try {
        getDocument().insertString(getDocument().getLength(), r.text(), a);
      } catch (BadLocationException e) {
        throw new IllegalStateException(e);
      }
    }

    private String link(MouseEvent e) {
      int at = viewToModel2D(e.getPoint());
      Object link = at < 0 ? null : getStyledDocument().getCharacterElement(at).getAttributes().getAttribute(LINK_KEY);
      return link == null ? "" : (String) link;
    }

    // Made when asked for: one menu per bubble made long chats slow to open
    @Override public JPopupMenu getComponentPopupMenu() {
      if (msg == null || msg.who().equals("day")) return null;
      JPopupMenu menu = new JPopupMenu();
      JMenuItem all = new JMenuItem("Copy message"), part = new JMenuItem("Copy selection");
      all.addActionListener(e -> CopyPasteManager.getInstance().setContents(new StringSelection(msg.text())));
      part.addActionListener(e -> copy());
      JMenuItem reply = new JMenuItem("Quote in reply");
      reply.setToolTipText("The selected text, or the whole message, goes to the input field to comment on");
      reply.addActionListener(e -> quote.accept(getSelectedText() == null ? msg.text() : getSelectedText()));
      JMenuItem larger = new JMenuItem("Larger text"), smaller = new JMenuItem("Smaller text");
      larger.addActionListener(e -> changeText(1));
      smaller.addActionListener(e -> changeText(-1));
      menu.add(reply);
      menu.addSeparator();
      menu.add(all);
      menu.add(part);
      menu.addSeparator();
      menu.add(larger);
      menu.add(smaller);
      return menu;
    }

    boolean mine() {
      return msg.who().equals("user");
    }

    boolean plain() {
      return msg.who().equals("tool") || msg.who().equals("day");
    }

    Dimension size(int max) {
      if (max == measuredFor) return measured;
      Insets in = getInsets();
      int side = in.left + in.right;
      View v = getUI().getRootView(this);
      v.setSize(Integer.MAX_VALUE, Integer.MAX_VALUE);
      int w = Math.max(side + 10, Math.min((int) Math.ceil(v.getPreferredSpan(View.X_AXIS)) + side + 2, max));
      v.setSize(w - side, Integer.MAX_VALUE); // a wrapped text has no height before it has a width
      measuredFor = max;
      return measured = new Dimension(w, (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom);
    }
  }

  /** A text pane does not break a long address or path by itself: it would run out of the bubble. */
  private static final class WrapKit extends StyledEditorKit {
    @Override public ViewFactory getViewFactory() {
      ViewFactory f = super.getViewFactory();
      return e -> !AbstractDocument.ContentElementName.equals(e.getName()) ? f.create(e) : new LabelView(e) {
        @Override public float getMinimumSpan(int axis) {
          return axis == View.X_AXIS ? 0 : super.getMinimumSpan(axis);
        }

        @Override public int getBreakWeight(int axis, float pos, float len) {
          return axis == View.X_AXIS ? Math.max(GoodBreakWeight, super.getBreakWeight(axis, pos, len)) : super.getBreakWeight(axis, pos, len);
        }

        @Override public View breakView(int axis, int from, float pos, float len) {
          View v = super.breakView(axis, from, pos, len);
          if (axis != View.X_AXIS || v.getPreferredSpan(axis) <= len) return v;
          checkPainter();
          int to = getGlyphPainter().getBoundedPosition(this, from, pos, len);
          return to > from ? createFragment(from, to) : v;
        }
      };
    }
  }

  /** open: a web address or file[:line] was clicked; quote: answer this part of a message. */
  ChatBubbles(MouseListener click, Consumer<String> open, Consumer<String> quote) {
    this.click = click;
    this.quote = quote;
    this.open = open;
    addMouseListener(click);
    setLayout(new Column());
  }

  /** Text size of every room in every window. */
  static int textSize() {
    return Math.max(MIN_SIZE, Math.min(MAX_SIZE, PropertiesComponent.getInstance().getInt(SIZE, 13)));
  }

  private void changeText(int by) {
    PropertiesComponent.getInstance().setValue(SIZE, Math.max(MIN_SIZE, Math.min(MAX_SIZE, textSize() + by)), 13);
    show(messages); // the other rooms follow with their next refresh
  }

  /** Only the bubbles that changed are replaced, so a selection in the others stays. */
  void show(List<ClaudeSessions.Msg> all) {
    List<ClaudeSessions.Msg> next = rows(all.subList(from(all.size()), all.size()), ZoneId.systemDefault());
    messages = all;
    int same = 0;
    if (size != textSize()) {
      size = textSize();
      shown = List.of();
      removeAll();
    }
    while (same < next.size() && same < shown.size() && next.get(same).equals(shown.get(same))) same++;
    if (same == next.size() && same == shown.size()) return;
    for (int i = getComponentCount() - 1; i >= same; i--) remove(i);
    for (ClaudeSessions.Msg m : next.subList(same, next.size())) {
      Bubble b = new Bubble(m);
      b.addMouseListener(click);
      add(b);
    }
    shown = next;
    for (int i = 0; i < next.size(); i++) ((Bubble) getComponent(i)).time = time(next, i, ZoneId.systemDefault());
    revalidate();
    repaint();
  }

  /** First message shown: at most MAX, moving in steps so that one new message does not replace every bubble. */
  static int from(int size) {
    return size <= MAX ? 0 : (size - MAX / 2) / (MAX / 2) * (MAX / 2);
  }

  /** Adds a "day" line before the first message of each day. */
  static List<ClaudeSessions.Msg> rows(List<ClaudeSessions.Msg> msgs, ZoneId zone) {
    List<ClaudeSessions.Msg> out = new ArrayList<>();
    LocalDate day = null;
    for (ClaudeSessions.Msg m : msgs) {
      LocalDate d = m.time() == 0 ? day : LocalDate.ofInstant(Instant.ofEpochMilli(m.time()), zone);
      if (d != null && !d.equals(day)) out.add(new ClaudeSessions.Msg("day", DAY.format(d), 0));
      day = d;
      out.add(m);
    }
    return out;
  }

  /** The time beside a bubble; "" when the next one is from the same side in the same minute. */
  static String time(List<ClaudeSessions.Msg> rows, int i, ZoneId zone) {
    ClaudeSessions.Msg m = rows.get(i);
    if (m.time() == 0 || m.who().equals("tool")) return "";
    ClaudeSessions.Msg next = i + 1 < rows.size() ? rows.get(i + 1) : null;
    if (next != null && next.who().equals(m.who()) && next.time() / 60_000 == m.time() / 60_000) return "";
    return TIME.format(Instant.ofEpochMilli(m.time()).atZone(zone));
  }

  private static Font timeFont() {
    return JBUI.Fonts.label(10);
  }

  private final class Column implements LayoutManager {
    private int arrange(int width, boolean apply) {
      int edge = JBUI.scale(12), timeWidth = getFontMetrics(timeFont()).stringWidth("00:00 PM") + JBUI.scale(12);
      int y = JBUI.scale(8);
      Bubble before = null;
      for (Component c : getComponents()) {
        Bubble b = (Bubble) c;
        int room = width - 2 * edge;
        Dimension d = b.size(Math.max(JBUI.scale(40), b.plain() ? room : Math.min(room - timeWidth, room * 4 / 5)));
        if (before != null) y += JBUI.scale(before.msg.who().equals(b.msg.who()) ? 4 : 10);
        int x = b.msg.who().equals("day") ? (width - d.width) / 2 : b.mine() ? width - edge - d.width : edge;
        if (apply) b.setBounds(x, y, d.width, d.height);
        y += d.height;
        before = b;
      }
      return y + JBUI.scale(8);
    }

    @Override public Dimension preferredLayoutSize(Container p) {
      int w = p.getParent() == null ? p.getWidth() : p.getParent().getWidth();
      return new Dimension(w, arrange(w, false));
    }

    @Override public Dimension minimumLayoutSize(Container p) {
      return new Dimension(0, 0);
    }

    @Override public void layoutContainer(Container p) {
      arrange(p.getWidth(), true);
    }

    @Override public void addLayoutComponent(String name, Component c) {}

    @Override public void removeLayoutComponent(Component c) {}
  }

  @Override protected void paintComponent(Graphics g0) {
    super.paintComponent(g0);
    Graphics2D g = (Graphics2D) g0.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setFont(timeFont());
    int arc = JBUI.scale(16), tail = JBUI.scale(6), gap = JBUI.scale(5);
    Rectangle clip = g.getClipBounds();
    String before = "";
    for (Component c : getComponents()) {
      Bubble b = (Bubble) c;
      boolean first = !before.equals(b.msg.who());
      before = b.msg.who();
      if (b.plain() || b.getY() + b.getHeight() < clip.y || b.getY() > clip.y + clip.height) continue;
      int x = b.getX(), y = b.getY(), w = b.getWidth(), h = b.getHeight();
      g.setColor(b.mine() ? MINE : THEIRS);
      g.fillRoundRect(x, y, w, h, arc, arc);
      if (first) { // the tail, on the first bubble of a run
        int side = b.mine() ? x + w : x, out = b.mine() ? tail : -tail;
        g.fillPolygon(new int[]{side - 2 * out, side + out, side - out / 2}, new int[]{y, y + tail / 2, y + 2 * tail}, 3);
      }
      g.setColor(FAINT);
      g.drawString(b.time, b.mine() ? x - gap - g.getFontMetrics().stringWidth(b.time) : x + w + gap, y + h - JBUI.scale(3));
    }
    g.dispose();
  }

  @Override public Dimension getPreferredScrollableViewportSize() {
    return new Dimension(JBUI.scale(200), JBUI.scale(200));
  }

  @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
    return JBUI.scale(20);
  }

  @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
    return orientation == SwingConstants.VERTICAL ? r.height : r.width;
  }

  @Override public boolean getScrollableTracksViewportWidth() {
    return true;
  }

  @Override public boolean getScrollableTracksViewportHeight() {
    return getParent() != null && getParent().getHeight() > getPreferredSize().height;
  }
}
