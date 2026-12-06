package com.example.ads;

import javafx.application.HostServices;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consola de consultas: botões carregam consultas Cypher pré-definidas e funcionais num editor onde o texto
 * pode ser alterado; o botão "Executar" envia o texto ao Neo4j através da aplicação e mostra o resultado.
 * O botão "Abrir no Neo4j Browser" abre o visualizador de grafos do Neo4j com a consulta já preenchida.
 */
public class ConsoleTab extends Tab {

    private static final int MAX_ROWS = 1000;
    /** Limite prático do comprimento de um URL; acima disto a consulta vai só para a área de transferência. */
    private static final int MAX_URL = 6000;

    private final Neo4jService service;
    private final HostServices hostServices;

    private final TextField version = new TextField("v1");
    private final TextField rule = new TextField("R6");
    private final TextField lesson = new TextField("L1");
    private final TextField room = new TextField("");
    private final TextField browserUrl = new TextField("http://localhost:7474");
    private final TextArea editor = new TextArea();
    private final TableView<Map<String, Object>> table = DataTable.create();
    private final Label status = new Label("Escolha uma consulta à esquerda, edite-a se quiser e carregue em Executar.");
    private final ComboBox<String> history = new ComboBox<>();
    private final Button run = new Button("Executar (Ctrl+Enter)");

    public ConsoleTab(Neo4jService service, HostServices hostServices) {
        super("Consola Cypher");
        this.service = service;
        this.hostServices = hostServices;
        setClosable(false);

        version.setPrefColumnCount(5);
        rule.setPrefColumnCount(5);
        lesson.setPrefColumnCount(8);
        room.setPrefColumnCount(10);
        room.setPromptText("nome da sala");
        HBox params = new HBox(8, new Label("Versão:"), version, new Label("Regra:"), rule,
                new Label("Aula:"), lesson, new Label("Sala:"), room);
        params.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label("Estes valores substituem {{version}}, {{rule}}, {{lesson}} e {{room}} ao carregar uma consulta.");
        hint.setWrapText(true);

        VBox menu = new VBox(6, params, hint);
        menu.setPadding(new Insets(8));
        for (Map.Entry<String, List<QueryTemplates.Template>> group : QueryTemplates.groups().entrySet()) {
            VBox buttons = new VBox(4);
            for (QueryTemplates.Template t : group.getValue()) {
                Button b = new Button(t.title());
                b.setMaxWidth(Double.MAX_VALUE);
                b.setWrapText(true);
                b.setAlignment(Pos.CENTER_LEFT);
                b.setOnAction(e -> load(t));
                buttons.getChildren().add(b);
            }
            TitledPane pane = new TitledPane(group.getKey(), buttons);
            pane.setExpanded(group.getKey().startsWith("Viola"));
            menu.getChildren().add(pane);
        }
        ScrollPane menuScroll = new ScrollPane(menu);
        menuScroll.setFitToWidth(true);
        menuScroll.setPrefWidth(340);

        editor.setStyle("-fx-font-family: 'Consolas', 'Monospaced'; -fx-font-size: 13;");
        editor.setPromptText("Escreva ou carregue uma consulta Cypher. Várias instruções separam-se com ';'.");
        editor.setPrefRowCount(12);
        editor.setOnKeyPressed(e -> {
            if (e.isControlDown() && e.getCode() == KeyCode.ENTER) {
                execute();
            }
        });

        run.setDefaultButton(false);
        run.setOnAction(e -> execute());
        Button clear = new Button("Limpar");
        clear.setOnAction(e -> editor.clear());
        Button copy = new Button("Copiar");
        copy.setOnAction(e -> copyToClipboard(editor.getText()));
        Button open = new Button("Abrir no Neo4j Browser");
        open.setOnAction(e -> openBrowser());
        browserUrl.setPrefColumnCount(16);
        history.setPromptText("Histórico");
        history.setPrefWidth(200);
        history.setOnAction(e -> {
            if (history.getValue() != null) {
                editor.setText(history.getValue());
            }
        });
        HBox actions = new HBox(8, run, clear, copy, history, open, new Label("URL:"), browserUrl);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(6, 0, 6, 0));

        VBox top = new VBox(4, editor, actions);
        VBox.setVgrow(editor, Priority.ALWAYS);
        VBox bottom = new VBox(4, table, status);
        VBox.setVgrow(table, Priority.ALWAYS);
        status.setWrapText(true);

        SplitPane right = new SplitPane(top, bottom);
        right.setOrientation(Orientation.VERTICAL);
        right.setDividerPositions(0.45);
        SplitPane main = new SplitPane(menuScroll, right);
        main.setDividerPositions(0.28);
        BorderPane root = new BorderPane(main);
        root.setPadding(new Insets(6));
        setContent(root);
    }

    private void load(QueryTemplates.Template t) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("version", version.getText().trim());
        values.put("rule", rule.getText().trim());
        values.put("lesson", lesson.getText().trim());
        values.put("room", room.getText().trim());
        editor.setText(QueryTemplates.fill(t.cypher(), values));
        status.setText("Consulta carregada: " + t.title() + ". Pode editá-la antes de executar.");
        editor.requestFocus();
    }

    private void execute() {
        String text = editor.getText();
        List<String> statements = QueryTemplates.split(text);
        if (statements.isEmpty()) {
            status.setText("Nada para executar.");
            return;
        }
        long writes = statements.stream().filter(QueryTemplates::writes).count();
        if (writes > 0 && !Ui.confirm("Esta consulta altera a base de dados (" + writes + " de " + statements.size()
                + " instrução(ões)). Continuar?")) {
            return;
        }
        run.setDisable(true);
        status.setText("A executar " + statements.size() + " instrução(ões)…");
        long start = System.nanoTime();
        Ui.run(() -> {
            List<String> counters = new ArrayList<>();
            Neo4jService.ExecResult last = null;
            for (String s : statements) {
                last = service.execute(s, MAX_ROWS);
                counters.add(last.counters());
            }
            return new Object[] {last, counters};
        }, out -> {
            @SuppressWarnings("unchecked")
            List<String> counters = (List<String>) out[1];
            Neo4jService.ExecResult last = (Neo4jService.ExecResult) out[0];
            DataTable.fill(table, last.rows());
            long ms = (System.nanoTime() - start) / 1_000_000;
            status.setText(last.rows().size() + " linha(s)" + (last.truncated() ? " (limitado a " + MAX_ROWS + ")" : "")
                    + " na última instrução; alterações: " + String.join(" | ", counters) + "; " + ms + " ms.");
            remember(text);
            run.setDisable(false);
        }, ex -> {
            run.setDisable(false);
            status.setText("Erro: " + ex.getMessage());
            Ui.error(ex);
        });
    }

    private void remember(String text) {
        history.getItems().remove(text);
        history.getItems().add(0, text);
        if (history.getItems().size() > 20) {
            history.getItems().remove(20, history.getItems().size());
        }
    }

    /**
     * Abre o Neo4j Browser no navegador do sistema com a consulta (a 1.ª instrução do editor) já preenchida;
     * é preciso carregar no botão de execução do Browser. Se o URL ficar demasiado longo, abre-se o Browser
     * vazio e a consulta fica na área de transferência para colar.
     */
    private void openBrowser() {
        List<String> statements = QueryTemplates.split(editor.getText());
        String base = browserUrl.getText().trim().replaceAll("/+$", "");
        String query = statements.isEmpty() ? "" : statements.get(0);
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8).replace("+", "%20");
        String url = base + "/browser/";
        if (!query.isEmpty() && (base + "/browser/?cmd=edit&arg=" + encoded).length() <= MAX_URL) {
            url = base + "/browser/?cmd=edit&arg=" + encoded;
            status.setText("Neo4j Browser aberto com a consulta preenchida; carregue em ▶ para a correr.");
        } else {
            copyToClipboard(query);
            status.setText(query.isEmpty() ? "Neo4j Browser aberto."
                    : "Consulta demasiado longa para o URL: copiada para a área de transferência, cole-a no Browser.");
        }
        hostServices.showDocument(url);
    }

    private static void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
