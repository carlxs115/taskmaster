package com.taskmaster.taskmasterbackend.controller;

import com.taskmaster.taskmasterbackend.dto.CalendarTaskDTO;
import com.taskmaster.taskmasterbackend.dto.request.DuplicateTaskRequest;
import com.taskmaster.taskmasterbackend.dto.request.TaskRequest;
import com.taskmaster.taskmasterbackend.dto.response.DueTaskResponse;
import com.taskmaster.taskmasterbackend.dto.response.HomeResponse;
import com.taskmaster.taskmasterbackend.dto.response.ProjectWithTasksResponse;
import com.taskmaster.taskmasterbackend.dto.response.TaskResponse;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.security.SecurityUtils;
import com.taskmaster.taskmasterbackend.service.ProjectService;
import com.taskmaster.taskmasterbackend.service.TaskService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Controlador REST que gestiona el CRUD de tareas, subtareas, dependencias
 * y la pantalla de inicio.
 *
 * <p>Todos los endpoints requieren autenticación. El usuario autenticado
 * solo puede acceder y modificar sus propias tareas, ya que el {@code userId}
 * se extrae siempre del token de autenticación.</p>
 *
 * @author Carlos
 */
@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final ProjectService projectService;
    private final TaskService taskService;
    private final SecurityUtils securityUtils;

    // -------------------------------------------------------------------------
    // Home
    // -------------------------------------------------------------------------

    /**
     * GET /api/tasks/home
     * Devuelve los datos necesarios para renderizar la pantalla de inicio:
     * proyectos con sus tareas y tareas personales agrupadas por categoría.
     *
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con los datos de la pantalla de inicio
     */
    @GetMapping("/home")
    public ResponseEntity<HomeResponse> getHome(
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);

        // Cargamos los proyectos activos del usuario con sus tareas raíz
        List<Project> projects = projectService.getProjectByUser(userId);
        List<ProjectWithTasksResponse> projectsWithTasks = projects.stream()
                .map(p -> ProjectWithTasksResponse.builder()
                        .id(p.getId())
                        .name(p.getName())
                        .category(p.getCategory())
                        .status(p.getStatus())
                        .priority(p.getPriority())
                        .description(p.getDescription())
                        .tasks(taskService.getTasksByProject(p.getId(), userId)
                                .stream().map(this::toResponse).toList())
                        .build())
                .toList();

        // Cargamos las tareas personales agrupadas por categoría
        List<TaskResponse> personalTasks = taskService
                .getTasksByCategory(TaskCategory.PERSONAL, userId)
                .stream().map(this::toResponse).toList();
        List<TaskResponse> estudiosTasks = taskService
                .getTasksByCategory(TaskCategory.ESTUDIOS, userId)
                .stream().map(this::toResponse).toList();
        List<TaskResponse> trabajoTasks = taskService
                .getTasksByCategory(TaskCategory.TRABAJO, userId)
                .stream().map(this::toResponse).toList();

        return ResponseEntity.ok(HomeResponse.builder()
                .projects(projectsWithTasks)
                .personalTasks(personalTasks)
                .estudiosTasks(estudiosTasks)
                .trabajoTasks(trabajoTasks)
                .build());
    }

    // -------------------------------------------------------------------------
    // Lectura
    // -------------------------------------------------------------------------

    /**
     * GET /api/tasks/{id}
     * Devuelve una tarea concreta validando que pertenece al usuario autenticado.
     *
     * @param id          identificador de la tarea
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la tarea encontrada
     */
    @GetMapping("/{id}")
    public ResponseEntity<TaskResponse> getTaskById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        Task task = taskService.findById(id);

        // SEGURIDAD: verificamos que la tarea pertenece al usuario autenticado
        // para evitar que un usuario consulte tareas de otro conociendo su id
        if (!task.getUser().getId().equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        return ResponseEntity.ok(toResponse(task));
    }

    /**
     * GET /api/tasks?projectId={projectId}
     * Devuelve las tareas raíz activas de un proyecto.
     * Valida que el proyecto pertenece al usuario antes de devolver sus tareas.
     *
     * @param projectId   identificador del proyecto
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas del proyecto
     */
    @GetMapping
    public ResponseEntity<List<TaskResponse>> getTasksByProject(
            @RequestParam Long projectId,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getTasksByProject(projectId, userId)));
    }

    /**
     * GET /api/tasks/{id}/subtasks
     * Devuelve las subtareas activas de una tarea padre.
     * Valida que la tarea padre pertenece al usuario autenticado.
     *
     * @param id          identificador de la tarea padre
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de subtareas activas
     */
    @GetMapping("/{id}/subtasks")
    public ResponseEntity<List<TaskResponse>> getSubTasks(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long userId = securityUtils.getUserId(userDetails);
        Task parentTask = taskService.findById(id);

        // SEGURIDAD: verificamos que la tarea padre pertenece al usuario autenticado
        if (!parentTask.getUser().getId().equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        return ResponseEntity.ok(toResponseList(taskService.getSubTasks(id)));
    }

    /**
     * GET /api/tasks/calendar?year={year}&month={month}
     * Devuelve las tareas activas del usuario con fecha límite en el mes indicado.
     * Se usa para poblar la vista de calendario en el frontend.
     *
     * @param year        año del mes a consultar
     * @param month       mes a consultar (1-12)
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas del calendario
     */
    @GetMapping("/calendar")
    public ResponseEntity<List<CalendarTaskDTO>> getCalendarTasks(
            @RequestParam int year,
            @RequestParam int month,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(taskService.getTasksForCalendar(userId, year, month));
    }

    /**
     * GET /api/tasks/due-soon
     * Devuelve las tareas raíz activas del usuario vencidas o que vencen en los próximos
     * días (resumen de vencimientos al iniciar sesión), ordenadas por fecha límite.
     *
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas (posiblemente vacía)
     */
    @GetMapping("/due-soon")
    public ResponseEntity<List<DueTaskResponse>> getDueSoonTasks(
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(taskService.getDueSoonTasks(userId));
    }

    /**
     * GET /api/tasks/trash
     * Devuelve todas las tareas en la papelera del usuario autenticado,
     * tanto personales como de proyectos.
     *
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas eliminadas
     */
    @GetMapping("/trash")
    public ResponseEntity<List<TaskResponse>> getDeletedTasks(
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getDeletedTasksByUser(userId)));
    }

    /**
     * GET /api/tasks/filter/status?projectId={id}&status={status}
     * Devuelve las tareas de un proyecto filtradas por estado.
     *
     * @param projectId   identificador del proyecto
     * @param status      estado por el que filtrar
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas filtradas
     */
    @GetMapping("/filter/status")
    public ResponseEntity<List<TaskResponse>> getTasksByStatus(
            @RequestParam Long projectId,
            @RequestParam TaskStatus status,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getTasksByStatus(projectId, status, userId)));
    }

    /**
     * GET /api/tasks/filter/priority?projectId={id}&priority={priority}
     * Devuelve las tareas de un proyecto filtradas por prioridad.
     *
     * @param projectId   identificador del proyecto
     * @param priority    prioridad por la que filtrar
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas filtradas
     */
    @GetMapping("/filter/priority")
    public ResponseEntity<List<TaskResponse>> getTasksByPriority(
            @RequestParam Long projectId,
            @RequestParam TaskPriority priority,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getTasksByPriority(projectId, priority, userId)));
    }

    /**
     * GET /api/tasks/personal
     * Devuelve las tareas personales raíz activas del usuario autenticado
     * (sin proyecto ni tarea padre).
     *
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas personales
     */
    @GetMapping("/personal")
    public ResponseEntity<List<TaskResponse>> getPersonalTasks(
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getPersonalTasks(userId)));
    }

    /**
     * GET /api/tasks/category/{category}
     * Devuelve las tareas personales raíz activas del usuario filtradas por categoría.
     *
     * @param category    categoría por la que filtrar
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas de esa categoría
     */
    @GetMapping("/category/{category}")
    public ResponseEntity<List<TaskResponse>> getTasksByCategory(
            @PathVariable TaskCategory category,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getTasksByCategory(category, userId)));
    }

    /**
     * GET /api/tasks/{id}/subtasks/all
     * Devuelve todas las subtareas de una tarea, incluidas las eliminadas.
     * Valida que la tarea padre pertenece al usuario autenticado.
     *
     * @param id          identificador de la tarea padre
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de todas las subtareas
     */
    @GetMapping("/{id}/subtasks/all")
    public ResponseEntity<List<TaskResponse>> getAllSubTasks(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        Task parentTask = taskService.findById(id);

        // SEGURIDAD: verificamos que la tarea padre pertenece al usuario autenticado
        if (!parentTask.getUser().getId().equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        return ResponseEntity.ok(toResponseList(taskService.getAllSubTasks(id)));
    }

    /**
     * GET /api/tasks/project/{id}/all
     * Devuelve todas las tareas raíz de un proyecto, incluyendo las eliminadas.
     * Valida que el proyecto pertenece al usuario autenticado.
     * Se usa para cargar el historial de actividad completo del proyecto.
     *
     * @param id          identificador del proyecto
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de todas las tareas raíz del proyecto
     */
    @GetMapping("/project/{id}/all")
    public ResponseEntity<List<TaskResponse>> getAllTasksByProject(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);

        // SEGURIDAD: validamos que el proyecto pertenece al usuario autenticado
        // antes de devolver sus tareas, incluso las eliminadas
        projectService.getProjectByIdAndUser(id, userId);

        return ResponseEntity.ok(toResponseList(taskService.getAllTasksByProject(id)));
    }

    /**
     * GET /api/tasks/project/{id}/subtask-ids
     * Devuelve los IDs de todas las subtareas de las tareas de un proyecto en una sola consulta.
     * Diseñado para ser llamado junto con {@code /api/activity-log/entities} y así evitar
     * el problema N+1 al cargar el historial de actividad de un proyecto.
     *
     * @param id          identificador del proyecto
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de IDs de subtareas
     */
    @GetMapping("/project/{id}/subtask-ids")
    public ResponseEntity<List<Long>> getSubtaskIdsByProject(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        projectService.getProjectByIdAndUser(id, userId);
        return ResponseEntity.ok(taskService.getSubtaskIdsByProject(id));
    }

    // -------------------------------------------------------------------------
    // Escritura
    // -------------------------------------------------------------------------

    /**
     * POST /api/tasks
     * Crea una nueva tarea o subtarea para el usuario autenticado.
     * Si pertenece a un proyecto, hereda su categoría automáticamente.
     *
     * @param request     datos de la tarea validados con {@code @Valid}
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 201 Created con la tarea creada
     */
    @PostMapping
    public ResponseEntity<TaskResponse> createTask(
            @Valid @RequestBody TaskRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        Task task = taskService.createTask(
                request.getTitle(), request.getDescription(), request.getPriority(),
                request.getDueDate(), request.getEstimatedDuration(),
                request.getProjectId(), request.getParentTaskId(),
                request.getCategory(), userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(task));
    }

    /**
     * PUT /api/tasks/{id}
     * Actualiza los datos editables de una tarea del usuario autenticado.
     * Valida que la tarea pertenece al usuario antes de modificarla.
     *
     * @param id          identificador de la tarea
     * @param request     nuevos datos de la tarea validados con {@code @Valid}
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la tarea actualizada
     */
    @PutMapping("/{id}")
    public ResponseEntity<TaskResponse> updateTask(
            @PathVariable Long id,
            @Valid @RequestBody TaskRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        Task task = taskService.updateTask(id, request.getTitle(), request.getDescription(),
                request.getStatus(), request.getPriority(), request.getDueDate(),
                request.getEstimatedDuration(), userId);
        return ResponseEntity.ok(toResponse(task));
    }

    /**
     * PATCH /api/tasks/{id}/status
     * Cambia el estado de una tarea.
     * No permite marcar como completada si tiene subtareas pendientes.
     *
     * @param id          identificador de la tarea
     * @param status      nuevo estado a aplicar
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la tarea actualizada
     */
    @PatchMapping("/{id}/status")
    public ResponseEntity<TaskResponse> changeStatus(
            @PathVariable Long id,
            @RequestParam TaskStatus status,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponse(taskService.changeStatus(id, status, userId)));
    }

    /**
     * DELETE /api/tasks/{id}
     * Envía una tarea y todas sus subtareas a la papelera (soft delete recursivo).
     *
     * @param id          identificador de la tarea
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 204 No Content
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTask(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        taskService.deleteTask(id, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /api/tasks/{id}/permanent
     * Elimina definitivamente una tarea de la base de datos.
     * Operación irreversible: no se puede deshacer.
     *
     * @param id          identificador de la tarea
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 204 No Content
     */
    @DeleteMapping("/{id}/permanent")
    public ResponseEntity<Void> permanentlyDeleteTask(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        taskService.deletePermanently(id, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /api/tasks/trash/empty
     * Elimina permanentemente todas las tareas en la papelera del usuario.
     * Operación irreversible: vacía la papelera completa.
     *
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 204 No Content
     */
    @DeleteMapping("/trash/empty")
    public ResponseEntity<Void> emptyTaskTrash(
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        taskService.emptyTrash(userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * PUT /api/tasks/{id}/restore
     * Restaura una tarea desde la papelera, limpiando su fecha de eliminación.
     *
     * @param id          identificador de la tarea
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la tarea restaurada
     */
    @PutMapping("/{id}/restore")
    public ResponseEntity<TaskResponse> restoreTask(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponse(taskService.restoreTask(id, userId)));
    }

    /**
     * POST /api/tasks/{id}/duplicate
     * Duplica una tarea del usuario autenticado junto con sus subtareas activas.
     * La copia queda en el mismo proyecto y bajo el mismo padre, en estado {@code TODO},
     * sin dependencias ni registros de trabajo.
     *
     * @param id          identificador de la tarea a duplicar
     * @param request     cuerpo opcional con el sufijo localizado del título
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 201 Created con la copia raíz
     */
    @PostMapping("/{id}/duplicate")
    public ResponseEntity<TaskResponse> duplicateTask(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) DuplicateTaskRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        String suffix = request != null ? request.getTitleSuffix() : null;
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(toResponse(taskService.duplicateTask(id, suffix, userId)));
    }


    // -------------------------------------------------------------------------
    // Dependencias
    // -------------------------------------------------------------------------

    /**
     * GET /api/tasks/{id}/dependencies
     * Devuelve las tareas predecesoras de las que depende la tarea indicada.
     * La tarea no puede iniciarse hasta que todas ellas estén completadas o canceladas.
     *
     * @param id identificador de la tarea
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la lista de tareas predecesoras
     */
    @GetMapping("/{id}/dependencies")
    public ResponseEntity<List<TaskResponse>> getDependencies(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponseList(taskService.getDependencies(id, userId)));
    }

    /**
     * POST /api/tasks/{id}/dependencies/{dependsOnId}
     * Añade la tarea {@code dependsOnId} como predecesora de la tarea {@code id}.
     * La tarea {@code id} no podrá iniciarse hasta que {@code dependsOnId} esté
     * completada o cancelada.
     *
     * @param id identificador de la tarea dependiente (la que se bloquea)
     * @param dependsOnId identificador de la tarea predecesora (la que debe completarse antes)
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 200 OK con la tarea actualizada
     */
    @PostMapping("/{id}/dependencies/{dependsOnId}")
    public ResponseEntity<TaskResponse> addDependency(
            @PathVariable Long id,
            @PathVariable Long dependsOnId,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        return ResponseEntity.ok(toResponse(taskService.addDependency(id, dependsOnId, userId)));
    }

    /**
     * DELETE /api/tasks/{id}/dependencies/{dependsOnId}
     * Elimina la relación de dependencia entre las dos tareas indicadas.
     * Tras esta operación la tarea {@code id} podrá iniciarse sin esperar a {@code dependsOnId}.
     *
     * @param id identificador de la tarea dependiente
     * @param dependsOnId identificador de la tarea predecesora a desvincular
     * @param userDetails usuario autenticado inyectado por Spring Security
     * @return 204 No Content
     */
    @DeleteMapping("/{id}/dependencies/{dependsOnId}")
    public ResponseEntity<Void> removeDependency(
            @PathVariable Long id,
            @PathVariable Long dependsOnId,
            @AuthenticationPrincipal UserDetails userDetails) {

        Long userId = securityUtils.getUserId(userDetails);
        taskService.removeDependency(id, dependsOnId, userId);
        return ResponseEntity.noContent().build();
    }

    // -------------------------------------------------------------------------
    // Métodos privados
    // -------------------------------------------------------------------------

    /**
     * Convierte una entidad {@link Task} al DTO de respuesta {@link TaskResponse}.
     * Omite la referencia al usuario y resuelve las FK de proyecto y tarea padre
     * a sus identificadores para evitar referencias circulares en la serialización.
     *
     * @param task entidad tarea a convertir
     * @return DTO con los datos de la tarea listos para serializar a JSON
     */
    private TaskResponse toResponse(Task task) {
        return TaskResponse.builder()
                .id(task.getId())
                .title(task.getTitle())
                .description(task.getDescription())
                .status(task.getStatus())
                .priority(task.getPriority())
                .dueDate(task.getDueDate())
                .estimatedDuration(task.getEstimatedDuration())
                .createdAt(task.getCreatedAt())
                // Resolvemos las FK a IDs para no serializar los objetos completos
                .projectId(task.getProject() != null ? task.getProject().getId() : null)
                .parentTaskId(task.getParentTask() != null ? task.getParentTask().getId() : null)
                .deleted(task.isDeleted())
                .deletedAt(task.getDeletedAt())
                .category(task.getCategory())
                .dependencyIds(List.of())
                .build();
    }

    /**
     * Convierte una lista de entidades {@link Task} a una lista de DTOs {@link TaskResponse}.
     *
     * @param tasks lista de entidades a convertir
     * @return lista de DTOs
     */
    private List<TaskResponse> toResponseList(List<Task> tasks) {
        return tasks.stream().map(this::toResponse).toList();
    }
}