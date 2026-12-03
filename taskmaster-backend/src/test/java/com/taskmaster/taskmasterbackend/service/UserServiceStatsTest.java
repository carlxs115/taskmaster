package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.response.UserStatsResponse;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.ActivityLogRepository;
import com.taskmaster.taskmasterbackend.repository.ProjectRepository;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests de {@link UserService#getStats}: conteos de tareas activas, tasa de completado
 * y desviación entre horas estimadas y registradas (FUN-4).
 *
 * @author Carlos
 */
@ExtendWith(MockitoExtension.class)
class UserServiceStatsTest {

    private static final Long USER_ID = 1L;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private ActivityLogRepository activityLogRepository;

    @Mock
    private ActivityLogService activityLogService;

    @Mock
    private WorkLogRepository workLogRepository;

    @InjectMocks
    private UserService userService;

    @Test
    void usaLosConteosDeTareasActivasYCalculaLaTasa() {
        when(taskRepository.countActiveTasks(USER_ID)).thenReturn(4L);
        when(taskRepository.countActiveTasksByStatus(USER_ID, TaskStatus.DONE)).thenReturn(1L);
        when(taskRepository.countActiveTasksByStatus(USER_ID, TaskStatus.TODO)).thenReturn(2L);
        when(taskRepository.countActiveTasksByStatus(USER_ID, TaskStatus.IN_PROGRESS)).thenReturn(1L);
        when(taskRepository.countActiveTasksByStatus(USER_ID, TaskStatus.CANCELLED)).thenReturn(0L);
        when(projectRepository.countByUserIdAndDeletedFalse(USER_ID)).thenReturn(1L);

        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getTotalTasks()).isEqualTo(4);
        assertThat(stats.getCompletedTasks()).isEqualTo(1);
        assertThat(stats.getPendingTasks()).isEqualTo(2);
        assertThat(stats.getInProgressTasks()).isEqualTo(1);
        assertThat(stats.getCancelledTasks()).isEqualTo(0);
        assertThat(stats.getTotalProjects()).isEqualTo(1);
        assertThat(stats.getCompletionRate()).isEqualTo(25);
        verify(taskRepository).countActiveTasks(USER_ID);
    }

    @Test
    void sinTareasLaTasaEsCero() {
        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getTotalTasks()).isZero();
        assertThat(stats.getCompletionRate()).isZero();
    }

    @Test
    void calculaLaDesviacionPositivaEnHorasYPorcentaje() {
        stubEstimacion(3L, "10", "12.5");

        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getEstimatedTaskCount()).isEqualTo(3);
        assertThat(stats.getEstimatedHours()).isEqualTo(new BigDecimal("10.00"));
        assertThat(stats.getLoggedHours()).isEqualTo(new BigDecimal("12.50"));
        assertThat(stats.getDeviationHours()).isEqualTo(new BigDecimal("2.50"));
        assertThat(stats.getDeviationPercent()).isEqualTo(25);
    }

    @Test
    void calculaLaDesviacionNegativa() {
        stubEstimacion(2L, "7", "6.5");

        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getDeviationHours()).isEqualTo(new BigDecimal("-0.50"));
        assertThat(stats.getDeviationPercent()).isEqualTo(-7);
    }

    @Test
    void redondeaElPorcentajeHalfUp() {
        stubEstimacion(1L, "3", "5");
        assertThat(userService.getStats(USER_ID).getDeviationPercent()).isEqualTo(67);

        stubEstimacion(1L, "3", "1");
        assertThat(userService.getStats(USER_ID).getDeviationPercent()).isEqualTo(-67);

        stubEstimacion(1L, "6", "6.03");
        assertThat(userService.getStats(USER_ID).getDeviationPercent()).isEqualTo(1);
    }

    @Test
    void normalizaLasSumasDeSqliteADosDecimales() {
        stubEstimacion(1L, "0.30000000000000004", "0.3");

        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getEstimatedHours()).isEqualTo(new BigDecimal("0.30"));
        assertThat(stats.getLoggedHours()).isEqualTo(new BigDecimal("0.30"));
        assertThat(stats.getDeviationHours()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(stats.getDeviationPercent()).isZero();
    }

    @Test
    void sinTareasConEstimacionNoHayPorcentaje() {
        stubEstimacion(0L, "0", "0");

        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getEstimatedTaskCount()).isZero();
        assertThat(stats.getEstimatedHours()).isEqualTo(new BigDecimal("0.00"));
        assertThat(stats.getLoggedHours()).isEqualTo(new BigDecimal("0.00"));
        assertThat(stats.getDeviationHours()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(stats.getDeviationPercent()).isNull();
    }

    @Test
    void sumasNulasCuentanComoCero() {
        // Sin stubs, Mockito devuelve null en las sumas: no debe haber NullPointerException
        UserStatsResponse stats = userService.getStats(USER_ID);

        assertThat(stats.getEstimatedHours()).isEqualTo(new BigDecimal("0.00"));
        assertThat(stats.getLoggedHours()).isEqualTo(new BigDecimal("0.00"));
        assertThat(stats.getDeviationPercent()).isNull();
    }

    @Test
    void usaLosEstadosTerminadosDoneYSubmitted() {
        userService.getStats(USER_ID);

        assertThat(UserService.FINISHED_STATUSES).containsExactly(TaskStatus.DONE, TaskStatus.SUBMITTED);
        verify(taskRepository).countActiveEstimatedTasksByStatusIn(USER_ID, UserService.FINISHED_STATUSES);
        verify(taskRepository).sumActiveEstimatedDurationByStatusIn(USER_ID, UserService.FINISHED_STATUSES);
        verify(workLogRepository).sumHoursOfActiveEstimatedTasksByStatusIn(USER_ID, UserService.FINISHED_STATUSES);
    }

    /** Stubea las tres consultas de la desviación con el conteo, lo estimado y lo registrado. */
    private void stubEstimacion(long count, String estimated, String logged) {
        when(taskRepository.countActiveEstimatedTasksByStatusIn(USER_ID, UserService.FINISHED_STATUSES))
                .thenReturn(count);
        when(taskRepository.sumActiveEstimatedDurationByStatusIn(USER_ID, UserService.FINISHED_STATUSES))
                .thenReturn(new BigDecimal(estimated));
        when(workLogRepository.sumHoursOfActiveEstimatedTasksByStatusIn(USER_ID, UserService.FINISHED_STATUSES))
                .thenReturn(new BigDecimal(logged));
    }
}
