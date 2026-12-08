package com.example.ads;

import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.Region;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import java.util.Collection;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Utilitários de interface: execução em segundo plano e caixas de diálogo. */
public final class Ui {
    private Ui() {}
    private static final ObservableList<Image> ICONS = FXCollections.observableArrayList();

    /** Executa a consulta fora da thread da interface e devolve o resultado na thread da interface. */
    public static <T> void run(Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(e -> onSuccess.accept(task.getValue()));
        task.setOnFailed(e -> onError.accept(task.getException()));
        Thread thread = new Thread(task, "neo4j-worker");
        thread.setDaemon(true);
        thread.start();
    }

    public static void error(Throwable ex) {
        String message = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
        alert.setHeaderText("Ocorreu um erro");
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        applyIcons(alert);
        alert.showAndWait();
    }

    public static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        alert.setHeaderText(null);
        applyIcons(alert);
        alert.showAndWait();
    }

    public static boolean confirm(String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText("Confirmar");
        applyIcons(alert);
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    public static void setIcons(Collection<Image> icons) {
        ICONS.setAll(icons);
    }

    private static void applyIcons(Alert alert) {
        Stage stage = (Stage) alert.getDialogPane().getScene().getWindow();
        stage.getIcons().setAll(ICONS);
    }
}
