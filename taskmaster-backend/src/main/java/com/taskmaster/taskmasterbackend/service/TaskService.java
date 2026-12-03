package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.CalendarTaskDTO;
import com.taskmaster.taskmasterbackend.dto.response.DueTaskResponse;
import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Servicio que gestiona la lógica de negocio de las tareas.
 *
 * <p>Implementa el ciclo de vida completo de una tarea: creación, edición,
 * cambio de estado, borrado lógico (soft delete), restauración y eliminación
 * definitiva. Gestiona también las subtareas de forma recursiva y las relaciones
 * de dependencia entre tareas.</p>
 *
 * <p><b>Reglas de negocio principales:</b></p>
 * <ul>
 *   <li>No se puede marcar una tarea como {@code DONE} si tiene subtareas pendientes.</li>
 *   <li>No se puede iniciar ({@code IN_PROGRESS}) una tarea si tiene dependencias
 *       sin completar.</li>
 *   <li>Las dependencias no pueden formar ciclos.</li>
 * </ul>
 *
 * @author Carlos
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TaskService {

    private final TaskRepository taskRepository;
    private final ProjectService projectService;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;

    // Formato de fecha para mostrar en el historial de actividad
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // -------------------------------------------------------------------------
    // Lectura
    // -------------------------------------------------------------------------

    /**
     * Devuelve las tareas personales raíz activas de un usuario
     * (sin proyecto ni tarea padre).
     *
     * @param userId identificador del usuario
     * @return lista de tareas personales activas
     */
    public List<Task> getPersonalTasks(Long userId) {
        return taskRepository.findByUserIdAndProjectIsNullAndParentTaskIsNullAndDeletedFalse(userId);
    }

    /**
     * Devuelve las tareas raíz activas de un proyecto,
     * validando previamente que el proyecto pertenece al usuario.
     *
     * @param projectId identificador del proyecto
     * @param userId    identificador del usuario
     * @return lista de tareas raíz activas del proyecto
     */
    public List<Task> getTasksByProject(Long projectId, Long userId) {

        // Validamos que el proyecto existe y pertenece al usuario antes de devolver sus tareas
        projectService.getProjectByIdAndUser(projectId, userId);
        return taskRepository.findByProjectIdAndParentTaskIsNullAndDeletedFalse(projectId);
    }

    /**
     * Devuelve las subtareas activas de una tarea padre.
     *
     * @param parentTaskId identificador de la tarea padre
     * @return lista de subtareas activas
     */
    public List<Task> getSubTasks(Long parentTaskId) {
        return taskRepository.findByParentTaskIdAndDeletedFalse(parentTaskId);
    }

    /**
     * Devuelve todas las tareas en la papelera del usuario,
     * combinando tareas de proyectos y tareas personales.
     *
     * @param userId identificador del usuario
     * @return lista combinada de todas las tareas eliminadas
     */
    public List<Task> getDeletedTasksByUser(Long userId) {

        // Obtenemos por separado las tareas de proyectos y las personales,
        // luego las unimos en una sola lista para devolverlas juntas
        List<Task> projectTasks  = taskRepository.findByProjectUserIdAndDeletedTrue(userId);
        List<Task> personalTasks = taskRepository.findByUserIdAndProjectIsNullAndDeletedTrue(userId);

        List<Task> all = new ArrayList<>(projectTasks);
        all.addAll(personalTasks);
        return all;
    }

    /**
     * Devuelve las tareas activas de un proyecto filtradas por estado.
     *
     * @param projectId identificador del proyecto
     * @param status    estado por el que filtrar
     * @param userId    identificador del usuario
     * @return lista de tareas activas con ese estado
     */
    public List<Task> getTasksByStatus(Long projectId, TaskStatus status, Long userId) {
        projectService.getProjectByIdAndUser(projectId, userId);
        return taskRepository.findByProjectIdAndStatusAndDeletedFalse(projectId, status);
    }

    /**
     * Devuelve las tareas activas de un proyecto filtradas por prioridad.
     *
     * @param projectId identificador del proyecto
     * @param priority  prioridad por la que filtrar
     * @param userId    identificador del usuario
     * @return lista de tareas activas con esa prioridad
     */
    public List<Task> getTasksByPriority(Long projectId, TaskPriority priority, Long userId) {
        projectService.getProjectByIdAndUser(projectId, userId);
        return taskRepository.findByProjectIdAndPriorityAndDeletedFalse(projectId, priority);
    }

    /**
     * Devuelve las tareas personales raíz activas de un usuario filtradas por categoría.
     *
     * @param category categoría por la que filtrar
     * @param userId   identificador del usuario
     * @return lista de tareas activas con esa categoría
     */
    public List<Task> getTasksByCategory(TaskCategory category, Long userId) {
        return taskRepository.findByUserIdAndCategoryAndProjectIsNullAndParentTaskIsNullAndDeletedFalse(userId, category);
    }

    /**
     * Devuelve las tareas activas del usuario con {@code dueDate} en el mes indicado.
     * Solo incluye tareas raíz: excluye subtareas, tareas borradas y tareas de proyectos en la papelera.
     *
     * @param userId identificador del usuario
     * @param year   año del mes a consultar
     * @param month  mes a consultar (1-12)
     * @return lista de DTOs con los datos necesarios para el calendario
     */
    public List<CalendarTaskDTO> getTasksForCalendar(Long userId, int year, int month) {

        // Calculamos el primer y último día del mes para acotar la consulta
        LocalDate startDate = LocalDate.of(year, month, 1);
        LocalDate endDate   = startDate.withDayOfMonth(startDate.lengthOfMonth());

        return taskRepository
                .findActiveRootTasksForCalendar(userId, startDate, endDate)
                .stream()
                // Convertimos cada Task a un DTO ligero con solo los campos del calendario
                .map(t -> new CalendarTaskDTO(
                        t.getId(),
                        t.getTitle(),
                        t.getDueDate(),
                        t.getStatus(),
                        t.getPriority()
                ))
                .toList();
    }

    /** Días hacia delante que cubre el resumen de vencimientos; el mismo umbral que la
     *  alerta de proximidad del frontend (MainController#computeDueDateInfo). */
    static final int DUE_SOON_DAYS = 3;

    /** Longitud máxima del título: la de tasks.title (@Column por defecto, varchar(255) en V1). */
    static final int MAX_TITLE_LENGTH = 255;

    /** Estados que no cuentan como pendientes en el resumen de vencimientos. */
    private static final List<TaskStatus> CLOSED_STATUSES = List.of(TaskStatus.DONE, TaskStatus.CANCELLED);

    /**
     * Devuelve las tareas raíz activas del usuario vencidas o que vencen en los próximos
     * {@value #DUE_SOON_DAYS} días, ordenadas por fecha límite.
     *
     * @param userId identificador del usuario
     * @return lista de DTOs para el resumen de vencimientos
     */
    public List<DueTaskResponse> getDueSoonTasks(Long userId) {
        return getDueSoonTasks(userId, LocalDate.now());
    }

    /** Variante con «hoy» explícito para los tests. */
    List<DueTaskResponse> getDueSoonTasks(Long userId, LocalDate today) {
        return taskRepository
                .findActiveRootTasksDueUntil(userId, today.plusDays(DUE_SOON_DAYS), CLOSED_STATUSES)
                .stream()
                .map(t -> new DueTaskResponse(
                        t.getId(), t.getTitle(), t.getDueDate(), t.getStatus(), t.getPriority(),
                        t.getCategory(),
                        t.getProject() != null ? t.getProject().getId() : null,
                        t.getProject() != null ? t.getProject().getName() : null))
                .toList();
    }

    // -------------------------------------------------------------------------
    // Escritura
    // -------------------------------------------------------------------------

    /**
     * Crea una nueva tarea o subtarea y registra el evento en el historial.
     *
     * <p>Si la tarea pertenece a un proyecto, hereda automáticamente
     * la categoría de dicho proyecto.</p>
     *
     * @param title        título de la tarea
     * @param description  descripción opcional
     * @param priority     prioridad; si es {@code null} se usa {@code MEDIUM}
     * @param dueDate      fecha límite opcional
     * @param estimatedDuration duración estimada en horas; opcional
     * @param projectId    proyecto al que pertenece; {@code null} si es tarea personal
     * @param parentTaskId tarea padre; {@code null} si es tarea raíz
     * @param category     categoría; ignorada si la tarea pertenece a un proyecto
     * @param userId       identificador del usuario propietario
     * @return tarea creada y persistida
     */
    @Transactional
    public Task createTask(String title, String description, TaskPriority priority,
                           LocalDate dueDate, BigDecimal estimatedDuration,
                           Long projectId, Long parentTaskId,
                           TaskCategory category, Long userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado"));

        // Construimos la tarea con los campos comunes
        Task.TaskBuilder builder = Task.builder()
                .title(title)
                .description(description)
                .priority(priority != null ? priority : TaskPriority.MEDIUM)
                .status(TaskStatus.TODO)
                .dueDate(dueDate)
                .estimatedDuration(estimatedDuration)
                .deleted(false)
                .user(user);

        if (projectId != null) {
            // Tarea de proyecto: validamos pertenencia y heredamos la categoría del proyecto
            Project project = projectService.getProjectByIdAndUser(projectId, userId);
            builder.project(project);
            builder.category(project.getCategory()); // la categoría viene del proyecto
        } else {
            // Tarea personal: usamos la categoría indicada o PERSONAL por defecto
            builder.category(category != null ? category : TaskCategory.PERSONAL);
        }

        if (parentTaskId != null) {
            // Subtarea: enlazamos con la tarea padre
            Task parentTask = findOwnedTask(parentTaskId, userId);
            builder.parentTask(parentTask);
        }

        Task saved = taskRepository.save(builder.build());

        // Registramos en el historial distinguiendo entre tarea y subtarea
        boolean isSubtask = parentTaskId != null;
        activityLogService.log(
                userId,
                isSubtask ? ActionType.SUBTASK_CREATED : ActionType.TASK_CREATED,
                isSubtask ? "SUBTASK" : "TASK",
                saved.getId(),
                saved.getTitle()
        );
        return saved;
    }

    /**
     * Duplica una tarea con sus subtareas activas y registra cada creación en el historial.
     *
     * <p>La copia queda en el mismo proyecto y bajo el mismo padre que el original, con el
     * título seguido del sufijo indicado (recortando el original si no cabe en
     * {@value #MAX_TITLE_LENGTH} caracteres). Conserva descripción, prioridad, categoría,
     * fecha límite y duración estimada, y empieza siempre en {@code TODO}. Las subtareas
     * activas se copian recursivamente, también en {@code TODO} y con su título sin sufijo;
     * las de la papelera no se copian.</p>
     *
     * <p>No se copian dependencias (en ningún sentido), registros de trabajo ni historial.
     * El historial registra {@code TASK_CREATED} para la copia raíz (o {@code SUBTASK_CREATED}
     * si es subtarea) y {@code SUBTASK_CREATED} para cada subtarea copiada.</p>
     *
     * @param taskId      identificador de la tarea a duplicar
     * @param titleSuffix sufijo localizado del título; {@code null} o en blanco para conservarlo
     * @param userId      identificador del usuario propietario
     * @return copia raíz persistida
     * @throws ResourceNotFoundException si la tarea no existe, no pertenece al usuario
     *                                   o su proyecto está en la papelera
     * @throws BusinessException         si la tarea o su tarea padre están en la papelera
     */
    @Transactional
    public Task duplicateTask(Long taskId, String titleSuffix, Long userId) {
        Task source = findOwnedTask(taskId, userId);
        if (source.isDeleted()
                || (source.getParentTask() != null && source.getParentTask().isDeleted())) {
            throw new BusinessException("No se puede duplicar una tarea que está en la papelera");
        }
        if (source.getProject() != null) {
            // Rechaza con 404 las tareas de un proyecto en la papelera
            projectService.getProjectByIdAndUser(source.getProject().getId(), userId);
        }
        return copyTree(source, source.getParentTask(), copyTitle(source.getTitle(), titleSuffix), userId);
    }

    /**
     * Actualiza los campos editables de una tarea y registra en el historial
     * el primer cambio relevante detectado.
     *
     * <p>Orden de detección de cambios: título → estado → prioridad → fecha límite → otros.</p>
     *
     * @param taskId      identificador de la tarea
     * @param title       nuevo título
     * @param description nueva descripción
     * @param status      nuevo estado
     * @param priority    nueva prioridad
     * @param dueDate     nueva fecha límite
     * @param estimatedDuration nueva duración estimada en horas; {@code null} para eliminarla
     * @param userId      identificador del usuario
     * @return tarea actualizada
     * @throws BusinessException si se intenta completar una tarea con subtareas pendientes
     */
    @Transactional
    public Task updateTask(Long taskId, String title, String description, TaskStatus status,
                           TaskPriority priority, LocalDate dueDate,
                           BigDecimal estimatedDuration, Long userId) {

        Task task = findOwnedTask(taskId, userId);

        // Si la tarea pertenece a un proyecto, validamos que el proyecto es del usuario
        if (task.getProject() != null) {
            projectService.getProjectByIdAndUser(task.getProject().getId(), userId);
        }

        // Guardamos los valores anteriores para detectar qué cambió y registrarlo
        String oldTitle = task.getTitle();
        TaskStatus oldStatus   = task.getStatus();
        TaskPriority oldPriority = task.getPriority();
        LocalDate oldDueDate = task.getDueDate();

        // Regla de negocio: no se puede completar una tarea con subtareas pendientes
        if (status == TaskStatus.DONE && oldStatus != TaskStatus.DONE) {
            if (hasPendingSubtasks(taskId)) {
                throw new BusinessException("No puedes completar esta tarea porque tiene subtareas pendientes");
            }
        }

        // Regla de negocio: una tarea no puede iniciarse si tiene dependencias sin completar
        if (status == TaskStatus.IN_PROGRESS && oldStatus != TaskStatus.IN_PROGRESS) {
            boolean hasUnfinishedDeps = task.getDependencies().stream()
                    .anyMatch(dep -> dep.getStatus() != TaskStatus.DONE
                            && dep.getStatus() != TaskStatus.CANCELLED);
            if (hasUnfinishedDeps) {
                throw new BusinessException("No puedes iniciar esta tarea porque tiene dependencias sin completar");
            }
        }

        task.setTitle(title);
        task.setDescription(description);
        task.setStatus(status);
        task.setPriority(priority);
        task.setDueDate(dueDate);
        task.setEstimatedDuration(estimatedDuration);

        Task saved = taskRepository.save(task);

        // Determinamos el tipo de entidad para el log (tarea o subtarea)
        ActionType actionType = task.getParentTask() != null ? ActionType.SUBTASK_EDITED : ActionType.TASK_EDITED;
        String entityType = task.getParentTask() != null ? "SUBTASK" : "TASK";

        // Registramos solo el primer cambio relevante detectado en orden de prioridad
        if (!oldTitle.equals(title)) {
            activityLogService.log(
                    userId, actionType, entityType, saved.getId(), saved.getTitle(), oldTitle, title
            );
        } else if (oldStatus != status) {
            activityLogService.log(
                    userId, actionType, entityType, saved.getId(), saved.getTitle(), oldStatus.name(), status.name()
            );
        } else if (oldPriority != priority) {
            activityLogService.log(
                    userId, actionType, entityType, saved.getId(), saved.getTitle(), oldPriority.name(), priority.name()
            );
        } else if (!Objects.equals(oldDueDate, dueDate)) {
            // Formateamos las fechas para que sean legibles en el historial
            String oldStr = oldDueDate != null ? oldDueDate.format(DATE_FORMATTER) : "Sin fecha";
            String newStr = dueDate    != null ? dueDate.format(DATE_FORMATTER)    : "Sin fecha";
            activityLogService.log(userId, actionType, entityType, saved.getId(), saved.getTitle(), oldStr, newStr);
        } else {
            // Cambio en descripción u otro campo sin valor old/new relevante para mostrar
            activityLogService.log(userId, actionType, entityType, saved.getId(), saved.getTitle());
        }

        return saved;
    }

    /**
     * Cambia el estado de una tarea y registra el evento en el historial.
     *
     * <p><b>Regla de negocio:</b> no se puede marcar como {@code DONE}
     * si tiene subtareas pendientes (ni {@code DONE} ni {@code CANCELLED}).</p>
     *
     * @param taskId    identificador de la tarea
     * @param newStatus nuevo estado a aplicar
     * @param userId    identificador del usuario
     * @return tarea actualizada
     * @throws BusinessException si se intenta completar una tarea con subtareas pendientes
     */
    @Transactional
    public Task changeStatus(Long taskId, TaskStatus newStatus, Long userId) {
        Task task = findOwnedTask(taskId, userId);

        // Solo validamos pertenencia al proyecto para tareas raíz (no subtareas)
        if (task.getProject() != null && task.getParentTask() == null) {
            projectService.getProjectByIdAndUser(task.getProject().getId(), userId);
        }

        // Regla de negocio: una tarea no puede completarse si tiene subtareas pendientes
        if (newStatus == TaskStatus.DONE) {
            if (hasPendingSubtasks(taskId)) {
                throw new BusinessException("No puedes completar esta tarea porque tiene subtareas pendientes");
            }
        }

        // Regla: una tarea no puede iniciarse si tiene dependencias sin completar
        if (newStatus == TaskStatus.IN_PROGRESS) {
            boolean hasUnfinishedDeps = task.getDependencies().stream()
                    .anyMatch(dep -> dep.getStatus() != TaskStatus.DONE
                            && dep.getStatus() != TaskStatus.CANCELLED);
            if (hasUnfinishedDeps) {
                throw new BusinessException("No puedes iniciar esta tarea porque tiene dependencias sin completar");
            }
        }

        TaskStatus oldStatus = task.getStatus();
        task.setStatus(newStatus);
        Task saved = taskRepository.save(task);

        boolean isSubtask = task.getParentTask() != null;
        activityLogService.log(
                userId,
                ActionType.TASK_STATUS_CHANGED,
                isSubtask ? "SUBTASK" : "TASK",
                saved.getId(),
                saved.getTitle(),
                oldStatus.name(),
                newStatus.name()
        );

        return saved;
    }

    /**
     * Envía una tarea y todas sus subtareas a la papelera (soft delete recursivo).
     *
     * @param taskId identificador de la tarea
     * @param userId identificador del usuario
     */
    @Transactional
    public void deleteTask(Long taskId, Long userId) {
        Task task = findOwnedTask(taskId, userId);

        // Si la tarea pertenece a un proyecto, validamos que es del usuario
        if (task.getProject() != null) {
            projectService.getProjectByIdAndUser(task.getProject().getId(), userId);
        }

        // Marcamos la tarea y todas sus subtareas como eliminadas recursivamente
        softDeleteRecursive(task);

        activityLogService.log(
                task.getUser().getId(),
                task.getParentTask() != null ? ActionType.SUBTASK_DELETED : ActionType.TASK_DELETED,
                task.getParentTask() != null ? "SUBTASK" : "TASK",
                task.getId(),
                task.getTitle()
        );
    }

    /**
     * Restaura una tarea desde la papelera, limpiando su fecha de eliminación.
     *
     * @param taskId identificador de la tarea
     * @param userId identificador del usuario
     * @return tarea restaurada
     * @throws ResourceNotFoundException si la tarea no se encuentra en la papelera del usuario
     */
    @Transactional
    public Task restoreTask(Long taskId, Long userId) {
        Task task = taskRepository.findById(taskId)
                // Verificamos que la tarea pertenece al usuario y está en la papelera
                .filter(t -> t.getUser().getId().equals(userId) && t.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("Tarea no encontrada en la papelera"));

        task.setDeleted(false);
        task.setDeletedAt(null); // limpiamos la fecha de eliminación
        Task saved = taskRepository.save(task);

        activityLogService.log(userId, ActionType.TASK_RESTORED, "TASK", saved.getId(), saved.getTitle());
        return saved;
    }

    /**
     * Elimina físicamente las tareas en papelera cuya antigüedad supera
     * el periodo de retención configurado por el usuario.
     * Llamado automáticamente por {@link com.taskmaster.taskmasterbackend.TrashScheduler}.
     *
     * @param retentionDays días de retención configurados en {@link com.taskmaster.taskmasterbackend.model.UserSettings}
     */
    @Transactional
    public void purgeExpiredTasks(Long userId, int retentionDays) {

        // Calculamos la fecha límite: tareas eliminadas antes de esta fecha se purgan
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);

        // Filtramos por userId además de por fecha para no afectar a otros usuarios
        List<Task> expired = taskRepository.findByUserIdAndDeletedTrueAndDeletedAtBefore(userId, cutoff);

        if (!expired.isEmpty()) {
            log.info("Purgando {} tareas expiradas del usuario {} (retención: {} días)",
                    expired.size(), userId, retentionDays);
            taskRepository.deleteAll(expired);

            // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
            // tareas borradas antes de que su id se reutilice
            taskRepository.deleteOrphanTaskReferences();
        }
    }

    /**
     * Elimina definitivamente una tarea de la base de datos y registra el evento.
     *
     * @param taskId identificador de la tarea
     * @param userId identificador del usuario
     */
    @Transactional
    public void deletePermanently(Long taskId, Long userId) {
        Task task = findOwnedTask(taskId, userId);

        if (task.getProject() != null) {
            projectService.getProjectByIdAndUser(task.getProject().getId(), userId);
        }

        String title = task.getTitle(); // capturamos el título antes de borrar la entidad
        taskRepository.delete(task);

        // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
        // tareas borradas antes de que su id se reutilice
        taskRepository.deleteOrphanTaskReferences();

        activityLogService.log(userId, ActionType.TASK_PERMANENTLY_DELETED, "TASK", taskId, title);
    }

    /**
     * Elimina definitivamente todas las tareas en la papelera del usuario.
     *
     * @param userId identificador del usuario
     */
    @Transactional
    public void emptyTrash(Long userId) {
        List<Task> deleted = getDeletedTasksByUser(userId);

        // Eliminamos todas de golpe con deleteAll en lugar de una por una
        taskRepository.deleteAll(deleted);

        // Quitamos las dependencias (SEG-8) y los registros de trabajo (SEG-9) de las
        // tareas borradas antes de que su id se reutilice
        taskRepository.deleteOrphanTaskReferences();

        // Registramos cada eliminación en el historial de actividad
        for (Task task : deleted) {
            activityLogService.log(userId, ActionType.TASK_PERMANENTLY_DELETED,
                    "TASK", task.getId(), task.getTitle());
        }
    }

    // -------------------------------------------------------------------------
    // Dependencias
    // -------------------------------------------------------------------------

    /**
     * Devuelve las tareas predecesoras de las que depende la tarea indicada.
     *
     * @param taskId identificador de la tarea
     * @param userId identificador del usuario
     * @return lista de tareas predecesoras
     */
    @Transactional(readOnly = true)
    public List<Task> getDependencies(Long taskId, Long userId) {
        Task task = findById(taskId);
        if (!task.getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permisos para ver las dependencias de esta tarea");
        }
        return new ArrayList<>(task.getDependencies());
    }

    /**
     * Añade una relación de dependencia: la tarea {@code taskId} no podrá iniciarse
     * hasta que la tarea {@code dependsOnId} esté completada o cancelada.
     *
     * @param taskId      identificador de la tarea dependiente (la que se bloquea)
     * @param dependsOnId identificador de la tarea predecesora (la que debe completarse)
     * @param userId      identificador del usuario
     * @return tarea actualizada
     * @throws BusinessException si se crearía un ciclo o la tarea ya depende de sí misma
     */
    @Transactional
    public Task addDependency(Long taskId, Long dependsOnId, Long userId) {
        if (taskId.equals(dependsOnId)) {
            throw new BusinessException("Una tarea no puede depender de sí misma");
        }

        Task task      = findById(taskId);
        Task dependsOn = findById(dependsOnId);

        if (!task.getUser().getId().equals(userId) || !dependsOn.getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permisos para gestionar estas tareas");
        }

        // Verificamos que no se crea un ciclo antes de añadir la dependencia
        if (wouldCreateCycle(taskId, dependsOn)) {
            throw new BusinessException("No se puede añadir esta dependencia porque crearía un ciclo");
        }

        task.getDependencies().add(dependsOn);
        Task saved = taskRepository.save(task);

        activityLogService.log(userId, ActionType.DEPENDENCY_ADDED, "TASK",
                taskId, task.getTitle(), dependsOn.getTitle(), "");

        return saved;
    }

    /**
     * Elimina una relación de dependencia entre dos tareas.
     *
     * @param taskId      identificador de la tarea dependiente
     * @param dependsOnId identificador de la tarea predecesora
     * @param userId      identificador del usuario
     * @return tarea actualizada
     */
    @Transactional
    public Task removeDependency(Long taskId, Long dependsOnId, Long userId) {
        Task task      = findById(taskId);
        Task dependsOn = findById(dependsOnId);

        if (!task.getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permisos para gestionar esta tarea");
        }

        task.getDependencies().remove(dependsOn);
        Task saved = taskRepository.save(task);

        activityLogService.log(userId, ActionType.DEPENDENCY_REMOVED, "TASK",
                taskId, task.getTitle(), dependsOn.getTitle(), "");

        return saved;
    }

    // -------------------------------------------------------------------------
    // Métodos de soporte
    // -------------------------------------------------------------------------

    /**
     * Busca una tarea por su identificador.
     *
     * @param taskId identificador de la tarea
     * @return tarea encontrada
     * @throws ResourceNotFoundException si no existe ninguna tarea con ese identificador
     */
    public Task findById(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Tarea no encontrada con id: " + taskId));
    }

    /**
     * Busca una tarea del usuario indicado.
     *
     * <p>Si la tarea existe pero pertenece a otro usuario, responde igual que si
     * no existiera, para no revelar qué identificadores están en uso.</p>
     *
     * @param taskId identificador de la tarea
     * @param userId identificador del usuario que debe ser su propietario
     * @return tarea encontrada
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    private Task findOwnedTask(Long taskId, Long userId) {
        Task task = findById(taskId);
        if (!task.getUser().getId().equals(userId)) {
            throw new ResourceNotFoundException("Tarea no encontrada con id: " + taskId);
        }
        return task;
    }

    /**
     * Indica si la tarea tiene subtareas activas sin terminar.
     * Las subtareas {@code DONE} o {@code CANCELLED} no cuentan como pendientes.
     *
     * @param taskId identificador de la tarea padre
     * @return {@code true} si alguna subtarea activa sigue pendiente
     */
    private boolean hasPendingSubtasks(Long taskId) {
        return taskRepository.existsByParentTaskIdAndStatusNotInAndDeletedFalse(
                taskId, List.of(TaskStatus.DONE, TaskStatus.CANCELLED));
    }

    /**
     * Devuelve todas las subtareas de una tarea, incluidas las eliminadas.
     * Se usa para cargar el detalle completo de una tarea con su historial.
     *
     * @param parentTaskId identificador de la tarea padre
     * @return lista de todas las subtareas, activas y eliminadas
     */
    public List<Task> getAllSubTasks(Long parentTaskId) {
        return taskRepository.findByParentTaskId(parentTaskId);
    }

    /**
     * Devuelve todas las tareas raíz de un proyecto, incluyendo las eliminadas.
     * Se usa para cargar el historial de actividad completo del proyecto.
     *
     * @param projectId identificador del proyecto
     * @return lista de todas las tareas raíz del proyecto
     */
    public List<Task> getAllTasksByProject(Long projectId) {
        return taskRepository.findByProjectIdAndParentTaskIsNull(projectId);
    }

    /**
     * Devuelve los identificadores de todas las subtareas de las tareas de un proyecto.
     * Delega en una sola query JPQL para evitar el problema N+1.
     *
     * @param projectId identificador del proyecto
     * @return lista de IDs de subtareas del proyecto
     */
    public List<Long> getSubtaskIdsByProject(Long projectId) {
        return taskRepository.findSubtaskIdsByProjectId(projectId);
    }

    // -------------------------------------------------------------------------
    // Métodos privados
    // -------------------------------------------------------------------------

    /**
     * Marca una tarea y todas sus subtareas como eliminadas de forma recursiva.
     * Establece {@code deleted = true} y {@code deletedAt} con la fecha actual.
     *
     * @param task tarea raíz a eliminar (se procesará junto con toda su jerarquía)
     */
    private void softDeleteRecursive(Task task) {
        task.setDeleted(true);
        task.setDeletedAt(LocalDateTime.now());
        taskRepository.save(task);

        // Procesamos recursivamente cada subtarea activa de esta tarea
        List<Task> subTasks = taskRepository
                .findByParentTaskIdAndDeletedFalse(task.getId());
        for (Task sub : subTasks) {
            softDeleteRecursive(sub);
        }
    }

    /**
     * Copia una tarea bajo el padre indicado y, recursivamente, sus subtareas activas.
     * La copia empieza en {@code TODO}, sin dependencias ni registros de trabajo, y cada
     * creación se registra en el historial.
     *
     * <p>Recorre las subtareas del <b>original</b>, así que las copias recién creadas
     * nunca entran en el recorrido.</p>
     *
     * @param source tarea original
     * @param parent tarea padre de la copia; {@code null} si es tarea raíz
     * @param title  título de la copia
     * @param userId identificador del usuario propietario
     * @return copia persistida
     */
    private Task copyTree(Task source, Task parent, String title, Long userId) {
        Task copy = taskRepository.save(Task.builder()
                .title(title)
                .description(source.getDescription())
                .priority(source.getPriority())
                .category(source.getCategory())
                .dueDate(source.getDueDate())
                .estimatedDuration(source.getEstimatedDuration())
                .status(TaskStatus.TODO)
                .deleted(false)
                .user(source.getUser())
                .project(source.getProject())
                .parentTask(parent)
                .build());

        boolean isSubtask = parent != null;
        activityLogService.log(
                userId,
                isSubtask ? ActionType.SUBTASK_CREATED : ActionType.TASK_CREATED,
                isSubtask ? "SUBTASK" : "TASK",
                copy.getId(),
                copy.getTitle()
        );

        for (Task sub : taskRepository.findByParentTaskIdAndDeletedFalse(source.getId())) {
            copyTree(sub, copy, sub.getTitle(), userId);
        }
        return copy;
    }

    /**
     * Compone el título de una copia: el original seguido de un espacio y el sufijo.
     *
     * <p>Si el resultado pasaría de {@value #MAX_TITLE_LENGTH} caracteres, recorta el
     * título original para que quepa el sufijo, sin partir un par sustituto UTF-16 y
     * quitando los espacios finales del trozo.</p>
     *
     * @param title  título original
     * @param suffix sufijo localizado; {@code null} o en blanco para devolver el título tal cual
     * @return título de la copia
     */
    static String copyTitle(String title, String suffix) {
        if (suffix == null || suffix.isBlank()) {
            return title;
        }
        String tail = " " + suffix.strip();
        String base = title;
        int maxBase = MAX_TITLE_LENGTH - tail.length();
        if (base.length() > maxBase) {
            base = base.substring(0, maxBase);
            // No dejamos medio emoji al final del trozo
            if (!base.isEmpty() && Character.isHighSurrogate(base.charAt(base.length() - 1))) {
                base = base.substring(0, base.length() - 1);
            }
        }
        return base.stripTrailing() + tail;
    }

    /**
     * Comprueba mediante BFS si añadir la dependencia {@code dependsOn} a la tarea
     * {@code taskId} crearía un ciclo en el grafo de dependencias.
     *
     * <p>Recorre en anchura todas las dependencias transitivas de {@code dependsOn}.
     * Si durante el recorrido se encuentra {@code taskId}, significa que
     * {@code dependsOn} ya depende de esa tarea y añadir la relación inversa
     * formaría un ciclo.</p>
     *
     * @param taskId    identificador de la tarea a la que se quiere añadir la dependencia
     * @param dependsOn tarea predecesora candidata cuyas dependencias se recorren
     * @return {@code true} si la relación crearía un ciclo; {@code false} en caso contrario
     */
    private boolean wouldCreateCycle(Long taskId, Task dependsOn) {
        Set<Long> visited = new HashSet<>();
        Queue<Task> queue = new LinkedList<>(dependsOn.getDependencies());

        while (!queue.isEmpty()) {
            Task current = queue.poll();
            if (current.getId().equals(taskId)) return true;
            if (visited.add(current.getId())) {
                queue.addAll(current.getDependencies());
            }
        }
        return false;
    }
}