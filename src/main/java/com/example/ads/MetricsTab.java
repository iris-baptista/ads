package com.example.ads;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/** Versões do horário e métricas de qualidade: violações por versão e regra, e lugares livres por sala. */
public class MetricsTab extends Tab implements Refreshable {

    private record Data(List<Map<String, Object>> versions, List<Map<String, Object>> violations,
                        List<Map<String, Object>> seats) {}

    private final Neo4jService service;
    private final TableView<Map<String, Object>> versions = DataTable.create();
    private final TableView<Map<String, Object>> violations = DataTable.create();
    private final TableView<Map<String, Object>> seats = DataTable.create();

    public MetricsTab(Neo4jService service) {
        super("Versões e métricas");
        this.service = service;
        setClosable(false);

        Button reload = new Button("Atualizar");
        reload.setOnAction(e -> refresh());
        VBox content = new VBox(8, reload,
                new Label("Versões do horário"), versions,
                new Label("Violações por versão e regra (comparação da qualidade das versões)"), violations,
                new Label("Salas mais usadas e média de lugares livres (capacidade menos inscritos)"), seats);
        for (TableView<Map<String, Object>> t : List.of(versions, violations, seats)) {
            VBox.setVgrow(t, Priority.ALWAYS);
        }
        content.setPadding(new Insets(10));
        setContent(content);
    }

    @Override
    public void refresh() {
        Ui.run(() -> new Data(service.versions(), service.violationsByVersion(), service.freeSeatsPerRoom(20)), d -> {
            DataTable.fill(versions, d.versions());
            DataTable.fill(violations, d.violations());
            DataTable.fill(seats, d.seats());
        }, Ui::error);
    }
}
