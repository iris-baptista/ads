package com.example.ads;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import java.util.List;
import java.util.Map;

/** Cria e preenche tabelas a partir do resultado de uma consulta (lista de linhas chave/valor). */
public final class DataTable {
    private DataTable() {}

    public static TableView<Map<String, Object>> create() {
        TableView<Map<String, Object>> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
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
            table.getColumns().add(column);
        }
        table.setItems(FXCollections.observableArrayList(rows));
    }

    public static String format(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
