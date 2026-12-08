package com.taskmaster.taskmasterbackend.model.enums;

/**
 * Enumeración de los tipos de acción registrables en el historial de actividad.
 *
 * <p>Cubre todas las operaciones relevantes sobre tareas, subtareas,
 * proyectos, perfil de usuario y autenticación.</p>
 *
 * @author Carlos
 */
public enum ActionType {
    // ── Tareas ────────────────────────────────────────────────────────────────
    TASK_CREATED,
    TASK_EDITED,
    /** Tarea enviada a la papelera. */
    TASK_DELETED,
    TASK_PERMANENTLY_DELETED,
    TASK_RESTORED,
    TASK_STATUS_CHANGED,

    // ── Dependencias ──────────────────────────────────────────────────────────
    DEPENDENCY_ADDED,
    DEPENDENCY_REMOVED,

    // ── Subtareas ─────────────────────────────────────────────────────────────
    SUBTASK_CREATED,
    SUBTASK_EDITED,
    SUBTASK_DELETED,

    // ── Proyectos ─────────────────────────────────────────────────────────────
    PROJECT_CREATED,
    PROJECT_EDITED,
    /** Proyecto enviado a la papelera. */
    PROJECT_DELETED,
    PROJECT_PERMANENTLY_DELETED,
    PROJECT_RESTORED,
    PROJECT_STATUS_CHANGED,

    // ── Perfil ────────────────────────────────────────────────────────────────
    PROFILE_UPDATED,
    PASSWORD_CHANGED,

    // ── Autenticación ─────────────────────────────────────────────────────────
    LOGIN,
    LOGOUT
}
