package com.github.ozanaaslan.ts3jbridge.qt;

import io.qt.core.QRect;
import io.qt.core.Qt;
import io.qt.gui.QColor;
import io.qt.gui.QIcon;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import io.qt.gui.QPalette;
import io.qt.gui.QPixmap;
import io.qt.widgets.QProxyStyle;
import io.qt.widgets.QStyle;
import io.qt.widgets.QStyleOption;
import io.qt.widgets.QStyleOptionComplex;
import io.qt.widgets.QStyleOptionGroupBox;
import io.qt.widgets.QStyleOptionMenuItem;
import io.qt.widgets.QWidget;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.EnumSet;
import java.util.Set;

/**
 * What the usual style draws, in dark colours. All sizes and places come from that style, so
 * nothing moves and the buttons keep their shape: it draws a light picture as always, and only
 * the colours of the picture are changed. UI thread only.
 */
final class DarkStyle extends QProxyStyle {

    private static final Set<ControlElement> CONTROLS = EnumSet.of(ControlElement.CE_PushButtonBevel, ControlElement.CE_TabBarTabShape,
            ControlElement.CE_ProgressBarGroove, ControlElement.CE_ProgressBarContents, ControlElement.CE_HeaderSection, ControlElement.CE_HeaderEmptyArea,
            ControlElement.CE_MenuItem, ControlElement.CE_MenuBarItem, ControlElement.CE_MenuBarEmptyArea, ControlElement.CE_MenuEmptyArea,
            ControlElement.CE_ToolBar, ControlElement.CE_DockWidgetTitle, ControlElement.CE_SizeGrip);
    private static final Set<ComplexControl> COMPLEX = EnumSet.of(ComplexControl.CC_ScrollBar, ComplexControl.CC_Slider, ComplexControl.CC_SpinBox, ComplexControl.CC_ComboBox);
    /** Which lightness becomes which: white the darkest, and frames stay visible beside it. */
    private static final double[][] MAP = {{0, 0.89}, {0.3, 0.72}, {0.42, 0.5}, {0.5, 0.33}, {0.68, 0.3}, {0.88, 0.225}, {0.941, 0.165}, {1, 0.125}};
    private static final int[] LIGHT = new int[256];
    private static final int MOST = 4000; // points in one direction

    static {
        for (int i = 0; i < 256; i++) {
            double l = i / 255.0;
            int k = 0;
            while (k < MAP.length - 2 && l > MAP[k + 1][0]) {
                k++;
            }
            LIGHT[i] = (int) Math.round(255 * (MAP[k][1] + (MAP[k + 1][1] - MAP[k][1]) * (l - MAP[k][0]) / (MAP[k + 1][0] - MAP[k][0])));
        }
    }

    private interface Draw {
        void on(QPainter p);
    }

    private final QPalette usual;
    private boolean inside; // the usual style asks for parts of what it draws here
    private int[] points = new int[0];
    private ByteBuffer room = ByteBuffer.allocateDirect(0);

    /** @param usual the light colours the usual style draws with */
    DarkStyle(String base, QPalette usual) {
        super(base);
        this.usual = new QPalette(usual);
        this.usual.setColor(QPalette.ColorRole.HighlightedText, new QColor(0, 0, 0)); // becomes light
    }

    @Override
    public void drawControl(ControlElement e, QStyleOption o, QPainter p, QWidget w) {
        if (e == ControlElement.CE_MenuItem && o instanceof QStyleOptionMenuItem m && !inside) {
            menuItem(m, p, w);
        } else if (CONTROLS.contains(e)) {
            turned(o, p, q -> super.drawControl(e, o, q, w));
        } else {
            super.drawControl(e, o, p, w);
        }
    }

    @Override
    public void drawPrimitive(PrimitiveElement e, QStyleOption o, QPainter p, QWidget w) {
        if (e == PrimitiveElement.PE_Widget || e == PrimitiveElement.PE_FrameFocusRect) {
            super.drawPrimitive(e, o, p, w);
        } else {
            turned(o, p, q -> super.drawPrimitive(e, o, q, w));
        }
    }

    @Override
    public void drawComplexControl(ComplexControl e, QStyleOptionComplex o, QPainter p, QWidget w) {
        if (o instanceof QStyleOptionGroupBox g && !inside) {
            g.setTextColor(o.palette().color(QPalette.ColorRole.WindowText)); // otherwise the one of the system
        }
        if (COMPLEX.contains(e)) {
            turned(o, p, q -> super.drawComplexControl(e, o, q, w));
        } else {
            super.drawComplexControl(e, o, p, w);
        }
    }

    /** The pictures in a menu keep their colours. */
    private void menuItem(QStyleOptionMenuItem o, QPainter p, QWidget w) {
        QIcon icon = new QIcon(o.icon());
        if (icon.isNull() || o.checkType() != QStyleOptionMenuItem.CheckType.NotCheckable && o.checked()) {
            turned(o, p, q -> super.drawControl(ControlElement.CE_MenuItem, o, q, w));
            return;
        }
        QPixmap none = new QPixmap(1, 1);
        none.fill(new QColor(0, 0, 0, 0));
        o.setIcon(new QIcon(none));
        try {
            turned(o, p, q -> super.drawControl(ControlElement.CE_MenuItem, o, q, w));
        } finally {
            o.setIcon(icon);
        }
        int size = pixelMetric(PixelMetric.PM_SmallIconSize, o, w);
        int column = Math.max(o.maxIconWidth(), size + 4);
        QRect r = o.rect();
        QRect at = new QRect(r.x() + (column - size) / 2 + 1, r.y() + (r.height() - size) / 2, size, size);
        icon.paint(p, at, new Qt.Alignment(Qt.AlignmentFlag.AlignCenter), o.state().testFlag(StateFlag.State_Enabled) ? QIcon.Mode.Normal : QIcon.Mode.Disabled);
    }

    private void turned(QStyleOption o, QPainter to, Draw what) {
        QRect r = o.rect();
        if (inside || r.width() <= 0 || r.height() <= 0 || r.width() > MOST || r.height() > MOST) {
            what.on(to);
            return;
        }
        double scale = to.device().devicePixelRatioF();
        int width = (int) Math.ceil(r.width() * scale);
        int height = (int) Math.ceil(r.height() * scale);
        QPalette kept = new QPalette(o.palette());
        QImage image = new QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied);
        inside = true;
        try {
            image.fill(0);
            image.setDevicePixelRatio(scale);
            QPainter p = new QPainter(image);
            try {
                p.translate(-r.x(), -r.y());
                p.setFont(to.font());
                o.setPalette(usual);
                what.on(p);
            } finally {
                p.end();
                p.dispose();
            }
            to.drawImage(r.topLeft(), recolour(image, width, height, scale));
        } finally {
            o.setPalette(kept);
            image.dispose();
            inside = false;
        }
    }

    private QImage recolour(QImage from, int width, int height, double scale) {
        int n = width * height;
        if (points.length < n) {
            points = new int[n];
            room = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
        }
        from.bits().order(ByteOrder.nativeOrder()).asIntBuffer().get(points, 0, n);
        int last = 0;
        int made = 0;
        for (int i = 0; i < n; i++) {
            int v = points[i];
            if (v != last) { // mostly long rows of the same
                last = v;
                made = turn(v);
            }
            points[i] = made;
        }
        room.clear();
        room.asIntBuffer().put(points, 0, n);
        QImage image = new QImage(room, width, height, QImage.Format.Format_ARGB32_Premultiplied);
        image.setDevicePixelRatio(scale);
        return image;
    }

    /** One point, premultiplied: another lightness, nearly the same colour. */
    static int turn(int point) {
        int a = point >>> 24;
        if (a == 0) {
            return point;
        }
        int r = Math.min(255, (point >> 16 & 255) * 255 / a);
        int g = Math.min(255, (point >> 8 & 255) * 255 / a);
        int b = Math.min(255, (point & 255) * 255 / a);
        int high = Math.max(r, Math.max(g, b));
        int low = Math.min(r, Math.min(g, b));
        int l = (high + low) / 2;
        int t = LIGHT[l];
        int before = Math.min(l, 255 - l);
        double space = before == 0 ? 0 : Math.min(t, 255 - t) / (double) before;
        double colour = high - low > 90 ? Math.min(space, 1.1) : Math.min(space, 1) * 0.85;
        int cool = high - low < 8 ? 1 : 0; // pure grey looks brown beside the blue of the highlight
        r = clip(t + (r - l) * colour - 2 * cool);
        g = clip(t + (g - l) * colour);
        b = clip(t + (b - l) * colour + 4 * cool);
        return a << 24 | r * a / 255 << 16 | g * a / 255 << 8 | b * a / 255;
    }

    private static int clip(double v) {
        return v < 0 ? 0 : v > 255 ? 255 : (int) Math.round(v);
    }

    /** The same colours turned dark, for everything that draws with the palette itself. */
    static QPalette dark(QPalette from) {
        QPalette p = new QPalette(from);
        Set<QPalette.ColorRole> stay = EnumSet.of(QPalette.ColorRole.NColorRoles, QPalette.ColorRole.NoRole, QPalette.ColorRole.Highlight,
                QPalette.ColorRole.HighlightedText, QPalette.ColorRole.BrightText);
        for (QPalette.ColorGroup group : new QPalette.ColorGroup[] {QPalette.ColorGroup.Active, QPalette.ColorGroup.Inactive, QPalette.ColorGroup.Disabled}) {
            for (QPalette.ColorRole role : QPalette.ColorRole.values()) {
                if (!stay.contains(role)) {
                    QColor c = from.color(group, role);
                    int v = turn(0xFF000000 | c.red() << 16 | c.green() << 8 | c.blue());
                    p.setColor(group, role, new QColor(v >> 16 & 255, v >> 8 & 255, v & 255));
                }
            }
        }
        for (QPalette.ColorRole text : new QPalette.ColorRole[] {QPalette.ColorRole.WindowText, QPalette.ColorRole.Text, QPalette.ColorRole.ButtonText}) {
            p.setColor(QPalette.ColorGroup.Disabled, text, new QColor(0x7C, 0x82, 0x8A));
        }
        p.setColor(QPalette.ColorRole.Link, new QColor(0x6A, 0xA9, 0xE9));
        return p;
    }
}
