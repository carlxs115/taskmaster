package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.ProjectRepository;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Servicio que gestiona la lógica de negocio de los proyectos.
 *
 * <p>Implementa el ciclo de vida completo de un proyecto: creación, edición,
 * borrado lógico (soft delete), restauración desde la papelera y eliminación
 * definitiva. Todos los eventos relevantes quedan registrados en el historial
 * de actividad mediante {@link ActivityLogService}.</p>
 *
 * @author Carlos
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final UserService userService;
    private final ActivityLogService activityLogService;
    private final TaskRepository taskRepository;

    // -------------------------------------------------------------------------
    // Lectura
    // -------------------------------------------------------------------------

    /**
     * Devuelve todos los proyectos activos (no eliminados) de un usuario.
     */
    public List<Project> getProjectByUser(Long userId) {
        return projectRepository.findByUserIdAndDeletedFalse(userId);
    }

    /**
     * Devuelve los proyectos en la papelera de un usuario.
     */
    public List<Project> getDeletedProjectsByUser(Long userId) {
        return projectRepository.findByUserIdAndDeletedTrue(userId);
    }

    /**
     * Busca un proyecto activo por su identificador, validando que pertenece al usuario.
     * Se usa también como guard en TaskService para validar acceso antes de operar.
     *
     * @throws ResourceNotFoundException si no existe, está eliminado o no pertenece al usuario
     */
    public Project getProjectByIdAndUser(Long projectId, Long userId) {
        return projectRepository.findById(projectId)
                .filter(p -> p.getUser().getId().equals(userId) && !p.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado"));
    }

    /**
     * Busca un proyecto de la papelera del usuario. Si no existe, es de otro usuario
     * o está activo, responde igual, para no revelar qué identificadores existen.
     *
     * @throws ResourceNotFoundException si no existe, no pertenece al usuario o no está en la papelera
     */
    private Project getTrashedProjectByIdAndUser(Long projectId, Long userId) {
        return projectRepository.findById(projectId)
                .filter(p -> p.getUser().getId().equals(userId) && p.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("Proyecto no encontrado en la papelera"));
    }

    // -------------------------------------------------------------------------
    // Escritura
    // -------------------------------------------------------------------------

    /**
     * Crea un nuevo proyecto para un usuario y registra el evento en el historial.
     *
     * @param description descripción opcional
     * @param status      estado inicial; si es {@code null} se usa {@code TODO}
     * @param priority    prioridad inicial; si es {@code null} se usa {@code MEDIUM}
     * @param estimatedDuration duración estimada en horas; opcional
     * @param userId      identificador del usuario propietario
     */
    @Transactional
    public Project createProject(String name, String description, TaskCategory category,
                                 TaskStatus status, TaskPriority priority,
                                 BigDecimal estimatedDuration, Long userId) {

        User user = userService.findById(userId);

        Project project = Project.builder()
                .name(name)
                .description(description)
                .category(category)
                .status(status != null ? status : TaskStatus.TODO)
                .priority(priority != null ? priority : TaskPriority.MEDIUM)
                .estimatedDuration(estimatedDuration)
                .user(user)
                .deleted(false)
                .build();

        Project saved = projectRepository.save(project);

        activityLogService.log(
                userId, ActionType.PROJECT_CREATED, "PROJECT", saved.getId(), saved.getName()
        );

        return saved;
    }

    /**
     * Actualiza los datos de un proyecto y registra el evento en el historial.
     *
     * <p>Si el estado cambia, se registra {@code PROJECT_STATUS_CHANGED} con los
     * valores anterior y nuevo. En cualquier otro caso se registra {@code PROJECT_EDITED}.</p>
     *
     * <p><b>Regla de negocio:</b> no se puede marcar un proyecto como {@code DONE} si tiene tareas pendientes.</p>
     *
     * @param estimatedDuration nueva duración estimada en horas; {@code null} para eliminarla
     * @param userId      identificador del usuario propietario
     * @throws BusinessException si se intenta completar un proyecto con tareas pendientes
     */
    @Transactional
    public Project updateProject(Long projectId, String name, String description, TaskCategory category,
                                 TaskStatus status, TaskPriority priority,
                                 BigDecimal estimatedDuration, Long userId) {

        Project project = getProjectByIdAndUser(projectId, userId);
        TaskStatus oldStatus = project.getStatus();

        // Regla de negocio: no se puede completar un proyecto con tareas pendientes
        if (status == TaskStatus.DONE && oldStatus != TaskStatus.DONE) {
            boolean hasPendingTasks = taskRepository
                    .existsByProjectIdAndStatusNotInAndDeletedFalse(
                            projectId, List.of(TaskStatus.DONE, TaskStatus.CANCELLED));
            if (hasPendingTasks) {
                throw new BusinessException("No puedes completar este proyecto porque tiene tareas pendientes");
            }
        }

        project.setName(name);
        project.setDescription(description);
        project.setCategory(category);
        project.setStatus(status);
        project.setPriority(priority);
        project.setEstimatedDuration(estimatedDuration);

        Project saved = projectRepository.save(project);

        if (oldStatus != null && status != null && !oldStatus.equals(status)) {
            activityLogService.log(userId, ActionType.PROJECT_STATUS_CHANGED, "PROJECT", saved.getId(),
                    saved.getName(), oldStatus.name(), status.name());
        } else {
            activityLogService.log(userId, ActionType.PROJECT_EDITED, "PROJECT",
                    saved.getId(), saved.getName());
        }

        return saved;
    }

    /**
     * Envía un proyecto a la papelera (soft delete).
     * El proyecto no se elimina físicamente: se marca como eliminado con la fecha actual.
     *
     * @param userId    identificador del usuario propietario
     */
    @Transactional
    public void deleteProject(Long projectId, Long userId) {
        Project project = getProjectByIdAndUser(projectId, userId);

        project.setDeleted(true);
        project.setDeletedAt(LocalDateTime.now());
        projectRepository.save(project);

        activityLogService.log(userId, ActionType.PROJECT_DELETED, "PROJECT", projectId, project.getName());
    }

    /**
     * Restaura un proyecto desde la papelera, limpiando su fecha de eliminación.
     *
     * @param userId    identificador del usuario propietario
     * @throws ResourceNotFoundException si el proyecto no está en la papelera del usuario
     */
    @Transactional
    public Project restoreProject(Long projectId, Long userId) {
        Project project = getTrashedProjectByIdAndUser(projectId, userId);

        project.setDeleted(false);
        project.setDeletedAt(null);
        Project saved = projectRepository.save(project);

        activityLogService.log(project.getUser().getId(), ActionType.PROJECT_RESTORED,
                "PROJECT", saved.getId(), saved.getName());

        return saved;
    }

    /**
     * Elimina definitivamente un proyecto de la papelera del usuario, con sus tareas.
     * Usado desde {@code DELETE /api/projects/{id}/permanent}.
     *
     * @param userId    identificador del usuario propietario (también para registrar el evento)
     * @throws ResourceNotFoundException si el proyecto no existe, no es del usuario o no está en la papelera
     */
    @Transactional
    public void deletePermanently(Long projectId, Long userId) {
        Project project = getTrashedProjectByIdAndUser(projectId, userId);

        String name = project.getName(); // capturamos el nombre antes de borrar
        projectRepository.delete(project);

        // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
        // tareas borradas antes de que su id se reutilice
        taskRepository.deleteOrphanTaskReferences();

        activityLogService.log(userId, ActionType.PROJECT_PERMANENTLY_DELETED, "PROJECT", projectId, name);
    }

    /**
     * Elimina físicamente los proyectos en papelera cuya antigüedad supera
     * el periodo de retención. Llamado por {@link com.taskmaster.taskmasterbackend.TrashScheduler}.
     *
     * @param retentionDays días de retención configurados en {@link com.taskmaster.taskmasterbackend.model.UserSettings}
     */
    @Transactional
    public void purgeExpiredProjects(Long userId, int retentionDays) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);

        // Filtramos por userId además de por fecha para no afectar a otros usuarios
        List<Project> expired = projectRepository.findByUserIdAndDeletedTrueAndDeletedAtBefore(userId, cutoff);

        if (!expired.isEmpty()) {
            log.info("Purgando {} proyectos expirados del usuario {} (retención: {} días)",
                    expired.size(), userId, retentionDays);
            projectRepository.deleteAll(expired);

            // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
            // tareas borradas antes de que su id se reutilice
            taskRepository.deleteOrphanTaskReferences();
        }
    }

    /**
     * Elimina definitivamente todos los proyectos en la papelera del usuario.
     */
    @Transactional
    public void emptyTrash(Long userId) {
        List<Project> deleted = getDeletedProjectsByUser(userId);

        projectRepository.deleteAll(deleted);

        // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
        // tareas borradas antes de que su id se reutilice
        taskRepository.deleteOrphanTaskReferences();

        for (Project project : deleted) {
            activityLogService.log(userId, ActionType.PROJECT_PERMANENTLY_DELETED,
                    "PROJECT", project.getId(), project.getName());
        }
    }
}