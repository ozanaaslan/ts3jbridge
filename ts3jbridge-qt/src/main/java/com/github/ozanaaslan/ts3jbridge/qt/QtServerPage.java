package com.github.ozanaaslan.ts3jbridge.qt;

import com.github.ozanaaslan.ts3jbridge.api.ui.ServerPage;
import com.github.ozanaaslan.ts3jbridge.api.ui.UiAction;
import com.github.ozanaaslan.ts3jbridge.api.ui.WebPanel;
import io.qt.core.QEvent;
import io.qt.core.QMetaObject;
import io.qt.core.QMimeData;
import io.qt.core.QObject;
import io.qt.core.QPoint;
import io.qt.core.QUrl;
import io.qt.core.Qt;
import io.qt.gui.QColor;
import io.qt.gui.QContextMenuEvent;
import io.qt.gui.QCursor;
import io.qt.gui.QDesktopServices;
import io.qt.gui.QDropEvent;
import io.qt.gui.QFont;
import io.qt.gui.QKeyEvent;
import io.qt.gui.QKeySequence;
import io.qt.gui.QMouseEvent;
import io.qt.gui.QPainter;
import io.qt.gui.QPalette;
import io.qt.gui.QPixmap;
import io.qt.gui.QResizeEvent;
import io.qt.widgets.QAction;
import io.qt.widgets.QApplication;
import io.qt.widgets.QHeaderView;
import io.qt.widgets.QMainWindow;
import io.qt.widgets.QMenu;
import io.qt.widgets.QSplitter;
import io.qt.widgets.QStackedWidget;
import io.qt.widgets.QTabBar;
import io.qt.widgets.QTabWidget;
import io.qt.widgets.QTextBrowser;
import io.qt.widgets.QTextEdit;
import io.qt.widgets.QToolButton;
import io.qt.widgets.QTreeView;
import io.qt.widgets.QTreeWidget;
import io.qt.widgets.QTreeWidgetItem;
import io.qt.widgets.QWidget;
import io.qt.gui.QIcon;
import io.qt.widgets.QVBoxLayout;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link ServerPage}: a page of TeamSpeak's server tabs with a tree and an information area like the client's, and a chat
 * that lies over the client's chat while the page is in front (the client has none then). The object names are those of
 * the client, so its style sheets, also the user's own, count here too.
 */
final class QtServerPage implements ServerPage, QtUiProvider.Element {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Pattern LINK = Pattern.compile("(?:https?|shadow)://[^\\s<>\"]+");
    private static final String STYLE = "p { margin: 0px; } .TextMessage_UserLink { font-weight: bold; } .TextMessage_Welcome { color: #0AA537; } "
            + ".TextMessage_ServerError { color: #C9070A; } .InfoFrame_Title { font-size: x-large; } .InfoFrame_Table td { padding: 0px 4px 0px 1px; } "
            + ".InfoFrame_Table td.Label { font-weight: bold; }";

    private final QtUiProvider provider;
    private final QtUiProvider.Owner owner;
    private volatile BiConsumer<String, String> send;
    private volatile BiConsumer<String, List<Path>> files;
    private volatile Consumer<String> chatFront;
    private volatile Predicate<String> link;
    private volatile Function<String, List<Item>> menu;
    private volatile Consumer<String> activate;
    private volatile BiConsumer<String, String> drag;
    private volatile Consumer<Boolean> muteButton;
    private volatile Runnable close;

    // UI thread
    private QMainWindow main;
    private QTabWidget tabs;
    private QWidget page;       // the client's own, or ours
    private ServerShell shell;  // null for ours
    private List<Runnable> early = new ArrayList<>(); // until there is a page
    private String title = "";
    private boolean news;
    private QMetaObject.Connection gone;
    private QTreeWidget tree;
    private QTextBrowser info;
    private QTabWidget chats;    // the client's
    private QTabWidget chat;     // ours, over it
    private volatile Consumer<String> top;
    private final java.util.Set<String> open = java.util.concurrent.ConcurrentHashMap.newKeySet(); // the same, for every thread
    private final Map<String, QTextBrowser> logs = new LinkedHashMap<>(); // the tabs of our chat
    private QStackedWidget chatPages;
    private WebCover cover;
    private String chatStyle = "";
    private QTextEdit input;
    private Watcher watcher;
    private ClientIcons icons;
    private QMenu opened;
    private QToolButton microphone;
    private QToolButton speakers;
    private QMetaObject.Connection changes;
    private QMetaObject.Connection leaves;
    private final ServerMenus menus = new ServerMenus();
    private final Map<List<Path>, QPixmap> sides = new java.util.HashMap<>();
    private final List<QTreeWidgetItem> items = new ArrayList<>();
    private List<Row> rows = List.of();
    private String shownInfo = "";
    private Path banner;
    private int bannerWidth;
    private String bannerLink = "";
    private boolean microphoneMuted;
    private boolean speakersMuted;
    private volatile boolean shown; // in front
    private boolean disposed;
    private QPoint pressed;      // here the mouse went down on a row
    private String dragged = ""; // its ID
    private boolean dragging;

    QtServerPage(QtUiProvider provider, QtUiProvider.Owner owner, String title) {
        this.provider = provider;
        this.owner = owner;
        provider.submit(owner, m -> {
            owner.elements.add(this);
            long connection = provider.openServerTab();
            open(m, title, connection, connection == 0 ? 0 : 40);
        });
    }

    /** The client may need a moment for its tab. */
    private void open(QMainWindow m, String title, long connection, int tries) {
        ServerShell found = null;
        try {
            found = connection == 0 ? null : ServerShell.find(m, connection);
        } catch (RuntimeException e) {
            owner.logger.warn("The client's own tab cannot be used: {}", e.toString());
            tries = 0;
        }
        if (found == null && tries > 0) {
            int left = tries - 1;
            QtThread.later(50, m, () -> open(m, title, connection, left));
            return;
        }
        if (disposed || owner.removed) { // in the meantime
            if (found != null) {
                found.leave(true);
            }
            return;
        }
        shell = found;
        try {
            create(m, title);
        } catch (RuntimeException e) {
            early = null;
            if (found != null) {
                found.leave(true);
            }
            throw e;
        }
        List<Runnable> all = early;
        early = null;
        all.forEach(Runnable::run);
    }

    private void onUi(Runnable action) {
        provider.submit(owner, m -> {
            if (!disposed && early != null) {
                early.add(action);
            } else if (!disposed && QtUiProvider.alive(page)) {
                action.run();
            }
        });
    }

    private void create(QMainWindow m, String title) {
        main = m;
        tabs = Sections.serverViewManager(m);
        chats = m.findChild(QTabWidget.class, "ChatTabWidget");
        input = m.findChild(QTextEdit.class, "ChatLineEdit");
        if (tabs == null || chats == null || input == null) {
            throw new IllegalStateException("The server tabs were not found in this client");
        }
        icons = new ClientIcons(m.devicePixelRatioF());
        tree = new QTreeWidget();
        tree.setObjectName("ServerTreeView");
        tree.setHeaderHidden(true);
        tree.setColumnCount(2); // the second one for the icons at the end
        tree.header().setStretchLastSection(false);
        tree.header().setMinimumSectionSize(1);
        tree.header().setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch);
        tree.header().setSectionResizeMode(1, QHeaderView.ResizeMode.ResizeToContents);
        tree.setRootIsDecorated(false);
        tree.setExpandsOnDoubleClick(false);
        tree.setContextMenuPolicy(Qt.ContextMenuPolicy.CustomContextMenu);
        info = new QTextBrowser() {
            private int wide;

            @Override
            public Object loadResource(int type, QUrl name) {
                QIcon icon = "tsicon".equals(name.scheme()) ? icons.named(name.path()) : "tsrow".equals(name.scheme()) ? icons.get(Icon.valueOf(name.path())) : null;
                return icon == null ? super.loadResource(type, name) : icon.pixmap(16, 16);
            }

            @Override
            protected void resizeEvent(QResizeEvent e) {
                super.resizeEvent(e);
                if (width() != wide && banner != null) {
                    wide = width();
                    showInfo();
                }
            }
        };
        info.anchorClicked.connect(Slots.<QUrl>accept(this::open));
        info.setObjectName("InfoFrame");
        info.setOpenLinks(false);
        boolean treeFirst = true;
        String style = STYLE;
        List<QWidget> views = shell != null ? List.of(shell.view) : Sections.serverViews(m);
        if (!views.isEmpty()) { // the same places, sizes and fonts
            QWidget theirs = views.get(0).findChild(QTreeView.class, "ServerTreeView");
            if (theirs != null) {
                tree.setFont(theirs.font());
                treeFirst = views.get(0).findChild(QTextEdit.class, "InfoFrame") instanceof QTextEdit other
                        && theirs.mapTo(views.get(0), new QPoint(0, 0)).x() <= other.mapTo(views.get(0), new QPoint(0, 0)).x();
            }
            if (views.get(0).findChild(QTextEdit.class, "InfoFrame") instanceof QTextEdit other && !other.document().defaultStyleSheet().isEmpty()) {
                style = other.document().defaultStyleSheet();
                info.setFont(other.font());
            }
        }
        if (shell != null) {
            shell.fill(tree, info);
            page = shell.view;
        } else {
            QWidget side = new QWidget(); // with a layout, as in the client: the widgets go into it
            QVBoxLayout sideLayout = new QVBoxLayout(side);
            sideLayout.setContentsMargins(0, 0, 0, 0);
            sideLayout.setSpacing(2);
            sideLayout.addWidget(info);
            QSplitter own = new QSplitter(Qt.Orientation.Horizontal, tabs);
            own.setProperty(Sections.OWN, true);
            own.addWidget(treeFirst ? tree : side);
            own.addWidget(treeFirst ? side : tree);
            own.setSizes(views.isEmpty() || !(views.get(0) instanceof QSplitter other) || other.sizes().size() != 2 ? List.of(500, 500) : other.sizes());
            page = own;
        }
        info.document().setDefaultStyleSheet(style);

        chat = new QTabWidget(chats.parentWidget());
        chat.setTabPosition(chats.tabPosition());
        chat.setDocumentMode(chats.documentMode());
        chat.hide();
        chat.setAutoFillBackground(true); // the client's tabs are below
        chat.setAcceptDrops(true);
        chat.setTabsClosable(true);
        chatPages = chat.findChild(QStackedWidget.class, "qt_tabwidget_stackedwidget");
        chatStyle = style;
        chat("", Icon.SERVER, "");
        chat.tabCloseRequested.connect(Slots.<Integer>accept(i -> closeChat(chatId(i))));
        chat.currentChanged.connect(Slots.<Integer>accept(i -> chatFront()));

        watcher = new Watcher();
        chats.installEventFilter(watcher);
        chat.installEventFilter(watcher);
        chatPages.installEventFilter(watcher);
        input.installEventFilter(watcher);
        tabs.tabBar().installEventFilter(watcher);
        tree.viewport().installEventFilter(watcher);
        tree.customContextMenuRequested.connect(Slots.<QPoint>accept(at -> {
            QTreeWidgetItem item = tree.itemAt(at);
            int row = item == null ? -1 : items.indexOf(item);
            menu(row < 0 ? "" : rows.get(row).id(), tree.viewport().mapToGlobal(at));
        }));
        tree.doubleClicked.connect(Slots.<io.qt.core.QModelIndex>accept(index -> {
            int row = selected();
            Consumer<String> to = activate;
            if (row >= 0 && to != null) {
                String id = rows.get(row).id();
                QtUiProvider.call(owner, () -> to.accept(id));
            }
        }));
        tree.itemSelectionChanged.connect(Slots.run(this::showInfo));
        QStackedWidget stack = tabs.findChild(QStackedWidget.class, "qt_tabwidget_stackedwidget");
        leaves = stack == null ? null : stack.currentChanged.connect(Slots.<Integer>accept(i -> { // comes before the client's turn
            if (!inFront()) {
                menus.on();
            }
        }));
        changes = tabs.currentChanged.connect(Slots.<Integer>accept(i -> front()));
        gone = stack == null || shell == null ? null : stack.widgetRemoved.connect(Slots.<Integer>accept(i -> QtThread.later(0, tabs, this::closed)));
        if (shell == null) {
            tabs.addTab(page, icons.get(Icon.SERVER), "");
        }
        tabs.tabBar().show(); // TeamSpeak hides it while there is only one server
        write(title);
        if (shell != null) {
            keep();
            front(); // the client has already opened it
        }
    }

    // ---- the tab

    /** The client closed its tab, with the X for example. */
    private void closed() {
        if (disposed || QtUiProvider.alive(page) && tabs.indexOf(page) >= 0) {
            return;
        }
        QObject.disconnect(gone);
        front();
        Runnable to = close;
        if (to != null) {
            QtUiProvider.call(owner, to);
        }
    }

    /** The client changes how its tab looks when its connection fails, and when the user goes to another tab. */
    private void keep() {
        int i = disposed || !QtUiProvider.alive(page) || !QtUiProvider.alive(tabs) ? -1 : tabs.indexOf(page);
        if (i < 0) {
            return;
        }
        if (!tabs.tabText(i).equals(title)) {
            tabs.setTabText(i, title);
        }
        if (tabs.tabIcon(i).cacheKey() != icons.get(Icon.SERVER).cacheKey()) {
            tabs.setTabIcon(i, icons.get(Icon.SERVER));
        }
        QColor wanted = news ? tabs.palette().color(QPalette.ColorRole.Highlight) : new QColor();
        QColor now = tabs.tabBar().tabTextColor(i);
        if (now.isValid() != wanted.isValid() || wanted.isValid() && !now.name().equals(wanted.name())) {
            tabs.tabBar().setTabTextColor(i, wanted);
        }
        QtThread.later(500, page, this::keep);
    }

    private boolean inFront() {
        return !disposed && QtUiProvider.alive(tabs) && QtUiProvider.alive(page) && tabs.currentWidget() == page;
    }

    @Override
    public boolean isInFront() {
        return shown && !disposed;
    }

    private void front() {
        if (disposed || !QtUiProvider.alive(chat) || !QtUiProvider.alive(chats)) {
            return;
        }
        boolean mine = inFront();
        shown = mine;
        if (mine) {
            chat.setGeometry(chats.geometry());
            chat.raise();
            news = false;
            tabs.tabBar().setTabTextColor(tabs.indexOf(page), new QColor()); // the usual one
        }
        chat.setVisible(mine);
        if (mine) {
            chat.tabBar().setTabTextColor(chat.currentIndex(), new QColor());
        }
        buttons(mine);
        if (mine) {
            menus.off(main);
        } else {
            menus.on();
        }
        QtThread.later(100, tabs, () -> { // TeamSpeak makes new buttons in the meantime
            if (disposed) {
                return;
            }
            buttons(inFront());
            if (inFront()) {
                menus.off(main);
            }
        });
    }

    private void write(String name) {
        String text = name.replace("&", "&&");
        title = text;
        tabs.setTabText(tabs.indexOf(page), text);
        chat.setTabText(0, text);
    }

    @Override
    public ServerPage show() {
        onUi(() -> {
            tabs.setCurrentWidget(page);
            front();
        });
        return this;
    }

    @Override
    public ServerPage setTitle(String title) {
        onUi(() -> write(title));
        return this;
    }

    // ---- the tree and what is beside it

    @Override
    public ServerPage setRows(List<Row> value) {
        List<Row> wanted = List.copyOf(value);
        onUi(() -> {
            boolean same = wanted.size() == rows.size();
            for (int i = 0; same && i < wanted.size(); i++) {
                same = wanted.get(i).id().equals(rows.get(i).id()) && wanted.get(i).depth() == rows.get(i).depth();
            }
            List<Row> before = rows;
            if (same) {
                rows = wanted;
                for (int i = 0; i < wanted.size(); i++) {
                    if (!wanted.get(i).equals(before.get(i))) {
                        write(items.get(i), wanted.get(i), before.get(i));
                    }
                }
            } else {
                String selected = selected() < 0 ? "" : rows.get(selected()).id();
                Set<String> closed = new HashSet<>();
                for (int i = 0; i < items.size(); i++) {
                    if (items.get(i).childCount() > 0 && !items.get(i).isExpanded()) {
                        closed.add(rows.get(i).id());
                    }
                }
                rows = List.of();
                items.clear();
                tree.clear();
                rows = wanted;
                List<QTreeWidgetItem> path = new ArrayList<>();
                for (Row r : wanted) {
                    int depth = Math.max(0, Math.min(r.depth(), path.size()));
                    QTreeWidgetItem item = new QTreeWidgetItem();
                    if (depth == 0) {
                        tree.addTopLevelItem(item);
                    } else {
                        path.get(depth - 1).addChild(item);
                    }
                    path.subList(depth, path.size()).clear();
                    path.add(item);
                    items.add(item);
                    write(item, r, null);
                }
                tree.expandAll();
                for (int i = 0; i < wanted.size(); i++) {
                    if (closed.contains(wanted.get(i).id())) {
                        items.get(i).setExpanded(false);
                    }
                    if (wanted.get(i).id().equals(selected) || selected.isEmpty() && i == 0) {
                        tree.setCurrentItem(items.get(i));
                    }
                }
            }
            showInfo();
        });
        return this;
    }

    private void write(QTreeWidgetItem item, Row row, Row before) {
        if (before != null && before.icon() != row.icon()) {
            item.setFirstColumnSpanned(false);
            item.setTextAlignment(0, Qt.AlignmentFlag.AlignLeft.value() | Qt.AlignmentFlag.AlignVCenter.value());
        }
        if (row.icon() == Icon.SPACER) {
            spacer(item, row);
        } else if (before == null || !before.text().equals(row.text()) || before.icon() == Icon.SPACER) {
            item.setText(0, row.text());
        }
        if (before == null ? !row.icons().isEmpty() : !before.icons().equals(row.icons())) {
            item.setData(1, Qt.ItemDataRole.DecorationRole, row.icons().isEmpty() ? null : side(row.icons()));
        }
        if (before == null || before.icon() != row.icon()) {
            item.setIcon(0, icons.get(row.icon()));
        }
        if (before == null ? row.bold() : before.bold() != row.bold()) {
            QFont font = new QFont(tree.font());
            font.setBold(row.bold());
            item.setFont(0, font);
        }
    }

    private static final java.util.regex.Pattern SPACER = java.util.regex.Pattern.compile("\\[([*lcr]?)spacer[^\\]]*\\](.*)");
    private static final java.util.Set<String> LINES = java.util.Set.of("___", "---", "...", "-.-", "-..");

    /** Over the whole width; some are repeated until it is full. */
    private void spacer(QTreeWidgetItem item, Row row) {
        java.util.regex.Matcher m = SPACER.matcher(row.text());
        String kind = m.matches() ? m.group(1) : "";
        String text = m.matches() ? m.group(2) : row.text();
        if (!text.isEmpty() && (kind.equals("*") || LINES.contains(text))) {
            int wide = tree.viewport().width() - tree.indentation() * row.depth() - 10;
            int one = new io.qt.gui.QFontMetrics(tree.font()).horizontalAdvance(text.repeat(10));
            text = text.repeat(Math.clamp(wide * 10L / Math.max(1, one), 1, 1000));
        }
        item.setFirstColumnSpanned(true);
        item.setTextAlignment(0, (kind.equals("c") ? Qt.AlignmentFlag.AlignHCenter : kind.equals("r") ? Qt.AlignmentFlag.AlignRight : Qt.AlignmentFlag.AlignLeft).value() | Qt.AlignmentFlag.AlignVCenter.value());
        if (!text.equals(item.text(0))) {
            item.setText(0, text);
        }
    }

    private void spacers() {
        for (int i = 0; i < rows.size() && i < items.size(); i++) {
            if (rows.get(i).icon() == Icon.SPACER) {
                spacer(items.get(i), rows.get(i));
            }
        }
    }

    /** Side by side, each as high as TeamSpeak's icons. */
    private QPixmap side(List<Path> files) {
        return sides.computeIfAbsent(files, all -> {
            double scale = main.devicePixelRatioF();
            int size = (int) Math.round(16 * scale);
            QPixmap p = new QPixmap(all.size() * (size + 2), size);
            p.fill(new QColor(0, 0, 0, 0));
            QPainter g = new QPainter(p);
            for (int i = 0; i < all.size(); i++) {
                QPixmap one = new QPixmap(all.get(i).toString());
                if (!one.isNull()) {
                    QPixmap small = one.scaled(size, size, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation);
                    g.drawPixmap(i * (size + 2) + (size - small.width()) / 2, (size - small.height()) / 2, small);
                }
            }
            g.end();
            p.setDevicePixelRatio(scale);
            return p;
        });
    }

    private int selected() {
        QTreeWidgetItem item = tree.currentItem();
        return item == null ? -1 : items.indexOf(item);
    }

    @Override
    public ServerPage setBanner(Path picture, String link) {
        onUi(() -> {
            if (!java.util.Objects.equals(banner, picture)) {
                banner = picture;
                bannerWidth = picture == null ? 0 : new QPixmap(picture.toString()).width();
            }
            bannerLink = link;
            showInfo();
        });
        return this;
    }

    private void showInfo() {
        int i = selected();
        StringBuilder html = new StringBuilder();
        if (banner != null) {
            int wide = Math.max(50, Math.min(bannerWidth, info.width() - 30)); // 30: with a scroll bar
            String img = "<img src=\"" + plain(banner.toUri().toString()) + "\" width=\"" + wide + "\" />";
            html.append("<p align=\"center\">").append(bannerLink.isEmpty() ? img : "<a href=\"" + plain(bannerLink) + "\">" + img + "</a>").append("</p>");
        }
        if (i >= 0 && i < rows.size()) {
            Row r = rows.get(i);
            boolean channel = r.icon().name().startsWith("CHANNEL") || r.icon() == Icon.SPACER;
            html.append("<div class=\"InfoFrame_Title\">").append(channel && !r.icons().isEmpty() ? picture(r.icons().get(0)) + "&nbsp;" : channel && r.icon() != Icon.SPACER ? "<img src=\"tsrow:" + r.icon() + "\" />&nbsp;" : "")
                    .append("<span class=\"TextMessage_").append(channel ? "Channel" : r.icon() == Icon.SERVER ? "Server" : "User").append("Link\">").append(plain(r.text()))
                    .append("</span></div><hr /><table class=\"InfoFrame_Table\">");
            r.info().forEach(d -> html.append(d == Detail.GAP ? "</table><br /><table class=\"InfoFrame_Table\">" : detail(d)));
            html.append("</table>");
            if (r.picture() != null) {
                html.append("<p><img src=\"").append(plain(r.picture().toUri().toString())).append("\" /></p>");
            }
            if (!r.description().isEmpty()) {
                html.append("<br /><table class=\"InfoFrame_Table\" width=\"100%\"><tr><td class=\"Label\">Description:</td></tr><tr><td><br />")
                        .append(Markup.html(r.description())).append("</td></tr></table>");
            }
        }
        if (!html.toString().equals(shownInfo)) {
            shownInfo = html.toString();
            info.setHtml(shownInfo);
        }
    }

    private static String picture(Path file) {
        return "<img src=\"" + plain(file.toUri().toString()) + "\" width=\"16\" height=\"16\" />";
    }

    private String detail(Detail d) {
        if (d.lines().isEmpty()) {
            return "<tr><td class=\"Label\">" + plain(d.name()) + ":</td><td" + switch (d.mark()) {
                case HIGHLIGHT -> " class=\"Highlight\"";
                case IMPORTANT -> " class=\"Important\"";
                case NORMAL -> "";
            } + ">" + plain(d.value()) + "</td></tr>";
        }
        StringBuilder all = new StringBuilder(d.name().isEmpty() ? "" : "<tr><td class=\"Label Space-Top\" colspan=\"2\">" + plain(d.name()) + ":</td></tr>");
        for (Line l : d.lines()) {
            String icon = l.picture() != null ? picture(l.picture()) : icons.named(l.icon()) != null ? "<img src=\"tsicon:" + l.icon() + "\" />" : "";
            all.append("<tr><td colspan=\"2\">").append(icon.isEmpty() ? "" : icon + "&nbsp;&nbsp;").append(plain(l.text())).append("</td></tr>");
        }
        return all.toString();
    }

    @Override
    public ServerPage onMenu(Function<String, List<Item>> entries) {
        menu = entries;
        return this;
    }

    private void menu(String id, QPoint at) {
        Function<String, List<Item>> from = menu;
        List<Item> entries = new ArrayList<>();
        if (from != null) {
            QtUiProvider.call(owner, () -> entries.addAll(from.apply(id)));
        }
        if (id.equals(TAB)) {
            entries.add(Item.LINE);
            entries.add(Item.of("Close\tCtrl+W", () -> {
                Runnable to = close;
                if (to != null) {
                    to.run();
                }
            }).icon("close_button"));
            entries.add(Item.of("Close All Tabs but This", () -> onUi(this::closeOthers)).icon("close_button"));
        }
        if (opened != null && QtUiProvider.alive(opened)) {
            opened.dispose();
        }
        opened = null;
        if (!entries.isEmpty()) {
            opened = new QMenu(main);
            fill(opened, entries);
            Row row = rows.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
            if (row != null && row.depth() > 0 && !row.bold() && row.icon() != Icon.SPACER) { // what a double click does
                opened.setDefaultAction(opened.actions().get(0));
            }
            if (row != null && (row.icon() == Icon.SERVER || row.icon() == Icon.SPACER || row.icon().name().startsWith("CHANNEL"))) { // as in TeamSpeak's menu for channels
                opened.addSeparator();
                icon(opened.addAction("Expand All"), "channel_expand_all").triggered.connect(Slots.run(tree::expandAll));
                icon(opened.addAction("Collapse All"), "channel_collapse_all").triggered.connect(Slots.run(this::collapse));
            }
            opened.popup(at);
        }
    }

    private QAction icon(QAction action, String name) {
        QIcon icon = icons.named(name);
        if (icon != null) {
            action.setIcon(icon);
        }
        return action;
    }

    /** All but the server itself. */
    private void collapse() {
        for (int i = 0; i < items.size() && i < rows.size(); i++) {
            if (rows.get(i).depth() > 0) {
                items.get(i).setExpanded(false);
            }
        }
    }

    /** As if the user clicked every other X: the client asks for servers that are still connected. */
    private void closeOthers() {
        List<QWidget> all = new ArrayList<>();
        for (int i = 0; i < tabs.count(); i++) {
            if (tabs.widget(i) != page) {
                all.add(tabs.widget(i));
            }
        }
        all.forEach(view -> ServerShell.close(tabs, view));
    }

    private void fill(QMenu into, List<Item> entries) {
        boolean line = false;
        for (Item e : entries) {
            if (e == Item.LINE) {
                line = !into.isEmpty(); // none at the beginning, at the end, or two
                continue;
            }
            if (line) {
                into.addSeparator();
                line = false;
            }
            String text = e.text().replace("&", "&&");
            if (!e.more().isEmpty()) {
                QMenu below = into.addMenu(text);
                icon(below.menuAction(), e.icon());
                fill(below, e.more());
                continue;
            }
            QAction action = icon(into.addAction(text), e.icon());
            if (e.checked()) {
                action.setCheckable(true);
                action.setChecked(true);
            }
            action.triggered.connect(Slots.<Boolean>accept(on -> QtUiProvider.call(owner, e.action())));
        }
    }

    // ---- the chat

    private static String plain(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String linked(String text) {
        StringBuilder out = new StringBuilder();
        Matcher m = LINK.matcher(text);
        int from = 0;
        while (m.find()) {
            String link = plain(m.group());
            out.append(plain(text.substring(from, m.start()))).append("<a href=\"").append(link).append("\">").append(link).append("</a>");
            from = m.end();
        }
        return out.append(plain(text.substring(from))).toString().replace("\n", "<br />");
    }

    /** UI thread. */
    private void chat(String id, Icon icon, String title) {
        QTextBrowser log = logs.get(id);
        if (log != null) {
            chat.setTabText(chat.indexOf(log), title.replace("&", "&&"));
            return;
        }
        log = new QTextBrowser();
        log.setObjectName("ChatTab");
        log.setOpenLinks(false);
        log.setAcceptDrops(false); // our tabs take them
        log.viewport().setAcceptDrops(false);
        log.document().setDefaultStyleSheet(chatStyle);
        log.document().setMaximumBlockCount(3000);
        log.anchorClicked.connect(Slots.<QUrl>accept(this::open));
        QTextBrowser made = log;
        log.verticalScrollBar().valueChanged.connect(Slots.<Integer>accept(v -> {
            Consumer<String> to = top;
            if (to != null && v <= 0 && made.isVisible() && made.verticalScrollBar().maximum() > 0) {
                QtUiProvider.call(owner, () -> to.accept(id));
            }
        }));
        logs.put(id, log);
        int i = chat.addTab(log, icons.get(icon), title.replace("&", "&&"));
        if (icon == Icon.SERVER || icon == Icon.CHANNEL) {
            chat.tabBar().setTabButton(i, QTabBar.ButtonPosition.RightSide, null);
            chat.tabBar().setTabButton(i, QTabBar.ButtonPosition.LeftSide, null); // there on a Mac
        }
    }

    private String chatId(int tab) {
        QWidget w = chat.widget(tab);
        return logs.entrySet().stream().filter(e -> e.getValue() == w).map(Map.Entry::getKey).findFirst().orElse("");
    }

    private void chatFront() {
        if (disposed || !QtUiProvider.alive(chat)) {
            return;
        }
        chat.tabBar().setTabTextColor(chat.currentIndex(), new QColor());
        if (cover != null) {
            cover.raise();
        }
        Consumer<String> to = chatFront;
        String id = chatId(chat.currentIndex());
        if (to != null) {
            QtUiProvider.call(owner, () -> to.accept(id));
        }
    }

    private void open(QUrl url) {
        Predicate<String> first = link;
        boolean[] done = new boolean[1];
        if (first != null) {
            QtUiProvider.call(owner, () -> done[0] = first.test(url.toString()));
        }
        if (!done[0] && (url.scheme().equals("http") || url.scheme().equals("https"))) {
            QDesktopServices.openUrl(url);
        }
    }

    @Override
    public ServerPage openChat(String id, Icon icon, String title, boolean front) {
        open.add(id);
        onUi(() -> {
            chat(id, icon, title);
            if (front) {
                chat.setCurrentWidget(logs.get(id));
            }
        });
        return this;
    }

    @Override
    public boolean hasChat(String id) {
        return open.contains(id);
    }

    @Override
    public ServerPage closeChat(String id) {
        open.remove(id);
        onUi(() -> {
            QTextBrowser log = id.isEmpty() ? null : logs.remove(id);
            if (log != null) {
                chat.removeTab(chat.indexOf(log));
                log.disposeLater();
            }
        });
        return this;
    }

    @Override
    public ServerPage onChat(Consumer<String> handler) {
        chatFront = handler;
        return this;
    }

    @Override
    public ServerPage onLink(Predicate<String> handler) {
        link = handler;
        return this;
    }

    @Override
    public ServerPage onFiles(BiConsumer<String, List<Path>> handler) {
        files = handler;
        return this;
    }

    private boolean take(QMimeData data) {
        BiConsumer<String, List<Path>> to = files;
        List<Path> list = to == null ? List.of() : WebCover.files(data, owner.logger);
        if (!list.isEmpty()) {
            String id = chatId(chat.currentIndex());
            QtUiProvider.call(owner, () -> to.accept(id, list));
        }
        return !list.isEmpty();
    }

    @Override
    public WebPanel cover(Path file) {
        if (!provider.isAvailable() || !provider.hasBrowser()) {
            throw new UnsupportedOperationException("There is no browser");
        }
        WebCover p = new WebCover(this::onUi);
        onUi(() -> {
            if (cover != null) {
                cover.end();
            }
            cover = p;
            p.start(chat, chatPages, file, what -> QtUiProvider.call(owner, what), owner.logger, this::take);
        });
        return p;
    }

    @Override
    public UiAction button(String text, String toolTip, Runnable onClick) {
        CornerButton b = new CornerButton(this::onUi);
        onUi(() -> b.start(chat, text, toolTip, () -> QtUiProvider.call(owner, onClick)));
        return b;
    }

    private void line(String id, String kind, String html) {
        String text = "<p class=\"" + kind + "\"><span class=\"TextMessage_Time\">&lt;" + LocalTime.now().format(TIME) + "&gt;</span> " + html + "</p>";
        onUi(() -> logs.getOrDefault(id, logs.get("")).append(text));
    }

    @Override
    public ServerPage event(Tone tone, String text) {
        String kind = switch (tone) {
            case NORMAL -> "TextMessage_Connected";
            case GOOD -> "TextMessage_Welcome";
            case BAD -> "TextMessage_ServerError";
        };
        String html = "<span class=\"" + kind + "\">" + linked(text) + "</span>";
        line("", kind, html);
        if (tone == Tone.BAD) {
            onUi(() -> {
                String front = chatId(chat.currentIndex());
                if (!front.isEmpty()) {
                    line(front, kind, html);
                }
            });
        }
        return this;
    }

    @Override
    public ServerPage earlier(String id, List<Earlier> messages) {
        StringBuilder all = new StringBuilder();
        java.time.LocalDate today = java.time.LocalDate.now();
        for (Earlier m : messages) {
            java.time.LocalDateTime at = java.time.Instant.ofEpochMilli(m.time()).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();
            all.append("<p class=\"TextMessage_Message\"><span class=\"TextMessage_Time\">&lt;").append(at.toLocalDate().equals(today) ? "" : at.toLocalDate() + " ").append(at.format(TIME))
                    .append("&gt;</span> <span class=\"TextMessage_UserLink\">&quot;").append(plain(m.name())).append("&quot;</span>: ").append(linked(m.text())).append("</p>");
        }
        if (all.isEmpty()) {
            return this;
        }
        onUi(() -> {
            QTextBrowser log = logs.get(id);
            if (log == null) {
                return;
            }
            log.document().setMaximumBlockCount(0); // the top comes from the server again, so nothing may be missing in between
            if (log.document().isEmpty()) {
                log.append(all.toString());
                log.verticalScrollBar().setValue(log.verticalScrollBar().maximum());
                return;
            }
            int below = log.verticalScrollBar().maximum() - log.verticalScrollBar().value();
            io.qt.gui.QTextCursor c = new io.qt.gui.QTextCursor(log.document());
            c.beginEditBlock();
            c.insertBlock();
            c.setPosition(0);
            c.insertHtml(all.toString());
            c.endEditBlock();
            log.verticalScrollBar().setValue(log.verticalScrollBar().maximum() - below);
        });
        return this;
    }

    @Override
    public ServerPage onTop(Consumer<String> handler) {
        top = handler;
        return this;
    }

    @Override
    public ServerPage clear(String id) {
        onUi(() -> {
            if (logs.get(id) != null) {
                logs.get(id).clear();
            }
        });
        return this;
    }

    @Override
    public ServerPage message(String id, String name, boolean own, String text) {
        line(id, "TextMessage_Message", "<span class=\"TextMessage_UserLink\">&quot;" + plain(name) + "&quot;</span>: " + linked(text));
        if (!own) {
            onUi(() -> {
                QApplication.alert(main);
                if (!inFront()) {
                    news = true;
                    tabs.tabBar().setTabTextColor(tabs.indexOf(page), tabs.palette().color(QPalette.ColorRole.Highlight));
                }
                QTextBrowser log = logs.getOrDefault(id, logs.get(""));
                if (chat.currentWidget() != log) {
                    chat.tabBar().setTabTextColor(chat.indexOf(log), chat.palette().color(QPalette.ColorRole.Highlight));
                }
            });
        }
        return this;
    }

    @Override
    public ServerPage picture(String id, Path picture, String to) {
        onUi(() -> logs.getOrDefault(id, logs.get("")).append("<p><a href=\"" + plain(to) + "\"><img src=\"" + plain(picture.toUri().toString()) + "\" /></a></p>"));
        return this;
    }

    @Override
    public ServerPage onSend(BiConsumer<String, String> handler) {
        send = handler;
        return this;
    }

    @Override
    public ServerPage onActivate(Consumer<String> handler) {
        activate = handler;
        return this;
    }

    @Override
    public ServerPage onDrag(BiConsumer<String, String> handler) {
        drag = handler;
        return this;
    }

    // ---- the toolbar

    @Override
    public ServerPage onMuteButton(Consumer<Boolean> handler) {
        muteButton = handler;
        return this;
    }

    @Override
    public ServerPage setMuted(boolean mic, boolean speaker) {
        onUi(() -> {
            microphoneMuted = mic;
            speakersMuted = speaker;
            buttons(inFront());
        });
        return this;
    }

    @Override
    public ServerPage onClose(Runnable handler) {
        close = handler;
        return this;
    }

    /** The two buttons are ours or TeamSpeak's. Only how they look changes: the client's actions are not touched. */
    private void buttons(boolean mine) {
        var bar = Sections.toolBar(main);
        QToolButton mic = bar == null || !mine ? null : ButtonMenu.microphone(bar);
        QToolButton speaker = bar == null || !mine ? null : ButtonMenu.speaker(bar);
        microphone = take(microphone, mic, microphoneMuted);
        speakers = take(speakers, speaker, speakersMuted);
    }

    private QToolButton take(QToolButton old, QToolButton now, boolean muted) {
        if (old != null && old != now && QtUiProvider.alive(old)) {
            old.removeEventFilter(watcher);
            old.setDown(false);
            QAction usual = old.defaultAction();
            old.setCheckable(usual != null && usual.isCheckable());
            old.setChecked(usual != null && usual.isChecked());
        }
        if (now != null) {
            if (old != now) {
                now.installEventFilter(watcher);
            }
            now.setCheckable(true);
            now.setChecked(muted);
        }
        return now;
    }

    private final class Watcher extends QObject {
        @Override
        public boolean eventFilter(QObject watched, QEvent event) {
            if (disposed || owner.removed || event == null || !QtUiProvider.alive(page)) {
                return false;
            }
            try {
                if (watched == input) {
                    return event.type() == QEvent.Type.KeyPress && event instanceof QKeyEvent key && inFront() && key(key);
                }
                if (watched == chatPages) {
                    if (cover != null && (event.type() == QEvent.Type.Resize || event.type() == QEvent.Type.Move || event.type() == QEvent.Type.Show)) {
                        cover.fit();
                    }
                    return false;
                }
                if (watched == chat) {
                    if (!(event instanceof QDropEvent drop) || files == null) { // entering and moving are of this kind too
                        return false;
                    }
                    boolean good = event.type() == QEvent.Type.Drop ? take(drop.mimeData()) : drop.mimeData().hasUrls();
                    if (good) {
                        drop.acceptProposedAction();
                    }
                    return true;
                }
                if (watched == chats) {
                    if (inFront() && (event.type() == QEvent.Type.Resize || event.type() == QEvent.Type.Move || event.type() == QEvent.Type.Show)) {
                        chat.setGeometry(chats.geometry());
                        chat.raise();
                    }
                    return false;
                }
                if (watched == microphone || watched == speakers) {
                    return event instanceof QMouseEvent mouse && button((QToolButton) watched, mouse);
                }
                if (watched == tree.viewport() && event.type() == QEvent.Type.Resize) {
                    spacers();
                    return false;
                }
                return watched == tree.viewport() ? event instanceof QMouseEvent mouse && drag(mouse) : tab(event);
            } catch (RuntimeException e) {
                owner.logger.error("The tab failed", e);
                return false;
            }
        }
    }

    /** With the mouse from row to row. The tree itself selects what is below the mouse, which shows the target. */
    private boolean drag(QMouseEvent mouse) {
        QTreeWidgetItem item = tree.itemAt(mouse.pos());
        int row = item == null ? -1 : items.indexOf(item);
        if (mouse.type() == QEvent.Type.MouseButtonPress && mouse.button() == Qt.MouseButton.LeftButton) {
            pressed = row < 0 || drag == null ? null : new QPoint(mouse.pos());
            dragged = row < 0 ? "" : rows.get(row).id();
        } else if (mouse.type() == QEvent.Type.MouseMove && pressed != null && !dragging) {
            dragging = Math.abs(mouse.pos().x() - pressed.x()) + Math.abs(mouse.pos().y() - pressed.y()) >= QApplication.startDragDistance();
            if (dragging) {
                tree.viewport().setCursor(new QCursor(Qt.CursorShape.ClosedHandCursor));
            }
        } else if (mouse.type() == QEvent.Type.MouseButtonRelease && mouse.button() == Qt.MouseButton.LeftButton) {
            boolean was = dragging;
            pressed = null;
            dragging = false;
            if (was) {
                tree.viewport().unsetCursor();
                BiConsumer<String, String> to = drag;
                String from = dragged;
                String target = row < 0 ? "" : rows.get(row).id();
                if (to != null && !target.isEmpty() && !target.equals(from)) {
                    QtUiProvider.call(owner, () -> to.accept(from, target));
                }
            }
        }
        return false;
    }

    private boolean key(QKeyEvent key) {
        int code = key.key();
        BiConsumer<String, String> to = send;
        if (files != null && key.matches(QKeySequence.StandardKey.Paste)) {
            return take(QApplication.clipboard().mimeData());
        }
        if (code != Qt.Key.Key_Return.value() && code != Qt.Key.Key_Enter.value() || key.modifiers().testFlag(Qt.KeyboardModifier.ShiftModifier)) {
            return false;
        }
        String text = input.toPlainText();
        if (to != null && !text.isBlank() && !Boolean.TRUE.equals(input.property("helpTextVisible"))) {
            input.clear();
            String id = chatId(chat.currentIndex());
            QtUiProvider.call(owner, () -> to.accept(id, text));
        }
        return true; // never to the server that was in front before
    }

    private boolean button(QToolButton b, QMouseEvent mouse) {
        boolean arrow = b.menu() != null && b.popupMode() == QToolButton.ToolButtonPopupMode.MenuButtonPopup && mouse.pos().x() > b.width() - 14;
        if (mouse.button() != Qt.MouseButton.LeftButton || arrow) {
            return false;
        }
        if (mouse.type() == QEvent.Type.MouseButtonPress || mouse.type() == QEvent.Type.MouseButtonDblClick) {
            b.setDown(true);
            return true;
        }
        if (mouse.type() == QEvent.Type.MouseButtonRelease) {
            b.setDown(false);
            Consumer<Boolean> to = muteButton;
            if (to != null && b.rect().contains(mouse.pos())) {
                boolean speaker = b == speakers;
                QtUiProvider.call(owner, () -> to.accept(speaker));
            }
            return true;
        }
        return false;
    }

    /** The right and the middle mouse button on our tab: TeamSpeak expects one of its servers there. */
    private boolean tab(QEvent event) {
        if (event instanceof QContextMenuEvent c && tabs.tabBar().tabAt(c.pos()) == tabs.indexOf(page)) {
            menu(TAB, c.globalPos());
            return true;
        }
        // by value: the middle button has two names in Qt, and thereby two constants
        if (event instanceof QMouseEvent mouse && (mouse.button() == Qt.MouseButton.RightButton || mouse.button().value() == Qt.MouseButton.MiddleButton.value())
                && tabs.tabBar().tabAt(mouse.pos()) == tabs.indexOf(page)) {
            Runnable to = close;
            if (event.type() == QEvent.Type.MouseButtonRelease && mouse.button().value() == Qt.MouseButton.MiddleButton.value() && to != null) {
                QtUiProvider.call(owner, to);
            }
            return true;
        }
        return false;
    }

    // ---- the end

    @Override
    public void remove() {
        provider.submit(owner, m -> {
            owner.elements.remove(this);
            dispose(false);
        });
    }

    @Override
    public void dispose(boolean shuttingDown) {
        if (disposed) {
            return;
        }
        if (page != null && QtUiProvider.alive(main)) {
            buttons(false);
            menus.on();
        }
        disposed = true;
        if (page == null) {
            return;
        }
        if (QtUiProvider.alive(tabs)) {
            QObject.disconnect(changes);
            if (leaves != null) {
                QObject.disconnect(leaves);
            }
            if (gone != null) {
                QObject.disconnect(gone);
            }
            tabs.tabBar().removeEventFilter(watcher);
            int i = shell == null && QtUiProvider.alive(page) ? tabs.indexOf(page) : -1;
            if (i >= 0) {
                tabs.removeTab(i);
                tabs.tabBar().setVisible(tabs.count() > 1);
            }
        }
        if (QtUiProvider.alive(chats)) {
            chats.removeEventFilter(watcher);
        }
        if (QtUiProvider.alive(input)) {
            input.removeEventFilter(watcher);
        }
        if (cover != null) {
            cover.end();
        }
        if (shell != null) {
            shell.leave(!shuttingDown);
        }
        for (QWidget w : new QWidget[] {opened, chat, shell == null ? page : null}) {
            if (w != null && QtUiProvider.alive(w)) {
                w.dispose();
            }
        }
        watcher.dispose();
    }
}
