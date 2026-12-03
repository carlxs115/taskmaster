package com.taskmaster.taskmasterbackend.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * DTO para duplicar una tarea ({@code POST /api/tasks/{id}/duplicate}).
 *
 * <p>El cuerpo es opcional. El backend no localiza textos, así que el sufijo
 * que se añade al título de la copia lo envía el frontend en el idioma del
 * usuario. Sin sufijo, la copia conserva el título original.</p>
 *
 * @author Carlos
 */
@Data
public class DuplicateTaskRequest {

    /** Sufijo localizado que el frontend añade al título de la copia (p. ej. «(copia)»). Opcional. */
    @Size(max = 50, message = "El sufijo del título no puede superar los 50 caracteres")
    private String titleSuffix;
}
