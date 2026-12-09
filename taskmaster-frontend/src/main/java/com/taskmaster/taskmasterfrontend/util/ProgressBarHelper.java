package com.taskmaster.taskmasterfrontend.util;

import javafx.scene.layout.Region;

/**
 * Utilidad para las barras de progreso hechas a mano (un fondo con un relleno
 * dentro), compartida por el perfil, el inicio, el detalle de proyecto y las
 * subtareas de una tarea.
 *
 * @author Carlos
 */
public final class ProgressBarHelper {

    /** Clase de utilidad, no instanciable. */
    private ProgressBarHelper() {}

    /**
     * Fija el ancho del relleno al porcentaje indicado del ancho del fondo y lo
     * mantiene al redimensionar. Se puede llamar en cada render: el nuevo enlace
     * sustituye al anterior.
     *
     * @param track   fondo de la barra, contenedor del relleno
     * @param fill    relleno de la barra
     * @param percent porcentaje de 0 a 100; los valores fuera de rango se recortan
     */
    public static void bindFill(Region track, Region fill, double percent) {
        double fraction = Math.max(0, Math.min(percent, 100)) / 100.0;
        // Sin limitar maxWidth, el StackPane del fondo estira el relleno a todo el ancho e ignora prefWidth
        fill.setMaxWidth(Region.USE_PREF_SIZE);
        fill.prefWidthProperty().bind(track.widthProperty().multiply(fraction));
    }
}
