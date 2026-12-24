package com.github.ozanaaslan.ts3jbridge.js;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.NativeArray;
import org.mozilla.javascript.NativeObject;
import org.mozilla.javascript.ScriptableObject;

/** Every example in docs/index.html and every solution of the learning game runs (JavaScript) or compiles (Java). */
class DocsTest {

    private static final Path DOCS = Path.of("..", "docs", "src");
    private static final Pattern EXAMPLE = Pattern.compile("<pre data-lang=\"(js|java)\"(?: data-wrap=\"(\\w+)\")?>(.*?)</pre>", Pattern.DOTALL);
    private static final String IMPORTS = """
            import com.github.ozanaaslan.ts3jbridge.api.*;
            import com.github.ozanaaslan.ts3jbridge.api.audio.*;
            import com.github.ozanaaslan.ts3jbridge.api.client.*;
            import com.github.ozanaaslan.ts3jbridge.api.command.*;
            import com.github.ozanaaslan.ts3jbridge.api.event.*;
            import com.github.ozanaaslan.ts3jbridge.api.event.client.*;
            import com.github.ozanaaslan.ts3jbridge.api.event.sdk.*;
            import com.github.ozanaaslan.ts3jbridge.api.module.Module;
            import com.github.ozanaaslan.ts3jbridge.api.sdk.*;
            import com.github.ozanaaslan.ts3jbridge.api.settings.*;
            import com.github.ozanaaslan.ts3jbridge.api.ui.*;
            import com.github.ozanaaslan.ts3jbridge.api.widget.Widget;
            import static com.github.ozanaaslan.ts3jbridge.api.widget.Element.*;
            """;

    private record Example(String lang, String wrap, String code) {}

    private static List<Example> examples() throws Exception {
        List<Example> all = new ArrayList<>();
        Matcher m = EXAMPLE.matcher(Files.readString(DOCS.resolve("index.html")));
        while (m.find()) {
            all.add(new Example(m.group(1), m.group(2), m.group(3).replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")));
        }
        Context cx = Context.enter();
        try {
            cx.setLanguageVersion(Context.VERSION_ECMASCRIPT);
            ScriptableObject global = cx.initStandardObjects();
            cx.evaluateString(global, "var window = this;", "window", 1, null);
            cx.evaluateString(global, Files.readString(DOCS.resolve("levels.js")), "levels.js", 1, null);
            for (Object o : (NativeArray) global.get("LEVELS")) {
                NativeObject level = (NativeObject) o;
                String code = level.get("code").toString();
                int i = 0;
                for (Object gap : (NativeArray) level.get("gaps")) {
                    code = code.replace("{{" + i++ + "}}", ((NativeArray) ((NativeArray) gap).get(0)).get(0).toString());
                }
                assertTrue(!code.contains("{{"), code);
                all.add(new Example(level.get("lang").toString(), (String) level.get("wrap"), code));
            }
        } finally {
            Context.exit();
        }
        assertTrue(all.size() > 30, "only " + all.size() + " examples found");
        return all;
    }

    @Test
    void scriptsRun() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Example e : examples()) {
            if (e.lang.equals("js")) {
                String problem = new ScriptEngineTest().tryScript(e.code);
                if (problem != null) {
                    problems.add(problem + "\n" + e.code);
                }
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n\n", problems));
    }

    @Test
    void javaCompiles() throws Exception {
        List<JavaFileObject> files = new ArrayList<>();
        int n = 0;
        for (Example e : examples()) {
            if (e.lang.equals("java")) {
                String name = "Example" + n++;
                String wrap = e.wrap == null ? "statements" : e.wrap;
                String code = switch (wrap) {
                    case "file" -> e.code;
                    case "members" -> "public class " + name + " extends Module {\n" + e.code + "\n}";
                    default -> "public class " + name + " extends Module { void run() throws Exception {\n" + e.code + "\n} }";
                };
                String text = "package docs" + n + ";\n" + IMPORTS + code;
                Matcher type = Pattern.compile("class (\\w+)").matcher(code);
                type.find();
                files.add(new SimpleJavaFileObject(URI.create("string:///docs" + n + "/" + type.group(1) + ".java"), JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignore) {
                        return text;
                    }
                });
            }
        }
        StringBuilder problems = new StringBuilder();
        ToolProvider.getSystemJavaCompiler().getTask(null, null, d -> {
            if (d.getKind() == javax.tools.Diagnostic.Kind.ERROR) {
                problems.append(d).append('\n');
            }
        }, List.of("-proc:none", "-classpath", System.getProperty("java.class.path"), "-d", Files.createDirectories(Path.of("target", "docs-test")).toString()),
                null, files).call();
        assertTrue(problems.isEmpty(), problems.toString());
    }
}
