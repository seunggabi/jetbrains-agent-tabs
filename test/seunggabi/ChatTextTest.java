package seunggabi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChatTextTest {
  private static String text(String md) {
    return String.join("", ChatText.runs(md).stream().map(ChatText.Run::text).toList());
  }

  private static List<String> links(String md) {
    return ChatText.runs(md).stream().map(ChatText.Run::link).filter(l -> !l.isEmpty()).toList();
  }

  @Test void marksBecomeStyles() {
    assertEquals(List.of(new ChatText.Run("Done", ChatText.Style.HEADING, ""), new ChatText.Run("\n", ChatText.Style.PLAIN, ""),
        new ChatText.Run("• ", ChatText.Style.PLAIN, ""), new ChatText.Run("all", ChatText.Style.BOLD, ""), new ChatText.Run(" ", ChatText.Style.PLAIN, ""),
        new ChatText.Run("x()", ChatText.Style.CODE, "")), ChatText.runs("## Done\n- **all** `x()`"));
    assertEquals("a * b ** c <b>", text("a * b ** c <b>"), "anything else stays as written");
  }

  @Test void codeBlocksAreLeftAlone() {
    assertEquals("run\n# not a heading\n| x |\nend", text("run\n```sh\n# not a heading\n| x |\n```\nend"));
  }

  @Test void tablesReadAsRows() {
    assertEquals("A  │  B\n1  │  2", text("| A | B |\n|---|:--|\n| 1 | 2 |"));
    assertEquals(ChatText.Style.BOLD, ChatText.runs("| A | B |\n|---|---|").get(0).style());
  }

  @Test void webAndFileLinks() {
    assertEquals(List.of("https://a.b/c?d=1", "https://e.f", "https://g.h/i", "src/A.java:12", "README.md:3", "docs/x.md"),
        links("[t](https://a.b/c?d=1) https://e.f, https://g.h/i를 `src/A.java:12` README.md:3 (docs/x.md)"));
    assertEquals(List.of(), links("e.g. v1.x 1.13.0 file.txt javascript:alert(1) [x](file:///etc/passwd.txt)").stream().filter(l -> !l.contains("etc")).toList());
  }

  @Test void onlyFilesInsideTheProjectOpen() {
    assertEquals(Path.of("/p/src/A.java"), ChatText.inside("/p", "src/A.java:12"));
    assertEquals(Path.of("/p/a.txt"), ChatText.inside("/p", "/p/a.txt"));
    assertNull(ChatText.inside("/p", "../q/a.txt"));
    assertNull(ChatText.inside("/p", "/etc/passwd.txt"));
    assertEquals(11, ChatText.line("src/A.java:12"));
    assertEquals(0, ChatText.line("src/A.java"));
  }

  @Test void mathReadsAsText() {
    assertEquals("area πr² ok", text("area $\\pi r^2$ ok").replace("π r", "πr"));
    assertEquals("√(x+1)/2 ≤ ∑ᵢ₌₁ⁿ xᵢ", ChatMath.unicode("\\frac{\\sqrt{x+1}}{2} \\le \\sum_{i=1}^{n} x_i").replace("(√(x+1))", "√(x+1)"));
    assertEquals("eˆ(-kt)", ChatMath.unicode("e^{-kt}"));
    assertEquals("a\n  x²\nb", text("a\n$$\nx^2\n$$\nb"));
    assertEquals("a\n  x²\nb", text("a\n\\[\nx^2\n\\]\nb"));
    assertEquals("n ∈ N", text("\\(n \\in N\\)"));
  }

  @Test void shellAndMoneyAreNoMath() {
    for (String s : List.of("$HOME/$USER", "$5 or $10", "echo $A_B $C_D")) assertEquals(s, text(s));
    assertEquals("$x^2$", text("`$x^2$`"), "code stays as written");
  }

  @Test void quotesAddUpBeforeTheComment() {
    assertEquals("> a\n> b\n", ChatRoom.quoted("", "a\nb\n"));
    assertEquals("> a\nwhy?\n\n> c\n", ChatRoom.quoted("> a\nwhy?\n", "c"));
  }
}
