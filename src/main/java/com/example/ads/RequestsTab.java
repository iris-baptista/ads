package com.example.ads;

import atlantafx.base.theme.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/** Item 7: pedidos de mudança de sala (criar, listar, aprovar ou rejeitar). */
public class RequestsTab extends Tab implements Refreshable {

    private record Data(List<Map<String, Object>> requests, List<String> rooms) {}

    private record Approval(List<Map<String, Object>> requests, List<Map<String, Object>> check) {}

    private record Created(List<Map<String, Object>> requests, String id) {}

    private final Neo4jService service;
    private final TextField lessonId = new TextField();
    private final ComboBox<String> room = new ComboBox<>();
    private final TextField reason = new TextField();
    private final TableView<Map<String, Object>> table = DataTable.create();
    private final Label result = new Label();

    public RequestsTab(Neo4jService service) {
        super("Pedidos de mudança");
        this.service = service;
        setClosable(false);

        lessonId.setPromptText("Aula (ex.: L2)");
        lessonId.setPrefColumnCount(8);
        room.setEditable(true);
        room.setPromptText("Sala proposta");
        reason.setPromptText("Motivo (ex.: ar condicionado avariado)");
        reason.setPrefColumnCount(26);
        Button create = new Button("Criar pedido");
        create.setOnAction(e -> create());
        HBox form = new HBox(8, new Label("Aula:"), lessonId, new Label("Sala:"), room, new Label("Motivo:"), reason, create);
        form.setAlignment(Pos.CENTER_LEFT);

        Button approve = new Button("Aprovar");
        approve.setOnAction(e -> approve());
        Button reject = new Button("Rejeitar");
        reject.setOnAction(e -> reject());
        Button reload = new Button("Atualizar");
        reload.setOnAction(e -> refresh());
        HBox actions = new HBox(8, approve, reject, reload);
        result.setWrapText(true);

        VBox content = new VBox(10, new Label("Novo pedido de mudança de sala"), form,
                new Label("Pedidos"), table, actions, result);
        VBox.setVgrow(table, Priority.ALWAYS);
        content.setPadding(new Insets(10));
        setContent(content);
    }

    @Override
    public void refresh() {
        Ui.run(() -> new Data(service.requests(), service.roomNames()), data -> {
            DataTable.fill(table, data.requests());
            room.getItems().setAll(data.rooms());
        }, Ui::error);
    }

    private void create() {
        String lesson = lessonId.getText().trim();
        String roomName = room.getEditor().getText().trim();
        String why = reason.getText().trim();
        if (lesson.isEmpty() || roomName.isEmpty() || why.isEmpty()) {
            Ui.info("Preencha a aula, a sala proposta e o motivo.");
            return;
        }
        Ui.run(() -> {
            String id = service.createRequest(lesson, roomName, why);
            return new Created(service.requests(), id);
        }, r -> {
            DataTable.fill(table, r.requests());
            show("Pedido " + r.id() + " criado (estado OPEN).", Styles.SUCCESS);
            reason.clear();
        }, Ui::error);
    }

    private Map<String, Object> selectedOpen() {
        Map<String, Object> row = table.getSelectionModel().getSelectedItem();
        if (row == null) {
            Ui.info("Selecione primeiro um pedido na tabela.");
            return null;
        }
        if (!"OPEN".equals(row.get("status"))) {
            Ui.info("Só é possível decidir pedidos no estado OPEN.");
            return null;
        }
        return row;
    }

    /**
     * Aprovação com validação prévia: a sala proposta é verificada ANTES de alterar o horário.
     * Capacidade insuficiente ou conflito de horário recusam a aprovação; a falta da característica
     * pedida é apenas um aviso na janela de confirmação.
     */
    private void approve() {
        Map<String, Object> row = selectedOpen();
        if (row == null) {
            return;
        }
        String id = String.valueOf(row.get("request"));
        Ui.run(() -> service.previewApproval(id), check -> {
            if (check.isEmpty()) {
                show("Não foi possível validar o pedido " + id + " (aula ou sala não encontrada).", Styles.DANGER);
                Ui.info("Não foi possível validar o pedido " + id + ": a aula ou a sala proposta não foi encontrada.");
                return;
            }
            Map<String, Object> c = check.get(0);
            boolean capacityOk = Boolean.TRUE.equals(c.get("capacityOk"));
            boolean featureOk = Boolean.TRUE.equals(c.get("featureOk"));
            long clashes = c.get("clashingLessons") instanceof Number n ? n.longValue() : 0;

            if (!capacityOk || clashes > 0) {
                StringBuilder why = new StringBuilder();
                if (!capacityOk) {
                    why.append("capacidade insuficiente (").append(c.get("capacity")).append(" lugares para ")
                            .append(c.get("enrolled")).append(" inscritos)");
                }
                if (clashes > 0) {
                    if (why.length() > 0) {
                        why.append("; ");
                    }
                    why.append(clashes).append(" aula(s) já ocupam a sala nesse horário");
                }
                String text = "Pedido " + id + " NÃO aprovado: " + why + ". O horário não foi alterado.";
                show(text, Styles.DANGER);
                Ui.info(text + "\nRejeite o pedido ou crie um novo com outra sala.");
                return;
            }

            String question = "Aprovar o pedido " + id + "?\nA aula " + row.get("lesson")
                    + " passará para a sala " + row.get("proposedRoom") + ".";
            if (!featureOk) {
                question += "\n\nAviso: a sala não tem a característica pedida para a aula ("
                        + c.get("requestedFeature") + ").";
            }
            if (Ui.confirm(question)) {
                doApprove(id);
            }
        }, Ui::error);
    }

    private void doApprove(String id) {
        Ui.run(() -> {
            List<Map<String, Object>> done = service.approveRequest(id);
            if (done.isEmpty()) {
                throw new IllegalStateException("O pedido já não está no estado OPEN.");
            }
            String lesson = String.valueOf(done.get(0).get("lesson"));
            return new Approval(service.requests(), service.checkLesson(lesson));
        }, r -> {
            DataTable.fill(table, r.requests());
            if (r.check().isEmpty()) {
                show("Pedido " + id + " aprovado.", Styles.SUCCESS);
                return;
            }
            Map<String, Object> c = r.check().get(0);
            boolean ok = Boolean.TRUE.equals(c.get("capacityOk")) && Long.valueOf(0).equals(c.get("clashingLessons"));
            show("Pedido " + id + " aprovado. Aula " + c.get("lesson") + " na sala " + c.get("room")
                    + ": capacidade " + (Boolean.TRUE.equals(c.get("capacityOk")) ? "suficiente" : "INSUFICIENTE")
                    + "; aulas em conflito: " + c.get("clashingLessons") + ".", ok ? Styles.SUCCESS : Styles.DANGER);
        }, Ui::error);
    }

    private void reject() {
        Map<String, Object> row = selectedOpen();
        if (row == null) {
            return;
        }
        String id = String.valueOf(row.get("request"));
        Ui.run(() -> {
            if (service.rejectRequest(id) == 0) {
                throw new IllegalStateException("O pedido já não está no estado OPEN.");
            }
            return service.requests();
        }, rows -> {
            DataTable.fill(table, rows);
            show("Pedido " + id + " rejeitado. O horário não foi alterado.", Styles.WARNING);
        }, Ui::error);
    }

    private void show(String text, String style) {
        result.setText(text);
        result.getStyleClass().removeAll(Styles.SUCCESS, Styles.DANGER, Styles.WARNING, Styles.TEXT_MUTED);
        if (style != null) {
            result.getStyleClass().add(style);
        }
    }
}