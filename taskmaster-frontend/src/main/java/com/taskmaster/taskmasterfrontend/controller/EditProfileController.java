package com.taskmaster.taskmasterfrontend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.taskmaster.taskmasterfrontend.util.AppContext;
import com.taskmaster.taskmasterfrontend.util.LanguageManager;
import javafx.application.Platform;
import javafx.fxml.FXML;
import com.taskmaster.taskmasterfrontend.util.SmartDatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Controlador del diálogo de edición del perfil de usuario.
 *
 * <p>Carga los datos actuales del perfil desde el backend al inicializarse
 * y permite modificar el nombre de usuario, el correo electrónico y la fecha
 * de nacimiento. Tras guardar correctamente, actualiza las credenciales en
 * {@link AppContext} y ejecuta el callback registrado.</p>
 *
 * @author Carlos
 */
public class EditProfileController {

    @FXML private TextField usernameField;
    @FXML private TextField emailField;
    @FXML private SmartDatePicker birthDatePicker;
    @FXML private Label errorLabel;

    private Runnable onProfileUpdated;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule());
    private final LanguageManager lm = LanguageManager.getInstance();

    // -------------------------------------------------------------------------
    // Inicialización
    // -------------------------------------------------------------------------

    /**
     * Registra el callback que se ejecutará tras actualizar el perfil correctamente.
     */
    public void setOnProfileUpdated(Runnable callback) {
        this.onProfileUpdated = callback;
    }

    /**
     * Inicializa el diálogo cargando los datos actuales del perfil
     * y configurando el envío con Enter.
     */
    @FXML
    public void initialize() {
        loadProfile();
        usernameField.setOnKeyPressed(e -> {if (e.getCode() == KeyCode.ENTER) handleSave();});
        emailField.setOnKeyPressed(e -> {if (e.getCode() == KeyCode.ENTER) handleSave();});
    }

    // -------------------------------------------------------------------------
    // Acciones
    // -------------------------------------------------------------------------

    /**
     * Obtiene el perfil del usuario autenticado desde el backend y rellena
     * los campos del formulario con los datos recibidos.
     */
    private void loadProfile() {
        Thread t = new Thread(() -> {
            try {
                HttpResponse<String> response = AppContext.getInstance()
                        .getApiService().get("/api/auth/profile");
                if (response.statusCode() == 200) {
                    JsonNode user = objectMapper.readTree(response.body());
                    Platform.runLater(() -> {
                        usernameField.setText(user.get("username").asText());
                        emailField.setText(user.get("email").asText());
                        if (user.has("birthDate") && !user.get("birthDate").isNull()) {
                            try {
                                LocalDate date = LocalDate.parse(
                                        user.get("birthDate").asText().substring(0, 10));
                                birthDatePicker.setValue(date);
                            } catch (Exception ignored) {}
                        }
                    });
                }
            } catch (Exception e) {
                Platform.runLater(() -> showError(lm.get("edit.profile.error.load")));
            }
        }, "edit-profile-load");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Valida los campos del formulario y envía los datos actualizados al backend.
     * El nombre de usuario solo puede contener {@code @} si es el que ya tenía la cuenta.
     * Si la operación es exitosa, actualiza el username en {@link AppContext},
     * refresca las credenciales del servicio API y cierra el diálogo.
     * Si el backend rechaza el guardado, muestra un aviso traducido y el diálogo sigue abierto.
     */
    @FXML
    private void handleSave() {
        String username = usernameField.getText().trim();
        String email = emailField.getText().trim();
        LocalDate birthDate = birthDatePicker.getValue();

        if (username.isEmpty() || email.isEmpty() || birthDate == null) {
            showError(lm.get("edit.profile.error.fields"));
            return;
        }

        // Una cuenta antigua puede conservar su nombre con @
        if (username.contains("@") && !username.equals(AppContext.getInstance().getCurrentUsername())) {
            showError(lm.get("common.error.username.at"));
            return;
        }

        if (birthDate.isAfter(LocalDate.now().minusYears(14))) {
            showError(lm.get("edit.profile.error.age"));
            return;
        }

        hideError();

        Map<String, Object> body = Map.of(
                "username",  username,
                "email",     email,
                "birthDate", birthDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        );

        Thread t = new Thread(() -> {
            try {
                HttpResponse<String> response = AppContext.getInstance()
                        .getApiService().put("/api/auth/profile", body);

                Platform.runLater(() -> {
                    if (response.statusCode() == 200) {
                        try {
                            JsonNode user = objectMapper.readTree(response.body());
                            String newUsername = user.get("username").asText();
                            // Actualizamos el username en AppContext y las credenciales HTTP Basic
                            AppContext.getInstance().setCurrentUsername(newUsername);
                            AppContext.getInstance().getApiService().setCredentials(
                                    newUsername,
                                    AppContext.getInstance().getCurrentPassword()
                            );
                        } catch (Exception ignored) {}

                        if (onProfileUpdated != null) onProfileUpdated.run();
                        closeDialog();
                    } else {
                        showError(lm.get(saveErrorKey(response.statusCode(), response.body())));
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> showError(lm.get("error.connection")));
            }
        }, "edit-profile-save");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Cierra el diálogo sin guardar cambios.
     */
    @FXML
    private void handleCancel() {
        closeDialog();
    }

    // -------------------------------------------------------------------------
    // Métodos privados
    // -------------------------------------------------------------------------

    /**
     * Elige el aviso para un guardado rechazado por el backend, sin mostrar nunca su texto.
     *
     * @param status código HTTP de la respuesta
     * @param body   cuerpo de la respuesta, que puede estar vacío o no ser JSON
     * @return la clave i18n del aviso
     */
    private String saveErrorKey(int status, String body) {
        if (status != 400) return "common.error.save";
        try {
            JsonNode error = objectMapper.readTree(body);
            if (error.path("fields").has("email")) return "error.cuenta.email.invalido";
            // Los literales deben coincidir con los de UserService en el backend
            return switch (error.path("error").asText("")) {
                case "El nombre de usuario ya está en uso" -> "error.cuenta.usuario.en.uso";
                case "El email ya está en uso" -> "error.cuenta.email.en.uso";
                case "El nombre de usuario no puede contener @" -> "common.error.username.at";
                default -> "common.error.save";
            };
        } catch (Exception e) {
            return "common.error.save";
        }
    }

    /**
     * Muestra un mensaje de error en la etiqueta de error del formulario.
     */
    private void showError(String msg) {
        errorLabel.setText(msg);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    /**
     * Oculta la etiqueta de error del formulario.
     */
    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private void closeDialog() {
        ((Stage) usernameField.getScene().getWindow()).close();
    }
}
