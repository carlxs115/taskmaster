package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.WorkLogDTO;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Servicio que gestiona los registros de trabajo asociados a las tareas.
 *
 * <p>Permite crear, actualizar, eliminar y consultar registros de trabajo,
 * así como calcular el total de horas invertidas en una tarea incluyendo
 * sus subtareas del mismo usuario, de forma recursiva.</p>
 *
 * @author Carlos
 */
@Service
@RequiredArgsConstructor
public class WorkLogService {

    private final WorkLogRepository workLogRepository;
    private final TaskRepository taskRepository;

    // -------------------------------------------------------------------------
    // Operaciones CRUD
    // -------------------------------------------------------------------------

    /**
     * Crea un nuevo registro de trabajo asociado a una tarea.
     * Valida que la tarea pertenece al usuario autenticado.
     *
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    @Transactional
    public WorkLogDTO create(Long taskId, WorkLogDTO dto, Long userId) {
        Task task = findOwnedTask(taskId, userId);

        WorkLog workLog = WorkLog.builder()
                .date(dto.date())
                .activityType(dto.activityType())
                .hours(dto.hours())
                .note(dto.note())
                .task(task)
                .build();

        return toDTO(workLogRepository.save(workLog));
    }

    /**
     * Actualiza un registro de trabajo existente.
     * Valida que el registro pertenece al usuario autenticado.
     *
     * @throws ResourceNotFoundException si el registro no existe o no pertenece al usuario
     */
    @Transactional
    public WorkLogDTO update(Long id, WorkLogDTO dto, Long userId) {
        WorkLog workLog = findOwnedWorkLog(id, userId);

        workLog.setDate(dto.date());
        workLog.setActivityType(dto.activityType());
        workLog.setHours(dto.hours());
        workLog.setNote(dto.note());

        return toDTO(workLogRepository.save(workLog));
    }

    /**
     * Elimina un registro de trabajo por su identificador.
     * Valida que el registro pertenece al usuario autenticado.
     *
     * @throws ResourceNotFoundException si el registro no existe o no pertenece al usuario
     */
    @Transactional
    public void delete(Long id, Long userId) {
        findOwnedWorkLog(id, userId);
        workLogRepository.deleteById(id);
    }

    /**
     * Devuelve todos los registros de trabajo de una tarea como DTOs.
     *
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    @Transactional(readOnly = true)
    public List<WorkLogDTO> getByTask(Long taskId, Long userId) {
        findOwnedTask(taskId, userId);
        return workLogRepository.findByTaskId(taskId)
                .stream()
                .map(this::toDTO)
                .toList();
    }

    /**
     * Calcula el total de horas invertidas en una tarea,
     * incluyendo, de forma recursiva, sus subtareas del mismo usuario.
     *
     * @param taskId identificador de la tarea raíz
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    @Transactional(readOnly = true)
    public BigDecimal getTotalHours(Long taskId, Long userId) {
        // Desde SEG-6 las subtareas nuevas son del dueño de su tarea padre, pero puede haber
        // datos anteriores, así que además de la raíz el recorrido filtra por dueño
        Task task = findOwnedTask(taskId, userId);

        return calculateTotalHours(task, userId);
    }

    // -------------------------------------------------------------------------
    // Métodos privados
    // -------------------------------------------------------------------------

    /**
     * Busca una tarea y comprueba que pertenece al usuario.
     *
     * <p>Si la tarea es de otro usuario se responde igual que si no existiera, para
     * no revelar qué identificadores están en uso (SEG-9).</p>
     *
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    private Task findOwnedTask(Long taskId, Long userId) {
        return taskRepository.findById(taskId)
                .filter(task -> task.getUser().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Tarea no encontrada con id: " + taskId));
    }

    /**
     * Busca un registro de trabajo y comprueba que su tarea pertenece al usuario.
     *
     * <p>Si el registro es de otro usuario se responde igual que si no existiera, para
     * no revelar qué identificadores están en uso (SEG-12).</p>
     *
     * @throws ResourceNotFoundException si el registro no existe o no pertenece al usuario
     */
    private WorkLog findOwnedWorkLog(Long id, Long userId) {
        return workLogRepository.findById(id)
                .filter(workLog -> workLog.getTask().getUser().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Registro de trabajo no encontrado con id: " + id));
    }

    /**
     * Suma las horas registradas en una tarea y en sus subtareas del mismo usuario,
     * recursivamente. Una subtarea de otro dueño se salta junto con toda su rama.
     */
    private BigDecimal calculateTotalHours(Task task, Long userId) {
        BigDecimal total = workLogRepository.sumHoursByTaskId(task.getId());
        if (total == null) total = BigDecimal.ZERO;

        if (task.getSubTasks() != null) {
            for (Task subTask : task.getSubTasks()) {
                if (subTask.getUser().getId().equals(userId)) {
                    total = total.add(calculateTotalHours(subTask, userId));
                }
            }
        }
        return total;
    }

    /**
     * Convierte una entidad {@link WorkLog} a su DTO correspondiente.
     * El DTO omite la referencia a la tarea para evitar referencias circulares.
     */
    private WorkLogDTO toDTO(WorkLog workLog) {
        return new WorkLogDTO(
                workLog.getId(),
                workLog.getDate(),
                workLog.getActivityType(),
                workLog.getHours(),
                workLog.getNote()
        );
    }
}
