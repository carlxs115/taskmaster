package com.taskmaster.taskmasterbackend.repository;

import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests de {@link TaskRepository#findActiveRootTasksDueUntil}: filtros, orden,
 * aislamiento entre usuarios y carga del proyecto.
 *
 * <p>Usa la SQLite temporal que inyecta {@code validar.sh} (no hay H2 en el POM),
 * por eso no se reemplaza la base de datos de pruebas.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TaskRepositoryDueSoonTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 2, 10);
    private static final LocalDate LIMIT = TODAY.plusDays(3);
    private static final List<TaskStatus> CLOSED = List.of(TaskStatus.DONE, TaskStatus.CANCELLED);

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    @Test
    void incluyeSoloTareasRaizActivasHastaElLimite() {
        User user = user("vencimientos");
        Project activo = em.persist(project(user, "Activo", false));
        Project borrado = em.persist(project(user, "Borrado", true));

        // Incluidas
        Task vencida = em.persist(task(user, null, "Vencida", TODAY.minusDays(5), TaskStatus.TODO));
        Task hoy = em.persist(task(user, activo, "Hoy", TODAY, TaskStatus.IN_PROGRESS));
        Task enElLimite = em.persist(task(user, null, "En el límite", LIMIT, TaskStatus.SUBMITTED));

        // Excluidas
        em.persist(task(user, null, "Después del límite", LIMIT.plusDays(1), TaskStatus.TODO));
        em.persist(task(user, null, "Sin fecha", null, TaskStatus.TODO));
        em.persist(task(user, null, "Hecha", TODAY.minusDays(1), TaskStatus.DONE));
        em.persist(task(user, null, "Cancelada", TODAY, TaskStatus.CANCELLED));
        Task eliminada = task(user, null, "Eliminada", TODAY, TaskStatus.TODO);
        eliminada.setDeleted(true);
        em.persist(eliminada);
        em.persist(task(user, borrado, "De proyecto borrado", TODAY, TaskStatus.TODO));
        Task subtarea = task(user, null, "Subtarea", TODAY, TaskStatus.TODO);
        subtarea.setParentTask(hoy);
        em.persist(subtarea);

        em.flush();
        em.clear();

        List<Task> result = taskRepository.findActiveRootTasksDueUntil(user.getId(), LIMIT, CLOSED);

        assertThat(result)
                .extracting(Task::getId)
                .containsExactlyInAnyOrder(vencida.getId(), hoy.getId(), enElLimite.getId());
    }

    @Test
    void ordenaPorFechaYId() {
        User user = user("orden");
        Task mayorId = em.persist(task(user, null, "B", TODAY, TaskStatus.TODO));
        Task menorId = em.persist(task(user, null, "A", TODAY, TaskStatus.TODO));
        Task anterior = em.persist(task(user, null, "Anterior", TODAY.minusDays(2), TaskStatus.TODO));
        em.flush();
        em.clear();

        List<Task> result = taskRepository.findActiveRootTasksDueUntil(user.getId(), LIMIT, CLOSED);

        // mayorId se persistió primero, así que tiene el id menor de las dos con la misma fecha
        assertThat(result)
                .extracting(Task::getId)
                .containsExactly(anterior.getId(), mayorId.getId(), menorId.getId());
    }

    @Test
    void noDevuelveTareasDeOtroUsuario() {
        User user = user("propietario");
        User otro = user("otro");
        Task propia = em.persist(task(user, null, "Propia", TODAY.minusDays(1), TaskStatus.TODO));
        em.persist(task(otro, null, "Ajena", TODAY.minusDays(1), TaskStatus.TODO));
        em.flush();
        em.clear();

        List<Task> result = taskRepository.findActiveRootTasksDueUntil(user.getId(), LIMIT, CLOSED);

        assertThat(result).extracting(Task::getId).containsExactly(propia.getId());
    }

    @Test
    void cargaElProyectoEnLaMismaConsulta() {
        User user = user("proyecto");
        Project proyecto = em.persist(project(user, "TFC", false));
        Task deProyecto = em.persist(task(user, proyecto, "De proyecto", TODAY, TaskStatus.TODO));
        em.flush();
        em.clear();

        List<Task> result = taskRepository.findActiveRootTasksDueUntil(user.getId(), LIMIT, CLOSED);

        assertThat(result).hasSize(1);
        Task cargada = result.get(0);
        assertThat(cargada.getId()).isEqualTo(deProyecto.getId());
        assertThat(Hibernate.isInitialized(cargada.getProject())).isTrue();
        assertThat(cargada.getProject().getName()).isEqualTo("TFC");
    }

    private User user(String username) {
        return em.persist(User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build());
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

    private static Task task(User user, Project project, String title, LocalDate dueDate, TaskStatus status) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .dueDate(dueDate)
                .status(status)
                .user(user)
                .project(project)
                .build();
    }
}
