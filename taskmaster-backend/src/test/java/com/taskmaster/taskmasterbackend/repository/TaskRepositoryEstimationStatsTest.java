package com.taskmaster.taskmasterbackend.repository;

import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.model.enums.ActivityType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test del filtro de las tres consultas de la desviación de la estimación (FUN-4):
 * {@link TaskRepository#countActiveEstimatedTasksByStatusIn},
 * {@link TaskRepository#sumActiveEstimatedDurationByStatusIn} y
 * {@link WorkLogRepository#sumHoursOfActiveEstimatedTasksByStatusIn}.
 *
 * <p>Usa la SQLite temporal que inyecta {@code validar.sh} (no hay H2 en el POM),
 * por eso no se reemplaza la base de datos de pruebas.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TaskRepositoryEstimationStatsTest {

    private static final List<TaskStatus> TERMINADAS = List.of(TaskStatus.DONE, TaskStatus.SUBMITTED);

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private WorkLogRepository workLogRepository;

    @Test
    void cuentaYSumaSoloTareasActivasTerminadasConEstimacion() {
        User user = em.persist(user("estimacion"));
        User otro = em.persist(user("otro"));
        Project activo = em.persist(project(user, "Activo", false));
        Project borrado = em.persist(project(user, "Borrado", true));

        // Entran: A (con dos registros), B (de proyecto activo, entregada) y la subtarea S de A
        Task a = em.persist(task(user, null, null, "A", TaskStatus.DONE, "2", false));
        em.persist(workLog(a, "1.5"));
        em.persist(workLog(a, "1"));
        Task b = em.persist(task(user, activo, null, "B", TaskStatus.SUBMITTED, "3", false));
        em.persist(workLog(b, "2"));
        Task s = em.persist(task(user, null, a, "S", TaskStatus.DONE, "1", false));
        em.persist(workLog(s, "0.5"));

        // No entran: sin estimación, sin terminar, cancelada, eliminada, de proyecto en la papelera, de otro usuario
        em.persist(workLog(em.persist(task(user, null, null, "C", TaskStatus.DONE, null, false)), "5"));
        em.persist(workLog(em.persist(task(user, null, null, "D", TaskStatus.IN_PROGRESS, "4", false)), "1"));
        em.persist(task(user, null, null, "E", TaskStatus.TODO, "1", false));
        em.persist(workLog(em.persist(task(user, null, null, "F", TaskStatus.CANCELLED, "1", false)), "1"));
        em.persist(workLog(em.persist(task(user, null, null, "G", TaskStatus.DONE, "2", true)), "1"));
        em.persist(workLog(em.persist(task(user, borrado, null, "H", TaskStatus.DONE, "2", false)), "4"));
        em.persist(workLog(em.persist(task(otro, null, null, "I", TaskStatus.DONE, "5", false)), "3"));

        em.flush();
        em.clear();

        assertThat(taskRepository.countActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS)).isEqualTo(3);
        assertThat(taskRepository.sumActiveEstimatedDurationByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo("6");
        assertThat(workLogRepository.sumHoursOfActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo("5");
    }

    @Test
    void sinTareasDevuelveCero() {
        User user = em.persist(user("vacio"));
        em.flush();
        em.clear();

        assertThat(taskRepository.countActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS)).isZero();
        assertThat(taskRepository.sumActiveEstimatedDurationByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(workLogRepository.sumHoursOfActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void tareaSinRegistrosCuentaEnLaEstimacionPeroNoSumaHoras() {
        User user = em.persist(user("sinregistros"));
        em.persist(task(user, null, null, "Sin registros", TaskStatus.DONE, "2", false));
        em.flush();
        em.clear();

        assertThat(taskRepository.countActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS)).isEqualTo(1);
        assertThat(taskRepository.sumActiveEstimatedDurationByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo("2");
        assertThat(workLogRepository.sumHoursOfActiveEstimatedTasksByStatusIn(user.getId(), TERMINADAS))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    private static User user(String username) {
        return User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build();
    }

    private static Project project(User user, String name, boolean deleted) {
        return Project.builder()
                .name(name)
                .status(TaskStatus.TODO)
                .priority(TaskPriority.MEDIUM)
                .category(TaskCategory.PERSONAL)
                .user(user)
                .deleted(deleted)
                .build();
    }

    private static Task task(User user, Project project, Task parent, String title,
                             TaskStatus status, String estimated, boolean deleted) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .status(status)
                .user(user)
                .project(project)
                .parentTask(parent)
                .estimatedDuration(estimated != null ? new BigDecimal(estimated) : null)
                .deleted(deleted)
                .build();
    }

    private static WorkLog workLog(Task task, String hours) {
        return WorkLog.builder()
                .date(LocalDate.of(2026, 12, 1))
                .activityType(ActivityType.DEVELOPMENT)
                .hours(new BigDecimal(hours))
                .task(task)
                .build();
    }
}
