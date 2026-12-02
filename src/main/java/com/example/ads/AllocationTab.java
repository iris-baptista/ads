package com.example.ads;

import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/** Item 4: sugestão de salas para uma aula (capacidade, característica pedida e disponibilidade). */
public class AllocationTab extends Tab implements Refreshable {

    private record Result(List<Map<String, Object>> info, List<Map<String, Object>> suggestions) {}

    private final Neo4jService service;
    private final TextField lessonId = new TextField();
    private final Label info = new Label("Indique o identificador de uma aula (por exemplo, L2) ou escolha uma da lista à esquerda.");
    private final TableView<Map<String, Object>> withoutRoom = DataTable.create();
    private final TableView<Map<String, Object>> suggestions = DataTable.create();

    public AllocationTab(Neo4jService service) {
        super("Atribuição de salas (item 4)");
        this.service = service;
        setClosable(false);

        withoutRoom.getSelectionModel().selectedItemProperty().addListener((o, a, row) -> {
            if (row != null) {
                lessonId.setText(String.valueOf(row.get("lesson")));
            }
        });

        VBox left = new VBox(6, new Label("Aulas com característica pedida e sem sala"), withoutRoom);
        VBox.setVgrow(withoutRoom, Priority.ALWAYS);

        lessonId.setPromptText("Identificador da aula");
        Button suggest = new Button("Sugerir salas");
        suggest.setOnAction(e -> suggest());
        lessonId.setOnAction(e -> suggest());
        HBox bar = new HBox(8, new Label("Aula:"), lessonId, suggest);
        bar.setAlignment(Pos.CENTER_LEFT);
        info.setWrapText(true);

        VBox right = new VBox(8, bar, info, new Label("Melhores salas (menos lugares livres primeiro)"), suggestions);
        VBox.setVgrow(suggestions, Priority.ALWAYS);

        SplitPane split = new SplitPane(left, right);
        split.setOrientation(Orientation.HORIZONTAL);
        split.setDividerPositions(0.38);
        VBox content = new VBox(split);
        VBox.setVgrow(split, Priority.ALWAYS);
        content.setPadding(new Insets(10));
        setContent(content);
    }

    @Override
    public void refresh() {
        Ui.run(() -> service.lessonsWithoutRoom(50), rows -> DataTable.fill(withoutRoom, rows), Ui::error);
    }

    private void suggest() {
        String id = lessonId.getText().trim();
        if (id.isEmpty()) {
            return;
        }
        Ui.run(() -> new Result(service.lessonInfo(id), service.suggestRooms(id)), result -> {
            info.setText(describe(id, result));
            DataTable.fill(suggestions, result.suggestions());
        }, Ui::error);
    }

    private static String describe(String id, Result result) {
        if (result.info().isEmpty()) {
            return "Aula " + id + " não encontrada.";
        }
        Map<String, Object> r = result.info().get(0);
        String text = "UC: " + v(r.get("uc")) + " | Turno: " + v(r.get("shift")) + " (" + v(r.get("enrolled")) + " inscritos)"
                + " | Data: " + v(r.get("date")) + ", " + v(r.get("start")) + "–" + v(r.get("end"))
                + " | Sala atual: " + v(r.get("room")) + " (capacidade " + v(r.get("capacity")) + ")"
                + " | Característica pedida: " + v(r.get("requestedFeature"));
        if (result.suggestions().isEmpty()) {
            text += "\nNão há salas livres que cumpram os requisitos.";
        }
        return text;
    }

    private static String v(Object o) {
        return o == null ? "—" : String.valueOf(o);
    }
}
