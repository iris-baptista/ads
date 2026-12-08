package com.example.ads;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.text.Text;

import java.util.List;
import java.util.Map;

/** Cria e preenche tabelas a partir do resultado de uma consulta (lista de linhas chave/valor). */
public final class DataTable {
    private static final int SAMPLE_ROWS = 100;   // linhas medidas para calcular a largura
    private static final double MIN_WIDTH = 60;
    private static final double MAX_WIDTH = 420;
    private static final double PADDING = 28;     // margem interna da célula + seta de ordenação
    private static final double SCROLLBAR_ALLOWANCE = 20; // borda + barra de scroll vertical

    private DataTable() {}

    public static TableView<Map<String, Object>> create() {
        TableView<Map<String, Object>> table = new TableView<>();
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("Sem dados"));
        return table;
    }

    public static void fill(TableView<Map<String, Object>> table, List<Map<String, Object>> rows) {
        table.getColumns().clear();
        if (rows.isEmpty()) {
            table.getItems().clear();
            return;
        }
        for (String key : rows.get(0).keySet()) {
            TableColumn<Map<String, Object>, String> column = new TableColumn<>(key);
            column.setCellValueFactory(cell -> new SimpleStringProperty(format(cell.getValue().get(key))));
            column.setPrefWidth(measure(key, rows));
            table.getColumns().add(column);
        }
        stretchLast(table);
        table.setItems(FXCollections.observableArrayList(rows));
    }

    /** A última coluna ocupa o espaço que sobra; nunca fica abaixo da largura medida. */
    private static void stretchLast(TableView<Map<String, Object>> table) {
        List<TableColumn<Map<String, Object>, ?>> cols = table.getColumns();
        TableColumn<Map<String, Object>, ?> last = cols.get(cols.size() - 1);
        double measured = last.getPrefWidth();
        List<TableColumn<Map<String, Object>, ?>> others = List.copyOf(cols.subList(0, cols.size() - 1));

        javafx.beans.Observable[] deps = new javafx.beans.Observable[others.size() + 1];
        deps[0] = table.widthProperty();
        for (int i = 0; i < others.size(); i++) {
            deps[i + 1] = others.get(i).widthProperty();
        }
        last.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(() -> {
            double used = others.stream().mapToDouble(TableColumn::getWidth).sum();
            return Math.max(measured, table.getWidth() - used - SCROLLBAR_ALLOWANCE);
        }, deps));
    }

    private static double measure(String key, List<Map<String, Object>> rows) {
        double width = textWidth(key);
        int limit = Math.min(rows.size(), SAMPLE_ROWS);
        for (int i = 0; i < limit; i++) {
            width = Math.max(width, textWidth(format(rows.get(i).get(key))));
        }
        return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width + PADDING));
    }

    private static double textWidth(String s) {
        return new Text(s).getLayoutBounds().getWidth();
    }

    public static String format(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}