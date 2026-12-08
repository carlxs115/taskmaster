package com.taskmaster.taskmasterbackend.dto.response;

/**
 * DTO de respuesta con los elementos creados por una importación de datos.
 *
 * @param tasks        tareas creadas, subtareas incluidas
 * @author Carlos
 */
public record ImportResultResponse(int projects, int tasks, int workLogs, int dependencies) {
}
