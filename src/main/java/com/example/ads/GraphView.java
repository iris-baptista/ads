package com.example.ads;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Desenha o grafo devolvido por uma consulta (nós, relações e caminhos): disposição automática por forças,
 * arrastar nós, deslocar e ampliar com o rato (duplo clique reajusta) e clique num nó para ver as propriedades.
 */
public class GraphView extends Pane {

    private static final double RADIUS = 24;
    private static final Color[] PALETTE = {
            Color.web("#F79767"), Color.web("#57C7E3"), Color.web("#F16667"), Color.web("#D9C8AE"),
            Color.web("#8DCC93"), Color.web("#ECB5C9"), Color.web("#4C8EDA"), Color.web("#FFC454"),
            Color.web("#DA7194"), Color.web("#569480")
    };

    private final Canvas canvas = new Canvas();
    private List<Neo4jService.GNode> nodes = List.of();
    private List<Neo4jService.GEdge> edges = List.of();
    private double[] x = new double[0];
    private double[] y = new double[0];
    private final Map<String, Integer> index = new HashMap<>();
    private final Map<String, Color> colors = new LinkedHashMap<>();
    private double zoom = 1;
    private double panX;
    private double panY;
    private int dragged = -1;
    private boolean moved;
    private double lastX;
    private double lastY;
    private Consumer<Neo4jService.GNode> onSelect = n -> { };
    private boolean dark;

    public GraphView() {
        getChildren().add(canvas);
        setMinHeight(120);
        setOnMousePressed(e -> {
            lastX = e.getX();
            lastY = e.getY();
            moved = false;
            dragged = nodeAt(e.getX(), e.getY());
        });
        setOnMouseDragged(e -> {
            double dx = e.getX() - lastX;
            double dy = e.getY() - lastY;
            if (Math.abs(dx) + Math.abs(dy) > 0) {
                moved = true;
            }
            if (dragged >= 0) {
                x[dragged] += dx / zoom;
                y[dragged] += dy / zoom;
            } else {
                panX += dx;
                panY += dy;
            }
            lastX = e.getX();
            lastY = e.getY();
            draw();
        });
        setOnMouseReleased(e -> {
            if (!moved && dragged >= 0) {
                onSelect.accept(nodes.get(dragged));
            }
            dragged = -1;
        });
        setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                fit();
                draw();
            }
        });
        setOnScroll(e -> {
            double factor = e.getDeltaY() > 0 ? 1.1 : 1 / 1.1;
            double mx = (e.getX() - panX) / zoom;
            double my = (e.getY() - panY) / zoom;
            zoom = Math.max(0.1, Math.min(8, zoom * factor));
            panX = e.getX() - mx * zoom;
            panY = e.getY() - my * zoom;
            draw();
        });
    }

    public void setOnSelect(Consumer<Neo4jService.GNode> handler) {
        this.onSelect = handler;
    }

    /** Substitui o grafo mostrado e calcula a disposição dos nós. */
    public void setGraph(Neo4jService.GraphData graph) {
        nodes = graph.nodes();
        edges = graph.edges();
        index.clear();
        colors.clear();
        for (int i = 0; i < nodes.size(); i++) {
            index.put(nodes.get(i).id(), i);
            String label = labelOf(nodes.get(i));
            if (!colors.containsKey(label)) {
                colors.put(label, PALETTE[colors.size() % PALETTE.length]);
            }
        }
        computeLayout();
        fit();
        draw();
    }

    private static String labelOf(Neo4jService.GNode n) {
        return n.labels().isEmpty() ? "?" : n.labels().get(0);
    }

    /** Disposição por forças (Fruchterman–Reingold) num espaço de 1000 × 700. */
    private void computeLayout() {
        int n = nodes.size();
        x = new double[n];
        y = new double[n];
        Random random = new Random(42);
        for (int i = 0; i < n; i++) {
            x[i] = 500 + (random.nextDouble() - 0.5) * 600;
            y[i] = 350 + (random.nextDouble() - 0.5) * 400;
        }
        if (n < 2) {
            return;
        }
        double k = Math.sqrt(1000.0 * 700.0 / n) * 0.9;
        double temperature = 100;
        for (int iter = 0; iter < 300; iter++) {
            double[] dx = new double[n];
            double[] dy = new double[n];
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double ex = x[i] - x[j];
                    double ey = y[i] - y[j];
                    double d = Math.max(0.01, Math.hypot(ex, ey));
                    double f = k * k / d;
                    dx[i] += ex / d * f;
                    dy[i] += ey / d * f;
                    dx[j] -= ex / d * f;
                    dy[j] -= ey / d * f;
                }
            }
            for (Neo4jService.GEdge e : edges) {
                Integer a = index.get(e.from());
                Integer b = index.get(e.to());
                if (a == null || b == null || a.equals(b)) {
                    continue;
                }
                double ex = x[a] - x[b];
                double ey = y[a] - y[b];
                double d = Math.max(0.01, Math.hypot(ex, ey));
                double f = d * d / k;
                dx[a] -= ex / d * f;
                dy[a] -= ey / d * f;
                dx[b] += ex / d * f;
                dy[b] += ey / d * f;
            }
            for (int i = 0; i < n; i++) {
                double d = Math.max(0.01, Math.hypot(dx[i], dy[i]));
                double step = Math.min(d, temperature);
                x[i] += dx[i] / d * step;
                y[i] += dy[i] / d * step;
            }
            temperature *= 0.98;
        }
    }

    /** Ajusta a ampliação e o deslocamento para o grafo caber na área visível. */
    private void fit() {
        if (nodes.isEmpty() || getWidth() <= 0 || getHeight() <= 0) {
            zoom = 1;
            panX = 0;
            panY = 0;
            return;
        }
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (int i = 0; i < x.length; i++) {
            minX = Math.min(minX, x[i]);
            maxX = Math.max(maxX, x[i]);
            minY = Math.min(minY, y[i]);
            maxY = Math.max(maxY, y[i]);
        }
        double w = Math.max(1, maxX - minX) + 4 * RADIUS;
        double h = Math.max(1, maxY - minY) + 4 * RADIUS;
        zoom = Math.min(1.6, Math.min(getWidth() / w, getHeight() / h));
        panX = getWidth() / 2 - (minX + maxX) / 2 * zoom;
        panY = getHeight() / 2 - (minY + maxY) / 2 * zoom;
    }

    private int nodeAt(double sx, double sy) {
        double mx = (sx - panX) / zoom;
        double my = (sy - panY) / zoom;
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (Math.hypot(x[i] - mx, y[i] - my) <= RADIUS) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void layoutChildren() {
        boolean first = canvas.getWidth() == 0;
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        if (first) {
            fit();
        }
        draw();
    }

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(bg());
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (nodes.isEmpty()) {
            g.setFill(dark ? Color.web("#9da7b3") : Color.GRAY);
            g.setFont(Font.font(13));
            g.setTextAlign(TextAlignment.CENTER);
            g.fillText("A consulta não devolveu nós, relações nem caminhos.", canvas.getWidth() / 2, canvas.getHeight() / 2);
            return;
        }
        g.save();
        g.translate(panX, panY);
        g.scale(zoom, zoom);
        g.setLineWidth(1.2);
        g.setFont(Font.font(9));
        g.setTextAlign(TextAlignment.CENTER);
        for (Neo4jService.GEdge e : edges) {
            Integer a = index.get(e.from());
            Integer b = index.get(e.to());
            if (a == null || b == null) {
                continue;
            }
            g.setStroke(edge());
            g.setFill(edgeLabel());
            if (a.equals(b)) {
                g.strokeOval(x[a] + RADIUS * 0.3, y[a] - RADIUS * 2.2, RADIUS * 1.4, RADIUS * 1.6);
                g.fillText(e.type(), x[a] + RADIUS, y[a] - RADIUS * 2.4);
                continue;
            }
            double ang = Math.atan2(y[b] - y[a], x[b] - x[a]);
            double sx = x[a] + Math.cos(ang) * RADIUS;
            double sy = y[a] + Math.sin(ang) * RADIUS;
            double ex = x[b] - Math.cos(ang) * RADIUS;
            double ey = y[b] - Math.sin(ang) * RADIUS;
            g.strokeLine(sx, sy, ex, ey);
            double head = 8;
            g.fillPolygon(
                    new double[] {ex, ex - head * Math.cos(ang - 0.4), ex - head * Math.cos(ang + 0.4)},
                    new double[] {ey, ey - head * Math.sin(ang - 0.4), ey - head * Math.sin(ang + 0.4)}, 3);
            g.fillText(e.type(), (sx + ex) / 2, (sy + ey) / 2 - 3);
        }
        for (int i = 0; i < nodes.size(); i++) {
            Neo4jService.GNode n = nodes.get(i);
            g.setFill(colors.getOrDefault(labelOf(n), Color.LIGHTGRAY));
            g.fillOval(x[i] - RADIUS, y[i] - RADIUS, 2 * RADIUS, 2 * RADIUS);
            g.setStroke(outline());
            g.strokeOval(x[i] - RADIUS, y[i] - RADIUS, 2 * RADIUS, 2 * RADIUS);
            g.setFill(text());
            String caption = n.caption().length() > 14 ? n.caption().substring(0, 13) + "…" : n.caption();
            g.fillText(caption, x[i], y[i] + 3);
        }
        g.restore();
        // legenda (em coordenadas do ecrã)
        double ly = 10;
        g.setTextAlign(TextAlignment.LEFT);
        g.setFont(Font.font(11));
        for (Map.Entry<String, Color> c : colors.entrySet()) {
            g.setFill(c.getValue());
            g.fillOval(10, ly, 12, 12);
            g.setFill(text());
            g.fillText(c.getKey(), 28, ly + 10);
            ly += 18;
        }
    }
    public void setDark(boolean dark) {
        this.dark = dark;
        draw();
    }
    private Color bg()        { return dark ? Color.web("#0d1117") : Color.web("#F4F6F8"); }
    private Color text()      { return dark ? Color.web("#e6edf3") : Color.BLACK; }
    private Color edge()      { return dark ? Color.web("#8b949e") : Color.web("#888888"); }
    private Color edgeLabel() { return dark ? Color.web("#9da7b3") : Color.web("#555555"); }
    private Color outline()   { return dark ? Color.web("#0d1117") : Color.web("#444444"); }
}