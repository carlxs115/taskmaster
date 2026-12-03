package com.taskmaster.taskmasterbackend.dto.response;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * DTO de respuesta con las estadísticas de actividad del usuario.
 *
 * <p>Los valores se calculan en tiempo real en {@code UserService.getStats},
 * consultando directamente los contadores en base de datos sin necesidad
 * de una entidad de estadísticas persistida.</p>
 *
 * @author Carlos
 */
@Data
@Builder
public class UserStatsResponse {

    /** Número total de tareas activas del usuario: no eliminadas y sin proyecto en la papelera. */
    private long totalTasks;

    /** Número de tareas en estado {@code DONE}. */
    private long completedTasks;

    /** Número de tareas en estado {@code TODO} (pendientes de iniciar). */
    private long pendingTasks;

    /** Número de tareas en estado {@code IN_PROGRESS}. */
    private long inProgressTasks;

    /** Número de tareas en estado {@code CANCELLED}. */
    private long cancelledTasks;

    /** Número total de proyectos activos del usuario (no eliminados). */
    private long totalProjects;

    /**
     * Porcentaje de tareas completadas sobre el total (0-100).
     * Devuelve {@code 0} cuando {@code totalTasks} es 0 para evitar
     * división por cero.
     */
    private int completionRate;

    /** Tareas activas terminadas (DONE o SUBMITTED) con duración estimada: la base de la desviación. */
    private long estimatedTaskCount;

    /** Suma de la duración estimada de esas tareas, en horas, con 2 decimales. */
    private BigDecimal estimatedHours;

    /** Suma de las horas registradas (WorkLog) en esas mismas tareas, con 2 decimales. */
    private BigDecimal loggedHours;

    /** loggedHours − estimatedHours: positivo si se ha trabajado más de lo estimado. */
    private BigDecimal deviationHours;

    /** deviationHours sobre estimatedHours en % (entero, half-up); null si no hay horas estimadas. */
    private Integer deviationPercent;
}