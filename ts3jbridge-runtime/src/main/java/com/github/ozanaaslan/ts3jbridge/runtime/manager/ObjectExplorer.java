package com.github.ozanaaslan.ts3jbridge.runtime.manager;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClassInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObject;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.MethodInfo;
import com.github.ozanaaslan.ts3jbridge.api.ui.ObjectNode;
import com.github.ozanaaslan.ts3jbridge.api.ui.PropertyInfo;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Browses the client's live objects ({@link ClientObjects}): the object tree, each object's
 * class, properties with current values, signals and slots. Signals can be watched and slots
 * called, to find what a module can hook into.
 */
final class ObjectExplorer extends JPanel {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT);
    private static final int MAX_LOG_CHARS = 200_000;

    private final ClientObjects objects;
    private final JTextField filter = new JTextField(24);
    private final JTree tree = new JTree(new DefaultMutableTreeNode("Loading…"));
    private final JLabel status = new JLabel(" ");
    private final JEditorPane details = new JEditorPane("text/html", "");
    private final JCheckBox showQtMembers = new JCheckBox("Qt base classes");
    private final JCheckBox watch = new JCheckBox("Watch signals");
    private final JComboBox<MethodInfo> callable = new JComboBox<>();
    private final JTextField callArgs = new JTextField(18);
    private final JTextArea log = new JTextArea();
    private final List<Subscription> watching = new ArrayList<>();
    private ObjectNode root;
    private ClientObject selected;
    private boolean loaded;
    private int generation;

    ObjectExplorer(ClientObjects objects) {
        super(new BorderLayout());
        this.objects = objects;

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        top.add(new JLabel("Find:"));
        filter.setToolTipText("Class name or object name, e.g. ServerViewManager");
        top.add(filter);
        JButton refresh = new JButton("Refresh");
        refresh.addActionListener(e -> reload());
        top.add(refresh);
        JButton highlight = new JButton("Show on screen");
        highlight.setToolTipText("Outline the selected widget for a moment");
        highlight.addActionListener(e -> {
            if (selected != null) {
                selected.highlight();
            }
        });
        top.add(highlight);
        top.add(showQtMembers);
        top.add(status);
        add(top, BorderLayout.NORTH);

        tree.setRootVisible(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.addTreeSelectionListener(e -> select(nodeObject(e.getPath())));

        details.setEditable(false);
        details.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        details.setFont(getFont());

        JPanel callBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        callBar.add(watch);
        callBar.add(new JLabel("Call:"));
        callable.setPrototypeDisplayValue(new MethodInfo("", MethodInfo.Kind.SLOT, "someLongSlotName", "", List.of("QString", "int"), List.of(), "void", "public"));
        callable.setMaximumRowCount(24);
        callBar.add(callable);
        callArgs.setToolTipText("Arguments separated by commas: 42, true, \"text\"");
        callBar.add(callArgs);
        JButton call = new JButton("Call");
        call.addActionListener(e -> callSelected());
        callBar.add(call);
        JButton copy = new JButton("Copy Java");
        copy.setToolTipText("Copy Java code that uses the selected method or signal");
        copy.addActionListener(e -> copySnippet());
        callBar.add(copy);

        JPanel right = new JPanel(new BorderLayout());
        right.add(new JScrollPane(details), BorderLayout.CENTER);
        right.add(callBar, BorderLayout.SOUTH);

        JScrollPane treeScroll = new JScrollPane(tree);
        treeScroll.setPreferredSize(new java.awt.Dimension(380, 300));
        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScroll, right);
        main.setResizeWeight(0.4);
        main.setBorder(null);
        draggable(main);

        log.setEditable(false);
        log.setRows(6);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, getFont().getSize()));
        JSplitPane vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT, main, new JScrollPane(log));
        vertical.setResizeWeight(0.75);
        vertical.setBorder(null);
        draggable(vertical);
        add(vertical, BorderLayout.CENTER);
        setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));

        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                rebuildTree();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                rebuildTree();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                rebuildTree();
            }
        });
        showQtMembers.addActionListener(e -> {
            fillCallable();
            showDetails();
        });
        watch.addActionListener(e -> updateWatch());
    }

    /** Loads the tree the first time the tab is shown. */
    void shown() {
        if (!loaded) {
            loaded = true;
            reload();
        }
    }

    @Override
    public void removeNotify() {
        unwatch();
        super.removeNotify();
    }

    // ---- tree --------------------------------------------------------------

    private void reload() {
        status.setText("Reading the client's objects…");
        long started = System.nanoTime();
        objects.tree().whenComplete((node, error) -> SwingUtilities.invokeLater(() -> {
            if (error != null) {
                status.setText("Not available: " + rootMessage(error));
                return;
            }
            root = node;
            status.setText(count(node) + " objects (" + (System.nanoTime() - started) / 1_000_000 + " ms)");
            rebuildTree();
        }));
    }

    private static int count(ObjectNode n) {
        int c = 1;
        for (ObjectNode child : n.children()) {
            c += count(child);
        }
        return c;
    }

    private void rebuildTree() {
        if (root == null) {
            return;
        }
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        DefaultMutableTreeNode top = build(root, q, q.isEmpty());
        if (top == null) {
            top = new DefaultMutableTreeNode("No object matches \"" + filter.getText().trim() + '"');
        }
        tree.setModel(new DefaultTreeModel(top));
        if (q.isEmpty()) {
            tree.expandRow(0);
        } else {
            for (int i = 0; i < tree.getRowCount() && i < 2000; i++) {
                tree.expandRow(i);
            }
        }
        reselect(top);
    }

    /** The subtree of {@code n} with matching objects and their ancestors; null if nothing matches. */
    private static DefaultMutableTreeNode build(ObjectNode n, String q, boolean all) {
        boolean matches = all || matches(n.object(), q);
        List<DefaultMutableTreeNode> kids = new ArrayList<>();
        for (ObjectNode c : n.children()) {
            DefaultMutableTreeNode k = build(c, q, all);
            if (k != null) {
                kids.add(k);
            }
        }
        if (!matches && kids.isEmpty()) {
            return null;
        }
        DefaultMutableTreeNode node = new DefaultMutableTreeNode(new Item(n));
        kids.forEach(node::add);
        return node;
    }

    private static boolean matches(ClientObject o, String q) {
        if (o.objectName().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        for (String c : o.classHierarchy()) {
            if (c.toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    private void reselect(DefaultMutableTreeNode top) {
        if (selected == null) {
            return;
        }
        Enumeration<?> e = top.depthFirstEnumeration();
        while (e.hasMoreElements()) {
            if (e.nextElement() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Item item
                    && item.node.object().equals(selected)) {
                TreePath path = new TreePath(n.getPath());
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
                return;
            }
        }
    }

    private static ClientObject nodeObject(TreePath path) {
        if (path != null && path.getLastPathComponent() instanceof DefaultMutableTreeNode n && n.getUserObject() instanceof Item item) {
            return item.node.object();
        }
        return null;
    }

    /** Tree label. */
    private record Item(ObjectNode node) {
        @Override
        public String toString() {
            return node.label();
        }
    }

    // ---- details -----------------------------------------------------------

    private void select(ClientObject o) {
        if (o == null || o.equals(selected)) {
            return;
        }
        selected = o;
        unwatch();
        watch.setSelected(false);
        fillCallable();
        showDetails();
    }

    private void fillCallable() {
        callable.removeAllItems();
        ClientObject o = selected;
        if (o == null) {
            return;
        }
        for (MethodInfo m : o.classInfo().methods()) {
            boolean callableKind = m.kind() == MethodInfo.Kind.SLOT || m.kind() == MethodInfo.Kind.METHOD;
            if (callableKind && "public".equals(m.access()) && shown(m.declaringClass())) {
                callable.addItem(m);
            }
        }
        for (MethodInfo m : o.classInfo().signals()) {
            if (shown(m.declaringClass())) {
                callable.addItem(m); // emitting a signal is allowed too; "Copy Java" makes a handler for it
            }
        }
    }

    private void showDetails() {
        ClientObject o = selected;
        if (o == null) {
            details.setText("<html><body>Select an object.</body></html>");
            return;
        }
        int gen = ++generation;
        ClassInfo info = o.classInfo();
        List<PropertyInfo> props = info.properties().stream().filter(p -> p.readable() && shown(p.declaringClass())).toList();
        Map<String, CompletableFuture<Object>> values = new LinkedHashMap<>();
        for (PropertyInfo p : props) {
            values.put(p.name(), o.property(p.name()));
        }
        renderDetails(o, info, props, Map.of());
        CompletableFuture.allOf(values.values().stream().map(f -> f.handle((v, t) -> null)).toArray(CompletableFuture[]::new))
                .whenComplete((v, t) -> SwingUtilities.invokeLater(() -> {
                    if (gen != generation) {
                        return;
                    }
                    Map<String, String> text = new LinkedHashMap<>();
                    values.forEach((name, f) -> text.put(name, f.isCompletedExceptionally() ? "(cannot read)" : shortValue(f.getNow(null))));
                    renderDetails(o, info, props, text);
                }));
    }

    private boolean shown(String declaringClass) {
        return showQtMembers.isSelected() || !isQtClass(declaringClass);
    }

    /** Qt's own classes; the client's classes do not start with Q followed by an upper-case letter. */
    private static boolean isQtClass(String name) {
        return name.length() > 1 && name.charAt(0) == 'Q' && Character.isUpperCase(name.charAt(1));
    }

    private void renderDetails(ClientObject o, ClassInfo info, List<PropertyInfo> props, Map<String, String> values) {
        StringBuilder h = new StringBuilder("<html><body style='margin:6px'>");
        h.append("<b style='font-size:larger'>").append(esc(o.className())).append("</b>");
        if (!o.objectName().isEmpty()) {
            h.append(" &nbsp;\"").append(esc(o.objectName())).append('"');
        }
        h.append("<br>").append(esc(String.join(" → ", info.hierarchy())));
        if (!o.isAlive()) {
            h.append("<br><b>This object no longer exists; press Refresh.</b>");
        }
        section(h, "Signals", info.signals());
        section(h, "Slots", info.slots());
        section(h, "Methods", info.methods().stream().filter(m -> m.kind() == MethodInfo.Kind.METHOD).toList());
        h.append("<h3>Properties</h3>");
        if (props.isEmpty()) {
            h.append("<i>none</i>");
        }
        h.append("<table cellspacing=0 cellpadding=1>");
        for (PropertyInfo p : props) {
            h.append("<tr><td>").append(esc(p.type())).append("&nbsp;</td><td><b>").append(esc(p.name())).append("</b>&nbsp;</td><td>")
                    .append(esc(values.getOrDefault(p.name(), "…"))).append(p.writable() ? "" : " <i>(read-only)</i>").append("</td></tr>");
        }
        h.append("</table>");
        if (!showQtMembers.isSelected()) {
            h.append("<p><i>Members of Qt's own base classes are hidden; tick \"Qt base classes\" to see them.</i></p>");
        }
        h.append("</body></html>");
        details.setText(h.toString());
        details.setCaretPosition(0);
    }

    private void section(StringBuilder h, String title, List<MethodInfo> all) {
        List<MethodInfo> list = all.stream().filter(m -> shown(m.declaringClass())).toList();
        h.append("<h3>").append(title).append("</h3>");
        if (list.isEmpty()) {
            h.append("<i>none</i>");
            return;
        }
        String lastClass = null;
        for (MethodInfo m : list) {
            if (!m.declaringClass().equals(lastClass)) {
                lastClass = m.declaringClass();
                h.append("<div><u>").append(esc(lastClass)).append("</u></div>");
            }
            h.append("<div>&nbsp;&nbsp;");
            if (!"void".equals(m.returnType())) {
                h.append(esc(m.returnType())).append(' ');
            }
            h.append("<b>").append(esc(m.name())).append("</b>(");
            for (int i = 0; i < m.parameterTypes().size(); i++) {
                if (i > 0) {
                    h.append(", ");
                }
                h.append(esc(m.parameterTypes().get(i)));
                String n = i < m.parameterNames().size() ? m.parameterNames().get(i) : "";
                if (!n.isEmpty()) {
                    h.append(' ').append(esc(n));
                }
            }
            h.append(')');
            if (!"public".equals(m.access())) {
                h.append(" <i>").append(m.access()).append("</i>");
            }
            h.append("</div>");
        }
    }

    // ---- watching and calling ---------------------------------------------

    private void updateWatch() {
        unwatch();
        ClientObject o = selected;
        if (!watch.isSelected() || o == null) {
            return;
        }
        int n = 0;
        for (MethodInfo s : o.classInfo().signals()) {
            if (!shown(s.declaringClass())) {
                continue;
            }
            watching.add(o.on(s.signature(), e -> {
                String line = TIME.format(LocalTime.now()) + "  " + e.sender() + "." + e.signal() + "  " + args(e.arguments());
                SwingUtilities.invokeLater(() -> append(line));
            }));
            n++;
        }
        append(TIME.format(LocalTime.now()) + "  watching " + n + " signal(s) of " + o);
    }

    private void unwatch() {
        watching.forEach(Subscription::unsubscribe);
        watching.clear();
    }

    private void callSelected() {
        ClientObject o = selected;
        MethodInfo m = (MethodInfo) callable.getSelectedItem();
        if (o == null || m == null) {
            return;
        }
        Object[] args;
        try {
            args = parseArgs(callArgs.getText());
        } catch (IllegalArgumentException e) {
            append("Arguments: " + e.getMessage());
            return;
        }
        if (args.length != m.parameterTypes().size()) {
            append(m.name() + " takes " + m.parameterTypes().size() + " argument(s), " + args.length + " given");
            return;
        }
        String what = o + "." + m.signature();
        o.invoke(m.signature(), args).whenComplete((result, error) -> SwingUtilities.invokeLater(() -> {
            if (error != null) {
                append(TIME.format(LocalTime.now()) + "  " + what + " failed: " + rootMessage(error));
            } else {
                append(TIME.format(LocalTime.now()) + "  " + what + " -> " + shortValue(result));
                showDetails();
            }
        }));
    }

    private void copySnippet() {
        ClientObject o = selected;
        MethodInfo m = (MethodInfo) callable.getSelectedItem();
        if (o == null) {
            return;
        }
        String cls = o.className();
        String code;
        if (m == null) {
            code = "ui().objects().first(\"" + cls + "\").thenAccept(o -> o.ifPresent(obj -> logger().info(\"{}\", obj)));";
        } else if (m.kind() == MethodInfo.Kind.SIGNAL) {
            code = "ui().objects().onSignal(\"" + cls + "\", \"" + m.signature() + "\", event -> {\n"
                    + "    logger().info(\"" + m.name() + ": {}\", event.arguments());\n});";
        } else {
            code = "ui().objects().first(\"" + cls + "\").thenAccept(o -> o.ifPresent(obj -> obj.invoke(\"" + m.signature() + "\"))));";
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(code), null);
        append("Copied: " + code.replace('\n', ' '));
    }

    /** {@code 42, -1, 3.5, true, "text", text} → typed values. */
    /** A divider you can see and grab: wider, with arrows to collapse a side, content follows while dragging. */
    private static void draggable(JSplitPane split) {
        split.setDividerSize(9);
        split.setOneTouchExpandable(true);
        split.setContinuousLayout(true);
    }

    static Object[] parseArgs(String text) {
        List<Object> out = new ArrayList<>();
        String s = text.trim();
        int i = 0;
        while (i < s.length()) {
            while (i < s.length() && s.charAt(i) == ' ') {
                i++;
            }
            if (i >= s.length()) {
                break;
            }
            String token;
            if (s.charAt(i) == '"') {
                int end = s.indexOf('"', i + 1);
                if (end < 0) {
                    throw new IllegalArgumentException("missing closing quote");
                }
                out.add(s.substring(i + 1, end));
                i = end + 1;
                while (i < s.length() && s.charAt(i) == ' ') {
                    i++;
                }
                if (i < s.length() && s.charAt(i) != ',') {
                    throw new IllegalArgumentException("expected ',' after a quoted value");
                }
                i++;
                continue;
            }
            int end = s.indexOf(',', i);
            token = (end < 0 ? s.substring(i) : s.substring(i, end)).trim();
            i = end < 0 ? s.length() : end + 1;
            out.add(typed(token));
        }
        return out.toArray();
    }

    private static Object typed(String t) {
        if (t.equals("true") || t.equals("false")) {
            return Boolean.parseBoolean(t);
        }
        if (t.equals("null")) {
            return null;
        }
        try {
            long l = Long.parseLong(t);
            return l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE ? (Object) (int) l : (Object) l;
        } catch (NumberFormatException ignored) {
            // not an integer
        }
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException ignored) {
            return t;
        }
    }

    private void append(String line) {
        log.append(line + "\n");
        int excess = log.getDocument().getLength() - MAX_LOG_CHARS;
        if (excess > 0) {
            log.replaceRange("", 0, excess);
        }
        log.setCaretPosition(log.getDocument().getLength());
    }

    private static String args(List<Object> list) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(shortValue(list.get(i)));
        }
        return sb.append(')').toString();
    }

    static String shortValue(Object v) {
        if (v == null) {
            return "null";
        }
        String s = v instanceof String str ? '"' + str + '"' : String.valueOf(v);
        s = s.replace('\n', ' ');
        return s.length() > 160 ? s.substring(0, 157) + "…" : s;
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
