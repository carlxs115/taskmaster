package com.taskmaster.taskmasterbackend.dto.response;

import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;

import java.time.LocalDate;

/**
 * DTO de respuesta con una tarea del resumen de vencimientos que se muestra al iniciar sesión.
 *
 * @param id          identificador de la tarea
 * @param title       título de la tarea
 * @param dueDate     fecha límite de la tarea
 * @param status      estado actual de la tarea
 * @param priority    prioridad de la tarea
 * @param category    categoría de la tarea
 * @param projectId   identificador del proyecto, o {@code null} en una tarea sin proyecto
 * @param projectName nombre del proyecto, o {@code null} en una tarea sin proyecto
 * @author Carlos
 */
public record DueTaskResponse(
        Long id,
        String title,
        LocalDate dueDate,
        TaskStatus status,
        TaskPriority priority,
        TaskCategory category,
        Long projectId,
        String projectName
) {
}
