package com.example.ads;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Map;

/** Item 2: as regras são dados. Editar um parâmetro altera a verificação sem alterar o código. */
public class RulesTab extends Tab implements Refreshable {

    private final Neo4jService service;
    private final TableView<Map<String, Object>> table = DataTable.create();
    private final CheckBox active = new CheckBox("Regra ativa");
    private final TextField maxHours = new TextField();
    private final TextField earliest = new TextField();
    private final TextField latest = new TextField();

    public RulesTab(Neo4jService service) {
        super("Regras (item 2)");
        this.service = service;
        setClosable(false);

        maxHours.setPrefColumnCount(5);
        earliest.setPrefColumnCount(6);
        latest.setPrefColumnCount(6);
        Button save = new Button("Guardar alterações");
        save.setOnAction(e -> save());

        HBox form = new HBox(10, active,
                new Label("Máx. horas seguidas (R5):"), maxHours,
                new Label("Início mínimo em min. (R6):"), earliest,
                new Label("Fim máximo em min. (R6):"), latest, save);
        form.setAlignment(Pos.CENTER_LEFT);

        Label note = new Label("Os valores de R6 são minutos desde as 00:00 (480 = 08:00, 1200 = 20:00). "
                + "Depois de alterar uma regra, execute novamente o script 02_violations.cypher para recalcular as violações.");
        note.setWrapText(true);

        table.getSelectionModel().selectedItemProperty().addListener((o, a, row) -> {
            if (row == null) {
                return;
            }
            active.setSelected(Boolean.TRUE.equals(row.get("active")));
            setField(maxHours, row.get("maxHours"));
            setField(earliest, row.get("earliestStartMin"));
            setField(latest, row.get("latestEndMin"));
        });

        VBox content = new VBox(10, new Label("Regras de funcionamento (selecione uma para editar)"), table, form, note);
        VBox.setVgrow(table, Priority.ALWAYS);
        content.setPadding(new Insets(10));
        setContent(content);
    }

    @Override
    public void refresh() {
        Ui.run(service::rules, rows -> DataTable.fill(table, rows), Ui::error);
    }

    private static void setField(TextField field, Object value) {
        field.setDisable(value == null);
        field.setText(value == null ? "" : String.valueOf(value));
    }

    private static Integer parse(TextField field) {
        if (field.isDisabled() || field.getText().isBlank()) {
            return null;
        }
        return Integer.valueOf(field.getText().trim());
    }

    private void save() {
        Map<String, Object> selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            Ui.info("Selecione primeiro uma regra na tabela.");
            return;
        }
        String id = String.valueOf(selected.get("id"));
        Integer mh;
        Integer es;
        Integer le;
        try {
            mh = parse(maxHours);
            es = parse(earliest);
            le = parse(latest);
        } catch (NumberFormatException ex) {
            Ui.error(new IllegalArgumentException("Os parâmetros têm de ser números inteiros."));
            return;
        }
        boolean isActive = active.isSelected();
        Ui.run(() -> {
            service.updateRule(id, isActive, mh, es, le);
            return service.rules();
        }, rows -> {
            DataTable.fill(table, rows);
            Ui.info("Regra " + id + " atualizada.");
        }, Ui::error);
    }
}
