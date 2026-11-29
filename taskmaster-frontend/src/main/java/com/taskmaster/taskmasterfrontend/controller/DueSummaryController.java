package com.taskmaster.taskmasterfrontend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskmaster.taskmasterfrontend.util.DateFormatManager;
import com.taskmaster.taskmasterfrontend.util.LanguageManager;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Controlador de la ventana de resumen de vencimientos que se muestra al iniciar sesión.
 *
 * <p>Recibe la lista de tareas vencidas o próximas a vencer que devuelve el backend, las reparte
 * en tres grupos (vencidas, de hoy y de los próximos días) y pinta una fila por tarea. Al pulsar
 * una fila se cierra la ventana y se avisa al controlador padre mediante un callback, sin
 * acoplamiento directo.</p>
 *
 * @author Carlos
 */
public class DueSummaryController {

    @FXML private VBox groupsContainer;

    private final LanguageManager lm = LanguageManager.getInstance();

    // Callback que abre el detalle de la tarea pulsada en el MainController
    private Consumer<JsonNode> onOpenTask;

    /**
     * Rellena la ventana con las tareas recibidas, ya ordenadas por el backend.
     *
     * @param tasks      array JSON de tareas del resumen de vencimientos
     * @param onOpenTask callback que se invoca con la tarea pulsada, tras cerrar la ventana
     */
    public void initData(JsonNode tasks, Consumer<JsonNode> onOpenTask) {
        this.onOpenTask = onOpenTask;

        LocalDate today = LocalDate.now();
        List<JsonNode> overdue = new ArrayList<>();
        List<JsonNode> dueToday = new ArrayList<>();
        List<JsonNode> soon = new ArrayList<>();

        for (JsonNode task : tasks) {
            LocalDate due = parseDueDate(task);
            if (due.isBefore(today)) {
                overdue.add(task);
            } else if (due.isEqual(today)) {
                dueToday.add(task);
            } else {
                // El backend ya acota a hoy + 3 días
                soon.add(task);
            }
        }

        addGroup("due.summary.group.overdue", overdue, true);
        addGroup("due.summary.group.today", dueToday, false);
        addGroup("due.summary.group.soon", soon, false);
    }

    /**
     * Añade un grupo (cabecera y una fila por tarea); si no hay tareas no añade nada.
     *
     * @param key     clave i18n de la cabecera del grupo, con el número de tareas como {0}
     * @param tasks   tareas del grupo, en el orden recibido
     * @param overdue {@code true} si el grupo es el de vencidas, que se pinta con el color de urgencia
     */
    private void addGroup(String key, List<JsonNode> tasks, boolean overdue) {
        if (tasks.isEmpty()) return;

        Label title = new Label(MessageFormat.format(lm.get(key), tasks.size()));
        title.getStyleClass().add("due-summary-group-title");
        if (overdue) title.getStyleClass().add("due-summary-group-overdue");

        VBox group = new VBox(4, title);
        for (JsonNode task : tasks) {
            group.getChildren().add(buildRow(task, overdue));
        }
        groupsContainer.getChildren().add(group);
    }

    /**
     * Construye la fila de una tarea: título y proyecto (o categoría) a la izquierda y fecha límite a la derecha.
     *
     * @param task    nodo JSON de la tarea
     * @param overdue {@code true} si la fecha va en el color de urgencia
     * @return fila pulsable
     */
    private HBox buildRow(JsonNode task, boolean overdue) {
        Label title = new Label(task.path("title").asText(""));
        title.getStyleClass().add("due-summary-task-title");

        // Proyecto si lo hay; si no, la categoría traducida de la tarea personal
        String context = task.hasNonNull("projectName")
                ? task.get("projectName").asText()
                : lm.get("category." + task.path("category").asText());
        Label meta = new Label(context);
        meta.getStyleClass().add("due-summary-meta");

        VBox texts = new VBox(2, title, meta);

        Label date = new Label(DateFormatManager.getInstance().format(parseDueDate(task)));
        date.getStyleClass().add("due-summary-meta");
        if (overdue) date.getStyleClass().add("due-summary-date-overdue");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(10, texts, spacer, date);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("due-summary-row");
        row.setOnMouseClicked(e -> {
            close();
            if (onOpenTask != null) onOpenTask.accept(task);
        });
        return row;
    }

    /** Lee la fecha límite ({@code AAAA-MM-DD}) de un nodo de tarea. */
    private static LocalDate parseDueDate(JsonNode task) {
        return LocalDate.parse(task.get("dueDate").asText().substring(0, 10));
    }

    /** Cierra la ventana sin más. */
    @FXML
    private void handleClose() {
        close();
    }

    private void close() {
        groupsContainer.getScene().getWindow().hide();
    }
}
