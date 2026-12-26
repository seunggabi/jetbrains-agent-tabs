package seunggabi;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LaTeX as plain Unicode: x^2 → x², \frac{a}{b} → a/b.
 * shortcut: one line of text, no stacked fractions or matrices, needs a math library when agents write those often.
 */
final class ChatMath {
  private static final Map<String, String> SYMBOLS = Map.<String, String>ofEntries(
      Map.entry("alpha", "α"), Map.entry("beta", "β"), Map.entry("gamma", "γ"), Map.entry("delta", "δ"), Map.entry("epsilon", "ε"),
      Map.entry("varepsilon", "ε"), Map.entry("eta", "η"), Map.entry("theta", "θ"), Map.entry("kappa", "κ"), Map.entry("lambda", "λ"),
      Map.entry("mu", "μ"), Map.entry("pi", "π"), Map.entry("rho", "ρ"), Map.entry("sigma", "σ"), Map.entry("tau", "τ"), Map.entry("phi", "φ"),
      Map.entry("chi", "χ"), Map.entry("psi", "ψ"), Map.entry("omega", "ω"), Map.entry("Gamma", "Γ"), Map.entry("Delta", "Δ"),
      Map.entry("Theta", "Θ"), Map.entry("Lambda", "Λ"), Map.entry("Pi", "Π"), Map.entry("Sigma", "Σ"), Map.entry("Phi", "Φ"), Map.entry("Omega", "Ω"),
      Map.entry("sum", "∑"), Map.entry("prod", "∏"), Map.entry("int", "∫"), Map.entry("partial", "∂"), Map.entry("nabla", "∇"), Map.entry("infty", "∞"),
      Map.entry("times", "×"), Map.entry("cdot", "·"), Map.entry("div", "÷"), Map.entry("pm", "±"), Map.entry("le", "≤"), Map.entry("leq", "≤"),
      Map.entry("ge", "≥"), Map.entry("geq", "≥"), Map.entry("ne", "≠"), Map.entry("neq", "≠"), Map.entry("approx", "≈"), Map.entry("equiv", "≡"),
      Map.entry("propto", "∝"), Map.entry("in", "∈"), Map.entry("notin", "∉"), Map.entry("subset", "⊂"), Map.entry("subseteq", "⊆"), Map.entry("cup", "∪"),
      Map.entry("cap", "∩"), Map.entry("emptyset", "∅"), Map.entry("forall", "∀"), Map.entry("exists", "∃"), Map.entry("neg", "¬"), Map.entry("land", "∧"),
      Map.entry("lor", "∨"), Map.entry("to", "→"), Map.entry("rightarrow", "→"), Map.entry("leftarrow", "←"), Map.entry("Rightarrow", "⇒"),
      Map.entry("implies", "⇒"), Map.entry("iff", "⇔"), Map.entry("ldots", "…"), Map.entry("cdots", "⋯"), Map.entry("dots", "…"), Map.entry("quad", "  "),
      Map.entry("left", ""), Map.entry("right", ""), Map.entry("log", "log"), Map.entry("ln", "ln"), Map.entry("exp", "exp"), Map.entry("min", "min"),
      Map.entry("max", "max"), Map.entry("sin", "sin"), Map.entry("cos", "cos"), Map.entry("tan", "tan"), Map.entry("lim", "lim"));
  private static final String UP = "0123456789+-=()ni", UP_TO = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ", DOWN = "0123456789+-=()aeijnx", DOWN_TO = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑᵢⱼₙₓ";
  private static final Pattern COMMAND = Pattern.compile("\\\\([A-Za-z]+)");
  private static final Pattern FRACTION = Pattern.compile("\\\\[dt]?frac\\s*\\{([^{}]*)}\\s*\\{([^{}]*)}");
  private static final Pattern ROOT = Pattern.compile("\\\\sqrt\\s*\\{([^{}]*)}");
  private static final Pattern WORDS = Pattern.compile("\\\\(?:text|mathrm|mathbf|mathit|operatorname)\\s*\\{([^{}]*)}");
  private static final Pattern SCRIPT = Pattern.compile("([\\^_])(?:\\{([^{}]*)}|([^\\s{}\\\\]))");

  private ChatMath() {}

  static String unicode(String tex) {
    String s = COMMAND.matcher(tex).replaceAll(m -> Matcher.quoteReplacement(SYMBOLS.getOrDefault(m.group(1), m.group())));
    s = s.replaceAll("\\\\[,;:! ]", " ");
    for (int i = 0; i < 20; i++) { // the innermost braces first
      String before = s;
      s = WORDS.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(1)));
      s = SCRIPT.matcher(s).replaceAll(m -> Matcher.quoteReplacement(script(m.group(1).equals("^"), m.group(2) != null ? m.group(2) : m.group(3))));
      s = ROOT.matcher(s).replaceAll(m -> Matcher.quoteReplacement("√" + group(m.group(1))));
      s = FRACTION.matcher(s).replaceAll(m -> Matcher.quoteReplacement(group(m.group(1)) + "/" + group(m.group(2))));
      if (s.equals(before)) break;
    }
    return s.strip();
  }

  private static String group(String s) {
    return s.strip().matches("[\\p{L}\\p{N}√]*") ? s.strip() : "(" + s.strip() + ")";
  }

  // Unicode has only some raised and lowered letters: the others keep their mark, "x^(ab)" with a mark that is not read again
  private static String script(boolean up, String s) {
    String from = up ? UP : DOWN, to = up ? UP_TO : DOWN_TO, t = s.replace(" ", "");
    if (t.chars().allMatch(c -> from.indexOf(c) >= 0)) {
      StringBuilder b = new StringBuilder();
      for (char c : t.toCharArray()) b.append(to.charAt(from.indexOf(c)));
      return b.toString();
    }
    return (up ? "ˆ" : "ˍ") + group(s);
  }
}
