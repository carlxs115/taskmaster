package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.WorkLogDTO;
import com.taskmaster.taskmasterbackend.exception.BusinessException;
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
 * sus subtareas de forma recursiva.</p>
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
     * @throws ResourceNotFoundException si no existe ninguna tarea con ese identificador
     * @throws BusinessException         si la tarea no pertenece al usuario autenticado
     */
    @Transactional
    public WorkLogDTO create(Long taskId, WorkLogDTO dto, Long userId) {
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tarea no encontrada con id: " + taskId));

        if (!task.getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permiso para registrar trabajo en esta tarea");
        }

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
     * @throws ResourceNotFoundException si no existe ningún registro con ese identificador
     * @throws BusinessException         si el registro no pertenece al usuario autenticado
     */
    @Transactional
    public WorkLogDTO update(Long id, WorkLogDTO dto, Long userId) {
        WorkLog workLog = workLogRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Registro de trabajo no encontrado con id: " + id));

        if (!workLog.getTask().getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permiso para modificar este registro");
        }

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
     * @throws ResourceNotFoundException si no existe ningún registro con ese identificador
     * @throws BusinessException         si el registro no pertenece al usuario autenticado
     */
    @Transactional
    public void delete(Long id, Long userId) {
        WorkLog workLog = workLogRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Registro de trabajo no encontrado con id: " + id));

        if (!workLog.getTask().getUser().getId().equals(userId)) {
            throw new BusinessException("No tienes permiso para eliminar este registro");
        }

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
     * incluyendo todas sus subtareas de forma recursiva.
     *
     * @param taskId identificador de la tarea raíz
     * @throws ResourceNotFoundException si la tarea no existe o no pertenece al usuario
     */
    @Transactional(readOnly = true)
    public BigDecimal getTotalHours(Long taskId, Long userId) {
        // Las subtareas siempre son del mismo usuario que su tarea padre, así que
        // basta con comprobar el propietario de la tarea raíz
        Task task = findOwnedTask(taskId, userId);

        return calculateTotalHours(task);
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
     * Suma las horas registradas en una tarea y todas sus subtareas recursivamente.
     */
    private BigDecimal calculateTotalHours(Task task) {
        BigDecimal total = workLogRepository.sumHoursByTaskId(task.getId());
        if (total == null) total = BigDecimal.ZERO;

        if (task.getSubTasks() != null) {
            for (Task subTask : task.getSubTasks()) {
                total = total.add(calculateTotalHours(subTask));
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
