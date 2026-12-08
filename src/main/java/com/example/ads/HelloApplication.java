package com.example.ads;

import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.scene.image.Image;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Janela principal: ligação ao Neo4j e seis separadores (violações, regras, salas, pedidos, métricas e consola Cypher). */
public class HelloApplication extends Application {

    private final Neo4jService service = new Neo4jService();

    @Override
    public void start(Stage stage) {
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());
        TextField uri = new TextField("neo4j://127.0.0.1:7687");
        uri.setPrefColumnCount(18);
        TextField user = new TextField("neo4j");
        user.setPrefColumnCount(8);
        PasswordField password = new PasswordField();
        password.setPromptText("palavra-passe");
        TextField database = new TextField("neo4j");
        database.setPrefColumnCount(8);
        Button connect = new Button("Ligar");
        Label status = new Label("Sem ligação");
        ToggleButton dark = new ToggleButton("Modo Escuro", new FontIcon("mdi2w-weather-night"));

        HBox top = new HBox(8, new Label("URI:"), uri, new Label("Utilizador:"), user,
                new Label("Palavra-passe:"), password, new Label("Base de dados:"), database, connect, status, dark);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(10));
        top.getStyleClass().add("top-bar");

        ConsoleTab console = new ConsoleTab(service, getHostServices());
        dark.setOnAction(e -> {
            Application.setUserAgentStylesheet(
                    (dark.isSelected() ? new PrimerDark() : new PrimerLight()).getUserAgentStylesheet());
            console.applyTheme(dark.isSelected());
        });
        List<Tab> tabList = List.of(new ViolationsTab(service), new RulesTab(service),
                new AllocationTab(service), new RequestsTab(service), new MetricsTab(service),
                console);
        TabPane tabs = new TabPane();
        tabs.getTabs().addAll(tabList);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setDisable(true);
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, tab) -> {
            if (tab instanceof Refreshable r && !tabs.isDisabled()) {
                r.refresh();
            }
        });

        connect.setOnAction(e -> {
            connect.setDisable(true);
            status.setText("A ligar…");
            Ui.run(() -> {
                service.connect(uri.getText().trim(), user.getText().trim(), password.getText(), database.getText().trim());
                return service.summary();
            }, rows -> {
                Map<String, Object> s = rows.get(0);
                status.setText("Ligado: " + s.get("lessons") + " aulas, " + s.get("rooms") + " salas, "
                        + s.get("violations") + " violações, " + s.get("requests") + " pedidos");
                connect.setDisable(false);
                tabs.setDisable(false);
                for (Tab tab : tabList) {
                    if (tab instanceof Refreshable r) {
                        r.refresh();
                    }
                }
            }, ex -> {
                connect.setDisable(false);
                status.setText("Falha na ligação");
                Ui.error(ex);
            });
        });

        BorderPane root = new BorderPane(tabs);
        root.setTop(top);
        stage.setTitle("ISCTE – Gestão de Horários");
        stage.getIcons().add(new Image(Objects.requireNonNull(getClass().getResourceAsStream("icon-256.png"))));
        Ui.setIcons(stage.getIcons());
        Scene scene = new Scene(root, 1180, 740);
        scene.getStylesheets().add(HelloApplication.class.getResource("style.css").toExternalForm());
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> service.close());
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
