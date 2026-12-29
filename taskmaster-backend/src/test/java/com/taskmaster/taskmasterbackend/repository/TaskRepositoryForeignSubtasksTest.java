package com.taskmaster.taskmasterbackend.repository;

import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test de {@link TaskRepository#detachForeignSubtasks} (SEG-15): solo se desvinculan las
 * subtareas cuyo dueño no es el de su tarea padre.
 *
 * <p>Usa la SQLite temporal que inyecta {@code validar.sh}.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TaskRepositoryForeignSubtasksTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    @Test
    void detachForeignSubtasksSoloDesvinculaLasDeOtroDueno() {
        User uno = em.persist(user("uno"));
        User otro = em.persist(user("otro"));
        Task padre = em.persist(task("Padre", null, uno));
        Task cruzada = em.persist(task("Cruzada", padre, otro));
        Task hijaDeLaCruzada = em.persist(task("Hija de la cruzada", cruzada, otro));
        Task normal = em.persist(task("Normal", padre, uno));
        Task huerfana = em.persist(task("Huérfana", null, otro));
        em.flush();
        // Padre inexistente: solo se puede crear por SQL
        long inexistente = huerfana.getId() + 1000;
        em.getEntityManager()
                .createNativeQuery("UPDATE tasks SET parent_task_id = ?1 WHERE id = ?2")
                .setParameter(1, inexistente)
                .setParameter(2, huerfana.getId())
                .executeUpdate();
        em.clear();

        assertThat(taskRepository.detachForeignSubtasks()).isEqualTo(1);
        assertThat(taskRepository.detachForeignSubtasks()).isZero();
        em.clear();

        assertThat(padreDe(cruzada)).isNull();
        assertThat(padreDe(hijaDeLaCruzada)).isEqualTo(cruzada.getId());
        assertThat(padreDe(normal)).isEqualTo(padre.getId());
        assertThat(padreDe(huerfana)).isEqualTo(inexistente);
    }

    @Test
    void detachForeignSubtasksQuitaLosDosEnlacesDeUnaCadena() {
        User uno = em.persist(user("uno"));
        User otro = em.persist(user("otro"));
        Task abuela = em.persist(task("Abuela", null, uno));
        Task madre = em.persist(task("Madre", abuela, otro));
        Task nieta = em.persist(task("Nieta", madre, uno));
        em.flush();
        em.clear();

        assertThat(taskRepository.detachForeignSubtasks()).isEqualTo(2);
        em.clear();

        assertThat(padreDe(madre)).isNull();
        assertThat(padreDe(nieta)).isNull();
    }

    /** Id del padre guardado en la columna, también si la tarea padre no existe. */
    private Long padreDe(Task task) {
        Object id = em.getEntityManager()
                .createNativeQuery("SELECT parent_task_id FROM tasks WHERE id = ?1")
                .setParameter(1, task.getId())
                .getSingleResult();
        return id == null ? null : ((Number) id).longValue();
    }

    private static User user(String username) {
        return User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build();
    }

    private static Task task(String title, Task parent, User user) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .priority(TaskPriority.MEDIUM)
                .status(TaskStatus.TODO)
                .user(user)
                .parentTask(parent)
                .build();
    }
}
