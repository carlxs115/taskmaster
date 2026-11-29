package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.response.DueTaskResponse;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests de {@link TaskService#getDueSoonTasks}: límite de fechas, estados cerrados y mapeo a DTO.
 *
 * @author Carlos
 */
@ExtendWith(MockitoExtension.class)
class TaskServiceDueSoonTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 2, 10);

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private ProjectService projectService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ActivityLogService activityLogService;

    @InjectMocks
    private TaskService taskService;

    @Test
    @SuppressWarnings("unchecked")
    void consultaHastaTresDiasDespuesDeHoySinEstadosCerrados() {
        when(taskRepository.findActiveRootTasksDueUntil(any(), any(), any())).thenReturn(List.of());

        taskService.getDueSoonTasks(1L, TODAY);

        ArgumentCaptor<Collection<TaskStatus>> cerrados = ArgumentCaptor.forClass(Collection.class);
        verify(taskRepository).findActiveRootTasksDueUntil(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(LocalDate.of(2026, 2, 13)),
                cerrados.capture());
        assertThat(cerrados.getValue()).containsExactlyInAnyOrder(TaskStatus.DONE, TaskStatus.CANCELLED);
    }

    @Test
    void mapeaProyectoYTareaPersonal() {
        Project proyecto = Project.builder().id(5L).name("TFC").build();
        Task deProyecto = Task.builder()
                .id(1L).title("Memoria").dueDate(TODAY.minusDays(2))
                .status(TaskStatus.IN_PROGRESS).priority(TaskPriority.HIGH)
                .category(TaskCategory.ESTUDIOS).project(proyecto)
                .build();
        Task personal = Task.builder()
                .id(2L).title("Compra").dueDate(TODAY)
                .status(TaskStatus.TODO).priority(TaskPriority.LOW)
                .category(TaskCategory.PERSONAL)
                .build();
        when(taskRepository.findActiveRootTasksDueUntil(any(), any(), any()))
                .thenReturn(List.of(deProyecto, personal));

        List<DueTaskResponse> result = taskService.getDueSoonTasks(1L, TODAY);

        assertThat(result).containsExactly(
                new DueTaskResponse(1L, "Memoria", TODAY.minusDays(2), TaskStatus.IN_PROGRESS,
                        TaskPriority.HIGH, TaskCategory.ESTUDIOS, 5L, "TFC"),
                new DueTaskResponse(2L, "Compra", TODAY, TaskStatus.TODO,
                        TaskPriority.LOW, TaskCategory.PERSONAL, null, null));
    }

    @Test
    void sinTareasDevuelveListaVacia() {
        when(taskRepository.findActiveRootTasksDueUntil(any(), any(), any())).thenReturn(List.of());

        assertThat(taskService.getDueSoonTasks(1L, TODAY)).isEmpty();
    }
}
