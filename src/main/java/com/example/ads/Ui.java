package com.example.ads;

import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.Region;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Utilitários de interface: execução em segundo plano e caixas de diálogo. */
public final class Ui {
    private Ui() {}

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
        alert.showAndWait();
    }

    public static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        alert.setHeaderText(null);
        alert.showAndWait();
    }

    public static boolean confirm(String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText("Confirmar");
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }
}
