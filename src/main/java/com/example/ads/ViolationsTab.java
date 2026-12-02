package com.example.ads;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/** Item 2: mostra se e quais violações de regras um horário contém, por versão. */
public class ViolationsTab extends Tab implements Refreshable {

    private static final String HINT = "Selecione uma regra para ver as violações.";

    private final Neo4jService service;
    private final ComboBox<String> version = new ComboBox<>();
    private final TableView<Map<String, Object>> summary = DataTable.create();
    private final TableView<Map<String, Object>> details = DataTable.create();
    private final Label detailsTitle = new Label(HINT);

    public ViolationsTab(Neo4jService service) {
        super("Violações (item 2)");
        this.service = service;
        setClosable(false);

        Button reload = new Button("Atualizar");
        reload.setOnAction(e -> refresh());
        HBox bar = new HBox(8, new Label("Versão do horário:"), version, reload);
        bar.setAlignment(Pos.CENTER_LEFT);

        version.valueProperty().addListener((o, a, b) -> {
            if (b != null) {
                loadSummary();
            }
        });
        summary.getSelectionModel().selectedItemProperty().addListener((o, a, row) -> {
            if (row != null) {
                loadDetails(String.valueOf(row.get("rule")));
            }
        });

        VBox top = new VBox(6, new Label("Violações por regra"), summary);
        VBox.setVgrow(summary, Priority.ALWAYS);
        VBox bottom = new VBox(6, detailsTitle, details);
        VBox.setVgrow(details, Priority.ALWAYS);
        SplitPane split = new SplitPane(top, bottom);
        split.setOrientation(Orientation.VERTICAL);

        VBox content = new VBox(10, bar, split);
        VBox.setVgrow(split, Priority.ALWAYS);
        content.setPadding(new Insets(10));
        setContent(content);
    }

    @Override
    public void refresh() {
        String current = version.getValue();
        Ui.run(service::versions, rows -> {
            List<String> ids = rows.stream().map(r -> String.valueOf(r.get("id"))).toList();
            version.getItems().setAll(ids);
            if (current != null && ids.contains(current)) {
                version.setValue(current);
                loadSummary();
            } else if (!ids.isEmpty()) {
                version.getSelectionModel().selectFirst();
            }
        }, Ui::error);
    }

    private void loadSummary() {
        String v = version.getValue();
        if (v == null) {
            return;
        }
        Ui.run(() -> service.violationsPerRule(v), rows -> {
            DataTable.fill(summary, rows);
            DataTable.fill(details, List.of());
            detailsTitle.setText(HINT);
        }, Ui::error);
    }

    private void loadDetails(String rule) {
        String v = version.getValue();
        if (v == null) {
            return;
        }
        Ui.run(() -> service.violationDetails(v, rule, 200), rows -> {
            DataTable.fill(details, rows);
            detailsTitle.setText("Violações da regra " + rule + " (máx. 200 apresentadas): " + rows.size());
        }, Ui::error);
    }
}
