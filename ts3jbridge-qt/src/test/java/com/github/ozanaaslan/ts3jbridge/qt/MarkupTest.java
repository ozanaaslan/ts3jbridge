package com.github.ozanaaslan.ts3jbridge.qt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class MarkupTest {

    @Test
    void whatPeopleWrite() {
        assertEquals("<b>Hi</b> &amp; <i>all</i><br />1 &lt; 2", Markup.html("[b]Hi[/b] & <em>all</em>\n1 < 2"));
        assertEquals("<span style=\"color:#ff0000;\">red</span> <span style=\"font-size:14pt;\">big</span>", Markup.html("[color=#ff0000]red[/COLOR] [size=14]big[/size]"));
        assertEquals("<ul><li>one</li><li>two</li></ul>", Markup.html("[list]\n[*]one[*]two[/list]"));
        assertEquals("<ul><li>a</li><li>b</li></ul>", Markup.html("<ul><li>a<li>b</ul>"));
        assertEquals("<a href=\"https://a.example/x?y=1&amp;z\">here</a>", Markup.html("[url=https://a.example/x?y=1&z]here[/url]"));
        assertEquals("<a href=\"https://a.example\">https://a.example</a>", Markup.html("[url]https://a.example[/url]"));
        assertEquals("by <b>Mia</b>!", Markup.html("by [URL=client://2/abc=~Mia][b]Mia[/b][/URL]!"));
        assertEquals("see <a href=\"https://a.example\">https://a.example</a> now", Markup.html("see https://a.example now"));
        assertEquals("<b><i>open</i></b>", Markup.html("[b][i]open"));
        assertEquals("<b><i>x</i></b>y", Markup.html("[b][i]x[/b]y[/i]"));
        assertEquals("[Rules] [1]", Markup.html("[Rules] [1]"));
    }

    @Test
    void nothingBad() {
        for (String s : new String[] {"<script>alert(1)</script>", "<img src=\"https://evil.example/x.png\">", "[url=javascript:alert(1)]x[/url]", "<a href='file:///C:/x'>x</a>",
                "[color=red\" onclick=\"x]a[/color]", "<b onmouseover=\"x\">a</b>", "[url=https://a.example/\"><script>]x[/url]", "<style>*{}</style>", "[img]file:///x[/img]"}) {
            String html = Markup.html(s);
            assertFalse(html.matches("(?s).*<(script|img|style|a href=\"(?!https?://)).*") || html.matches("(?s).*<[^>]*on[a-z]+=.*"), html);
        }
        assertEquals("<a href=\"https://a.example/x.png\">Picture: https://a.example/x.png</a>", Markup.html("[img]https://a.example/x.png[/img]"));
        Markup.html("[b]".repeat(5000));
        Markup.html("<" + "a ".repeat(5000));
    }
}
