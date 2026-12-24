package com.github.ozanaaslan.ts3jbridge.qt;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes rich text of BB code, as TeamSpeak has it, and of the harmless part of HTML. What it does not know stays as it was
 * typed. Nothing is loaded from the internet: a picture becomes a link, so nobody learns who looks at a description.
 */
final class Markup {

    private static final Pattern TAG = Pattern.compile("(?<open>[\\[<])(?<end>/?)(?<name>\\*|[a-zA-Z][a-zA-Z0-9]*)(?:=(?<value>[^\\]>\\n]*)|\\s+(?<more>[^\\]>\\n]*?))?\\s*/?(?<close>[\\]>])");
    private static final Pattern LINK = Pattern.compile("(?:https?|shadow)://[^\\s\\[\\]<>\"]+");
    private static final Pattern ATTRIBUTE = Pattern.compile("([a-z]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"']+))", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> SIMPLE = Map.ofEntries(Map.entry("b", "b"), Map.entry("strong", "b"), Map.entry("i", "i"), Map.entry("em", "i"), Map.entry("u", "u"),
            Map.entry("s", "s"), Map.entry("strike", "s"), Map.entry("sub", "sub"), Map.entry("sup", "sup"), Map.entry("h1", "h1"), Map.entry("h2", "h2"), Map.entry("h3", "h3"),
            Map.entry("code", "pre"), Map.entry("pre", "pre"), Map.entry("p", "p"), Map.entry("ul", "ul"), Map.entry("ol", "ol"), Map.entry("li", "li"), Map.entry("list", "ul"),
            Map.entry("table", "table"), Map.entry("tr", "tr"), Map.entry("td", "td"), Map.entry("th", "th"), Map.entry("center", "center"), Map.entry("left", "left"),
            Map.entry("right", "right"));

    private record Open(String name, String end) {}

    private Markup() {}

    static String html(String text) {
        StringBuilder out = new StringBuilder();
        Deque<Open> open = new ArrayDeque<>();
        Matcher m = TAG.matcher(text);
        int from = 0;
        while (m.find(from)) {
            words(text.substring(from, m.start()), out, open);
            from = m.end();
            boolean bb = m.group("open").equals("[");
            String name = m.group("name").toLowerCase(Locale.ROOT);
            if (bb != m.group("close").equals("]")) {
                words(m.group(), out, open);
            } else if (!m.group("end").isEmpty()) {
                if (open.stream().anyMatch(o -> o.name.equals(name))) {
                    close(name, out, open);
                } else if (!known(name)) {
                    words(m.group(), out, open);
                }
            } else if (name.equals("hr") || name.equals("br")) {
                out.append(name.equals("hr") ? "<hr />" : "<br />");
            } else if (bb && (name.equals("url") || name.equals("img"))) {
                from = link(text, m, name, out, open);
            } else if (!open(name, bb ? m.group("value") : null, bb ? "" : m.group("more"), out, open)) {
                words(m.group(), out, open);
            }
        }
        words(text.substring(from), out, open);
        while (!open.isEmpty()) {
            out.append(open.pop().end);
        }
        return out.toString();
    }

    private static boolean known(String name) {
        return SIMPLE.containsKey(name) || java.util.Set.of("url", "img", "color", "size", "font", "a", "span", "div", "*").contains(name);
    }

    /** Those inside are closed too. */
    private static void close(String name, StringBuilder out, Deque<Open> open) {
        while (!open.isEmpty()) {
            Open o = open.pop();
            out.append(o.end);
            if (o.name.equals(name)) {
                return;
            }
        }
    }

    private static boolean open(String name, String value, String more, StringBuilder out, Deque<Open> open) {
        if (open.size() > 40) {
            return false;
        }
        switch (name) {
            case "center", "left", "right" -> {
                out.append("<div align=\"").append(name).append("\">");
                open.push(new Open(name, "</div>"));
            }
            case "*", "li" -> {
                if (open.stream().noneMatch(o -> o.end.equals("</ul>") || o.end.equals("</ol>"))) {
                    return false;
                }
                if (open.stream().takeWhile(o -> !o.end.equals("</ul>") && !o.end.equals("</ol>")).anyMatch(o -> o.end.equals("</li>"))) {
                    close(open.stream().filter(o -> o.end.equals("</li>")).findFirst().orElseThrow().name, out, open);
                }
                out.append("<li>");
                open.push(new Open(name, "</li>"));
            }
            case "list" -> {
                String kind = value != null && value.matches("[1aAiI]") ? "ol" : "ul";
                out.append('<').append(kind).append('>');
                open.push(new Open(name, "</" + kind + ">"));
            }
            case "color", "font", "size", "span", "div", "a" -> {
                String color = name.equals("color") ? value : attribute(more, "color");
                String size = name.equals("size") ? value : attribute(more, "size");
                if (name.equals("a")) {
                    String to = attribute(more, "href");
                    if (to == null || !LINK.matcher(to).matches()) {
                        return false;
                    }
                    out.append("<a href=\"").append(plain(to)).append("\">");
                    open.push(new Open(name, "</a>"));
                    return true;
                }
                StringBuilder style = new StringBuilder();
                if (color != null && color.strip().matches("#[0-9a-fA-F]{6}|#[0-9a-fA-F]{3}|[a-zA-Z]{3,20}")) {
                    style.append("color:").append(color.strip()).append(';');
                }
                if (size != null && size.strip().matches("[+-]?\\d{1,2}")) {
                    int n = Integer.parseInt(size.strip());
                    int points = size.strip().matches("[+-].*") ? 9 + 2 * n : name.equals("font") ? 5 + 2 * n : n; // as HTML has it, from 1 to 7
                    style.append("font-size:").append(Math.clamp(points, 6, 32)).append("pt;");
                }
                out.append(name.equals("div") ? "<div" : "<span").append(style.isEmpty() ? ">" : " style=\"" + style + "\">");
                open.push(new Open(name, name.equals("div") ? "</div>" : "</span>"));
            }
            default -> {
                String tag = SIMPLE.get(name);
                if (tag == null || (tag.equals("tr") || tag.equals("td") || tag.equals("th")) && open.stream().noneMatch(o -> o.name.equals("table"))) {
                    return false;
                }
                out.append('<').append(tag).append(tag.equals("table") ? " border=\"1\" cellspacing=\"0\" cellpadding=\"3\">" : ">");
                open.push(new Open(name, "</" + tag + ">"));
            }
        }
        return true;
    }

    private static String attribute(String all, String name) {
        Matcher m = ATTRIBUTE.matcher(all == null ? "" : all);
        while (m.find()) {
            if (m.group(1).equalsIgnoreCase(name)) {
                return m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4);
            }
        }
        return null;
    }

    /** [url]address[/url], [url=address]text[/url] and [img]address[/img]. @return where to go on */
    private static int link(String text, Matcher m, String name, StringBuilder out, Deque<Open> open) {
        String value = m.group("value");
        String to = value == null ? "" : value.strip().replaceAll("^\"|\"$", "");
        if (!to.isEmpty() && name.equals("url")) {
            if (LINK.matcher(to).matches()) {
                out.append("<a href=\"").append(plain(to)).append("\">");
                open.push(new Open(name, "</a>"));
            } else if (to.matches("(client|channelid)://.*")) { // of people on another server: only the name
                open.push(new Open(name, ""));
            } else {
                words(m.group(), out, open);
            }
            return m.end();
        }
        int end = text.toLowerCase(Locale.ROOT).indexOf("[/" + name + "]", m.end());
        String inside = end < 0 ? "" : text.substring(m.end(), end).strip();
        if (!LINK.matcher(inside).matches()) {
            words(m.group(), out, open);
            return m.end();
        }
        out.append("<a href=\"").append(plain(inside)).append("\">").append(name.equals("img") ? "Picture: " : "").append(plain(inside)).append("</a>");
        return end + name.length() + 3;
    }

    private static void words(String text, StringBuilder out, Deque<Open> open) {
        boolean code = open.stream().anyMatch(o -> o.end.equals("</pre>"));
        boolean table = !open.isEmpty() && java.util.Set.of("</table>", "</tr>", "</ul>", "</ol>").contains(open.peek().end);
        if (table && text.isBlank()) {
            return;
        }
        boolean linked = code || open.stream().anyMatch(o -> o.end.equals("</a>"));
        Matcher m = LINK.matcher(text);
        int from = 0;
        while (!linked && m.find()) {
            String link = plain(m.group());
            out.append(lines(text.substring(from, m.start()), code)).append("<a href=\"").append(link).append("\">").append(link).append("</a>");
            from = m.end();
        }
        out.append(lines(text.substring(from), code));
    }

    private static String lines(String text, boolean code) {
        return code ? plain(text) : plain(text).replace("\n", "<br />");
    }

    static String plain(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
