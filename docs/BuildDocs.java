import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocTrees;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;
import javax.tools.ToolProvider;

/**
 * Writes docs/index.html: docs/src/index.html with the learning game (levels.js) and the API reference,
 * which is read from the sources of ts3jbridge-sdk, in one file that needs nothing else. Run it in the
 * project folder after changing the API or the texts: java docs/BuildDocs.java
 * With a folder behind it, that one also gets the same as Markdown, for coding agents and for searching: guide.md,
 * api.md (what modules usually need) and sdk.md (TeamSpeak's functions and raw events).
 */
public class BuildDocs {

    private static final TreeMap<String, String> TYPES = new TreeMap<>();
    private static final TreeMap<String, String> TEXTS = new TreeMap<>();
    private static int members;

    public static void main(String[] args) throws Exception {
        List<Path> sources = new ArrayList<>();
        for (String root : List.of("ts3jbridge-sdk/src/main/java", "ts3jbridge-sdk/src/generated/java")) {
            try (Stream<Path> s = Files.walk(Path.of(root))) {
                s.filter(p -> p.toString().endsWith(".java")).forEach(sources::add);
            }
        }
        var compiler = ToolProvider.getSystemJavaCompiler();
        var files = compiler.getStandardFileManager(null, null, java.nio.charset.StandardCharsets.UTF_8);
        JavacTask task = (JavacTask) compiler.getTask(null, files, d -> { }, List.of("-proc:none"), null, files.getJavaFileObjectsFromPaths(sources));
        DocTrees docs = DocTrees.instance(task);
        for (CompilationUnitTree unit : task.parse()) {
            new Reader(docs).scan(unit, null);
        }
        Path src = Path.of("docs", "src");
        String page = Files.readString(src.resolve("index.html"))
                .replace("<!DOCTYPE html>", "<!DOCTYPE html>\n<!-- Made by BuildDocs.java from docs/src. Do not edit. -->")
                .replace("<script src=\"levels.js\"></script>", "<script>\n" + Files.readString(src.resolve("levels.js")).replace("</", "<\\/") + "</script>")
                .replace("<script src=\"reference.js\"></script>",
                        "<script>\nwindow.REFERENCE = [\n" + String.join(",\n", TYPES.values()) + "\n];\n</script>");
        Files.writeString(Path.of("docs", "index.html"), page.replace("\r\n", "\n"));
        if (args.length > 0) {
            Path to = Files.createDirectories(Path.of(args[0]));
            Files.writeString(to.resolve("guide.md"), markdown(Files.readString(src.resolve("index.html")).replace("\r\n", "\n")));
            Files.writeString(to.resolve("api.md"), "# API\n\nMade from the sources of the SDK. How to use it is in guide.md.\n" + texts("high"));
            Files.writeString(to.resolve("sdk.md"), "# TeamSpeak's own functions and raw events\n\nOnly needed for what api.md does not offer.\n" + texts("low"));
        }
        System.out.println(TYPES.size() + " types, " + members + " members");
    }

    private static String texts(String area) {
        return String.join("", TEXTS.subMap(area, area + Character.MAX_VALUE).values());
    }

    private static final Pattern CODE = Pattern.compile("(?s)<pre(?: data-lang=\"(\\w+)\")?[^>]*>(.*?)</pre>");

    /** The guide without the game and the reference. Knows only the few elements that the guide uses. */
    private static String markdown(String html) {
        String s = html.substring(html.indexOf("<main>") + 6, html.indexOf("</main>"))
                .replaceAll("(?s)<section id=\"(learn|reference)\">.*?</section>", "");
        List<String> code = new ArrayList<>(); // stays as it is
        s = CODE.matcher(s).replaceAll(m -> {
            code.add("\n\n```" + (m.group(1) == null ? "" : m.group(1)) + "\n" + plain(m.group(2)) + "\n```\n\n");
            return "\u0001" + (code.size() - 1) + "\u0002";
        });
        s = Pattern.compile("(?s)\\s*<tr>(.*?)</tr>").matcher(s).replaceAll(m -> {
            String row = m.group(1).replace("|", "\\|").replaceAll("\\s*\n\\s*", " ").replaceAll("</t[hd]>\\s*<t[hd][^>]*>", " | ").replaceAll("</?t[hd][^>]*>", "");
            String line = "\n| " + row + " |";
            return Matcher.quoteReplacement(m.group(1).contains("<th") ? "\n" + line + "\n|" + " --- |".repeat(m.group(1).split("<th").length - 1) : line);
        });
        s = s.replaceAll("</table>", "\n").replaceAll("<h1>", "\n\n# ").replaceAll("<h2>", "\n\n## ").replaceAll("<h3[^>]*>", "\n\n### ").replaceAll("</h\\d>", "\n")
                .replaceAll("<summary>(.*?)</summary>", "\n\n### $1\n").replaceAll("<p[^>]*>", "\n\n").replaceAll("\\s*<li>", "\n- ")
                .replaceAll("</?(?:b|strong)>", "**").replaceAll("</?code>", "`")
                .replaceAll("<a href=\"(http[^\"]*)\"[^>]*>(.*?)</a>", "[$2]($1)").replaceAll("(?s)<!--.*?-->", "");
        s = plain(s);
        for (int i = 0; i < code.size(); i++) {
            s = s.replace("\u0001" + i + "\u0002", code.get(i));
        }
        return s.replaceAll("[ \\t]+\n", "\n").replaceAll("\n{3,}", "\n\n").strip() + "\n";
    }

    private static String plain(String html) {
        return html.replaceAll("</?[a-zA-Z][^>]*>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&amp;", "&");
    }

    private static final class Reader extends TreePathScanner<Void, Void> {
        private final DocTrees docs;
        private final List<String> lines = new ArrayList<>(); // of the type that is read right now

        Reader(DocTrees docs) {
            this.docs = docs;
        }

        @Override
        public Void visitClass(ClassTree c, Void v) {
            boolean inInterface = getCurrentPath().getParentPath().getLeaf() instanceof ClassTree outer
                    && (outer.getKind() == Tree.Kind.INTERFACE);
            if (!inInterface && !c.getModifiers().getFlags().contains(Modifier.PUBLIC)) {
                return null;
            }
            String pkg = getCurrentPath().getCompilationUnit().getPackageName().toString();
            StringBuilder name = new StringBuilder(c.getSimpleName());
            for (TreePath p = getCurrentPath().getParentPath(); p != null; p = p.getParentPath()) {
                if (p.getLeaf() instanceof ClassTree o) {
                    name.insert(0, o.getSimpleName() + ".");
                }
            }
            String kind = c.getKind() == Tree.Kind.ANNOTATION_TYPE ? "annotation" : c.getKind().name().toLowerCase();
            List<String> out = new ArrayList<>();
            boolean isInterface = c.getKind() == Tree.Kind.INTERFACE;
            for (Tree t : c.getMembers()) {
                TreePath path = new TreePath(getCurrentPath(), t);
                if (t instanceof MethodTree m) {
                    var flags = m.getModifiers().getFlags();
                    boolean visible = isInterface ? !flags.contains(Modifier.PRIVATE) : flags.contains(Modifier.PUBLIC) || flags.contains(Modifier.PROTECTED);
                    boolean generated = getCurrentPath().getCompilationUnit().getSourceFile().getName().contains("generated");
                    boolean boring = m.getModifiers().getAnnotations().stream().anyMatch(a -> a.toString().contains("Override"))
                            && docs.getDocComment(path) == null || m.getReturnType() == null && generated;
                    if (!visible || boring || m.getName().toString().matches("equals|hashCode|toString|<init>") && docs.getDocComment(path) == null) {
                        continue;
                    }
                    List<String> ps = new ArrayList<>();
                    for (VariableTree p : m.getParameters()) {
                        String type = tidy(p.getType().toString());
                        ps.add((p.toString().contains("...") && type.endsWith("[]") ? type.substring(0, type.length() - 2) + "..." : type) + " " + p.getName());
                    }
                    String returns = m.getReturnType() == null ? "" : tidy(m.getReturnType().toString()) + " ";
                    String call = m.getReturnType() == null ? "new " + c.getSimpleName() : m.getName().toString();
                    out.add(member((flags.contains(Modifier.STATIC) ? "static " : "") + returns + call + "(" + String.join(", ", ps) + ")", path));
                } else if (t instanceof VariableTree f) {
                    boolean constant = f.toString().contains("/*public static final*/") || f.toString().contains(" enum ") || isEnumConstant(c, f);
                    if (constant) {
                        out.add(member(f.getName().toString(), path));
                    } else if (kind.equals("record") && !f.getModifiers().getFlags().contains(Modifier.STATIC)) {
                        out.add(member(tidy(f.getType().toString()) + " " + f.getName() + "()", path));
                    } else if (isInterface || f.getModifiers().getFlags().containsAll(List.of(Modifier.PUBLIC, Modifier.STATIC))) {
                        out.add(member(tidy(f.getType().toString()) + " " + f.getName(), path));
                    }
                }
            }
            StringBuilder text = new StringBuilder("\n## " + name + "\n\n`" + kind + " " + pkg + "." + name + "`\n");
            String about = doc(getCurrentPath());
            text.append(about.isEmpty() ? "" : "\n" + about + "\n").append(lines.isEmpty() ? "" : "\n").append(String.join("", lines));
            lines.clear();
            members += out.size();
            String area = pkg.endsWith(".sdk") ? "low" : "high";
            TYPES.put(area + pkg + "." + name, "{\"a\":\"" + area + "\",\"p\":" + json(pkg) + ",\"n\":" + json(name.toString()) + ",\"k\":\"" + kind
                    + "\",\"d\":" + json(doc(getCurrentPath())) + ",\"m\":[" + String.join(",", out) + "]}");
            TEXTS.put(area + pkg + "." + name, text.toString());
            return super.visitClass(c, v);
        }

        @Override
        public Void visitMethod(MethodTree m, Void v) {
            return null; // nothing local
        }

        private static boolean isEnumConstant(ClassTree c, VariableTree f) {
            return c.getKind() == Tree.Kind.ENUM && f.getType() != null && f.getType().toString().equals(c.getSimpleName().toString())
                    && f.getModifiers().getFlags().containsAll(List.of(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL));
        }

        private String member(String signature, TreePath path) {
            String about = doc(path);
            lines.add("- `" + signature + "`" + (about.isEmpty() ? "" : ": " + about.replace("\n", " ")) + "\n");
            return "[" + json(signature) + "," + json(doc(path)) + "]";
        }

        private String doc(TreePath path) {
            String d = docs.getDocComment(path);
            if (d == null) {
                return "";
            }
            return d.replaceAll("\\{@(?:code|literal)\\s+([^}]*(?:\\{[^}]*\\}[^}]*)*)\\}", "$1")
                    .replaceAll("\\{@value\\s*([^}]*)\\}", "$1")
                    .replaceAll("\\{@link(?:plain)?\\s+[^}\\s]+\\s+([^}]+)\\}", "$1")
                    .replaceAll("\\{@link(?:plain)?\\s+#?([^}]+)\\}", "$1").replace("#", ".")
                    .replaceAll("(?m)^\\s*@param\\s+(\\S+)", "\n$1:").replaceAll("(?m)^\\s*@return\\s+", "\nReturns ")
                    .replaceAll("(?m)^\\s*@throws\\s+(\\S+)", "\nThrows $1:")
                    .replaceAll("</?(?:p|pre|ul|li|b|i|code|em|a)\\b[^>]*>", " ")
                    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                    .replaceAll("[ \\t]*\\n(?!\\n)[ \\t]*", " ").replaceAll(" {2,}", " ").strip();
        }

        private static String tidy(String type) {
            return type.replaceAll("\\b(?:[a-z][a-z0-9]*\\.)+(?=[A-Z])", "");
        }

        private static String json(String s) {
            return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "").replace("\t", " ").replace("</", "<\\/") + '"';
        }
    }
}
