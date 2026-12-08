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
import javafx.scene.control.TabPane;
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
    private final GraphView graphView = new GraphView();
    private final Tab tableTab = new Tab("Tabela");
    private final Tab graphTab = new Tab("Grafo");
    private final TabPane results = new TabPane(tableTab, graphTab);
    private final Label status = new Label("Escolha uma consulta à esquerda, edite-a se quiser e carregue em Executar.");
    private final ComboBox<String> history = new ComboBox<>();
    private final Button run = new Button("Executar (Ctrl+Enter)");

    public ConsoleTab(Neo4jService service, HostServices hostServices) {
        super("Consola Cypher");
        this.service = service;
        this.hostServices = hostServices;
        setClosable(false);

        results.getStyleClass().add("result-tabs");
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
        Button open = new Button("Abrir no visualizador do Neo4j");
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
        tableTab.setContent(table);
        tableTab.setClosable(false);
        graphTab.setContent(graphView);
        graphTab.setClosable(false);
        graphView.setOnSelect(n -> status.setText("Nó " + n.labels() + " " + n.props().replace("\n", " | ")));
        VBox bottom = new VBox(4, results, status);
        VBox.setVgrow(results, Priority.ALWAYS);
        status.setWrapText(true);

        SplitPane right = new SplitPane(top, bottom);
        right.setOrientation(Orientation.VERTICAL);
        right.setDividerPositions(0.45);
        SplitPane main = new SplitPane(menuScroll, right);
        main.setDividerPositions(0.40);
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
            Neo4jService.GraphData graph = last.graph();
            graphView.setGraph(graph);
            results.getSelectionModel().select(graph.isEmpty() ? tableTab : graphTab);
            long ms = (System.nanoTime() - start) / 1_000_000;
            status.setText((graph.isEmpty() ? "" : "Grafo: " + graph.nodes().size() + " nós, " + graph.edges().size()
                    + " relações (clique num nó para ver as propriedades; duplo clique reajusta). ")
                    + last.rows().size() + " linha(s)" + (last.truncated() ? " (limitado a " + MAX_ROWS + ")" : "")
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
     * Envia a primeira instrução do editor para o visualizador do Neo4j. A consulta é sempre copiada para a
     * área de transferência. Se o Neo4j Browser clássico responder no endereço indicado, abre-se no navegador
     * com a consulta preenchida (?cmd=edit&arg=). No Neo4j Desktop 2.x esse endereço normalmente não existe:
     * o visualizador é a ferramenta Query, onde basta colar a consulta (Ctrl+V) e executar.
     */
    private void openBrowser() {
        List<String> statements = QueryTemplates.split(editor.getText());
        if (statements.isEmpty()) {
            status.setText("Escreva ou carregue primeiro uma consulta.");
            return;
        }
        String query = statements.get(0);
        copyToClipboard(query);
        String base = browserUrl.getText().trim().replaceAll("/+$", "");
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8).replace("+", "%20");
        String url = base + "/browser/?cmd=edit&arg=" + encoded;
        if (reachable(base) && url.length() <= MAX_URL) {
            hostServices.showDocument(url);
            status.setText("Neo4j Browser aberto com a consulta preenchida; carregue em ▶ para a correr.");
        } else {
            status.setText("Consulta copiada. No Neo4j Desktop abra a instância → Connect → Query, "
                    + "cole (Ctrl+V) e execute; os caminhos e relações devolvidos aparecem como grafo.");
            Ui.info("Consulta copiada para a área de transferência.\n\nNo Neo4j Desktop: instância → Connect → Query, "
                    + "cole a consulta (Ctrl+V) e carregue em executar. O grafo é desenhado quando a consulta devolve "
                    + "caminhos ou relações (grupo \"Visualização (grafo)\").");
        }
    }

    /** Verifica se há algo a responder no servidor e porta do endereço (500 ms). */
    private static boolean reachable(String base) {
        try {
            java.net.URI uri = java.net.URI.create(base);
            int port = uri.getPort() > 0 ? uri.getPort() : ("https".equals(uri.getScheme()) ? 443 : 80);
            try (java.net.Socket socket = new java.net.Socket()) {
                socket.connect(new java.net.InetSocketAddress(uri.getHost(), port), 500);
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
    public void applyTheme(boolean dark) {
        graphView.setDark(dark);
    }
}