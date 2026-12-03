package com.taskmaster.taskmasterfrontend.util;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;

/**
 * Utilidades para diálogos de JavaFX.
 *
 * <p>Los textos de {@code ButtonType.OK} y {@code ButtonType.CANCEL} los resuelve JavaFX
 * una sola vez, con el locale por defecto, así que no siguen el idioma elegido en la
 * aplicación. Esta clase les pone el texto del idioma actual.</p>
 */
public final class DialogUtil {

    private DialogUtil() {
    }

    /**
     * Pone a los botones OK y Cancelar del diálogo el texto del idioma actual.
     * Si el diálogo no tiene alguno de los dos botones, se ignora.
     * Hay que llamarlo antes de {@code showAndWait()}.
     */
    public static void localizeButtons(Dialog<?> dialog) {
        LanguageManager lm = LanguageManager.getInstance();
        localizeButton(dialog, ButtonType.OK, lm.get("common.ok"));
        localizeButton(dialog, ButtonType.CANCEL, lm.get("common.cancel"));
    }

    private static void localizeButton(Dialog<?> dialog, ButtonType type, String text) {
        Node node = dialog.getDialogPane().lookupButton(type);
        if (node instanceof Button button) {
            button.setText(text);
        }
    }
}
