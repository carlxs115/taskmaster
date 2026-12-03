package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.model.enums.ActivityType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Test de {@link TaskService#duplicateTask} (FUN-6): qué se copia, qué no, la
 * papelera, el propietario, el historial y el recorte del título.
 *
 * <p>Usa el {@link TaskRepository} real contra la SQLite temporal que inyecta
 * {@code validar.sh}; {@link ProjectService}, {@link UserRepository} y
 * {@link ActivityLogService} son mocks.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TaskServiceDuplicateTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    private TaskService taskService;
    private ProjectService projectService;
    private ActivityLogService activityLogService;

    private User propietario;
    private User ajeno;

    @BeforeEach
    void setUp() {
        projectService = mock(ProjectService.class);
        activityLogService = mock(ActivityLogService.class);
        taskService = new TaskService(taskRepository, projectService,
                mock(UserRepository.class), activityLogService);
        propietario = em.persist(user("duplicar"));
        ajeno = em.persist(user("duplicarajeno"));
    }

    @Test
    void duplicaLaTareaEnTodoConSufijoYMismosCampos() {
        Task original = task("Original", null, TaskStatus.DONE, false);
        original.setPriority(TaskPriority.HIGH);
        original.setCategory(TaskCategory.ESTUDIOS);
        original.setDescription("Descripción");
        original.setDueDate(LocalDate.of(2026, 12, 31));
        original.setEstimatedDuration(new BigDecimal("2.50"));
        em.persist(original);
        em.flush();

        Long copiaId = duplicar(original, "(copia)");

        Task copia = recargar(copiaId);
        assertThat(copia.getId()).isNotEqualTo(original.getId());
        assertThat(copia.getTitle()).isEqualTo("Original (copia)");
        assertThat(copia.getStatus()).isEqualTo(TaskStatus.TODO);
        assertThat(copia.getPriority()).isEqualTo(TaskPriority.HIGH);
        assertThat(copia.getCategory()).isEqualTo(TaskCategory.ESTUDIOS);
        assertThat(copia.getDescription()).isEqualTo("Descripción");
        assertThat(copia.getDueDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(copia.getEstimatedDuration()).isEqualByComparingTo("2.50");
        assertThat(copia.getParentTask()).isNull();
        assertThat(copia.getProject()).isNull();
        assertThat(copia.isDeleted()).isFalse();
        assertThat(copia.getUser().getId()).isEqualTo(propietario.getId());

        Task releido = recargar(original.getId());
        assertThat(releido.getStatus()).isEqualTo(TaskStatus.DONE);
        assertThat(releido.getTitle()).isEqualTo("Original");
    }

    @Test
    void copiaLasSubtareasActivasRecursivamenteEnTodoYSinSufijo() {
        Task original = em.persist(task("Original", null, TaskStatus.TODO, false));
        em.persist(task("S1", original, TaskStatus.DONE, false));
        Task s2 = em.persist(task("S2", original, TaskStatus.IN_PROGRESS, false));
        em.persist(task("S2a", s2, TaskStatus.TODO, false));
        em.persist(task("S3", original, TaskStatus.TODO, true));
        em.flush();

        Long copiaId = duplicar(original, "(copia)");

        List<Task> hijas = taskRepository.findByParentTaskIdAndDeletedFalse(copiaId);
        assertThat(hijas).extracting(Task::getTitle).containsExactlyInAnyOrder("S1", "S2");
        assertThat(hijas).extracting(Task::getStatus).containsOnly(TaskStatus.TODO);

        Task copiaS2 = hijas.stream().filter(t -> t.getTitle().equals("S2")).findFirst().orElseThrow();
        List<Task> nietas = taskRepository.findByParentTaskIdAndDeletedFalse(copiaS2.getId());
        assertThat(nietas).extracting(Task::getTitle).containsExactly("S2a");
        assertThat(nietas).extracting(Task::getStatus).containsExactly(TaskStatus.TODO);
        assertThat(taskRepository.findByParentTaskId(copiaId)).hasSize(2);

        List<Task> originales = taskRepository.findByParentTaskId(original.getId());
        assertThat(originales).extracting(Task::getTitle).containsExactlyInAnyOrder("S1", "S2", "S3");
        assertThat(originales).extracting(Task::getStatus)
                .containsExactlyInAnyOrder(TaskStatus.DONE, TaskStatus.IN_PROGRESS, TaskStatus.TODO);
    }

    @Test
    void duplicarUnaSubtareaLaDejaBajoElMismoPadre() {
        Task padre = em.persist(task("P", null, TaskStatus.TODO, false));
        Task sub = em.persist(task("S", padre, TaskStatus.TODO, false));
        em.flush();

        Long copiaId = duplicar(sub, "(copia)");

        Task copia = recargar(copiaId);
        assertThat(copia.getParentTask().getId()).isEqualTo(padre.getId());
        assertThat(copia.getTitle()).isEqualTo("S (copia)");
        assertThat(taskRepository.findByParentTaskIdAndDeletedFalse(padre.getId())).hasSize(2);
    }

    @Test
    void noCopiaDependenciasNiRegistrosDeTrabajo() {
        Task d = em.persist(task("D", null, TaskStatus.TODO, false));
        Task original = task("Original", null, TaskStatus.TODO, false);
        original.getDependencies().add(d);
        em.persist(original);
        Task e = task("E", null, TaskStatus.TODO, false);
        e.getDependencies().add(original);
        em.persist(e);
        em.persist(WorkLog.builder()
                .date(LocalDate.of(2026, 11, 16))
                .activityType(ActivityType.DEVELOPMENT)
                .hours(new BigDecimal("2.5"))
                .note("trabajo")
                .task(original)
                .build());
        em.flush();

        Long copiaId = duplicar(original, "(copia)");

        assertThat(recargar(copiaId).getDependencies()).isEmpty();
        assertThat(recargar(e.getId()).getDependencies())
                .extracting(Task::getId).containsExactly(original.getId());
        Long dependientesDeLaCopia = em.getEntityManager()
                .createQuery("select count(t) from Task t join t.dependencies dep where dep.id = :id", Long.class)
                .setParameter("id", copiaId)
                .getSingleResult();
        assertThat(dependientesDeLaCopia).isZero();
        Long registros = em.getEntityManager()
                .createQuery("select count(w) from WorkLog w where w.task.id = :id", Long.class)
                .setParameter("id", copiaId)
                .getSingleResult();
        assertThat(registros).isZero();
    }

    @Test
    void tareaDeProyectoConservaProyectoYCategoria() {
        Project proyecto = em.persist(Project.builder()
                .name("Proyecto")
                .category(TaskCategory.TRABAJO)
                .status(TaskStatus.TODO)
                .priority(TaskPriority.MEDIUM)
                .user(propietario)
                .deleted(false)
                .build());
        Task original = task("Original", null, TaskStatus.TODO, false);
        original.setProject(proyecto);
        original.setCategory(TaskCategory.TRABAJO);
        em.persist(original);
        em.flush();
        when(projectService.getProjectByIdAndUser(proyecto.getId(), propietario.getId())).thenReturn(proyecto);

        Long copiaId = duplicar(original, "(copia)");

        Task copia = recargar(copiaId);
        assertThat(copia.getProject().getId()).isEqualTo(proyecto.getId());
        assertThat(copia.getCategory()).isEqualTo(TaskCategory.TRABAJO);
    }

    @Test
    void tareaEnLaPapeleraNoSeDuplica() {
        Task original = em.persist(task("Borrada", null, TaskStatus.TODO, true));
        em.flush();
        long antes = taskRepository.count();

        assertThatThrownBy(() -> taskService.duplicateTask(original.getId(), "(copia)", propietario.getId()))
                .isInstanceOf(BusinessException.class);
        assertThat(taskRepository.count()).isEqualTo(antes);
    }

    @Test
    void subtareaConPadreEnLaPapeleraNoSeDuplica() {
        Task padre = em.persist(task("Padre borrado", null, TaskStatus.TODO, true));
        Task sub = em.persist(task("Activa", padre, TaskStatus.TODO, false));
        em.flush();

        assertThatThrownBy(() -> taskService.duplicateTask(sub.getId(), "(copia)", propietario.getId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void tareaDeProyectoEnLaPapeleraNoSeDuplica() {
        Project proyecto = em.persist(Project.builder()
                .name("Proyecto borrado")
                .category(TaskCategory.TRABAJO)
                .status(TaskStatus.TODO)
                .priority(TaskPriority.MEDIUM)
                .user(propietario)
                .deleted(true)
                .deletedAt(LocalDateTime.now())
                .build());
        Task original = task("Original", null, TaskStatus.TODO, false);
        original.setProject(proyecto);
        em.persist(original);
        em.flush();
        when(projectService.getProjectByIdAndUser(proyecto.getId(), propietario.getId()))
                .thenThrow(new ResourceNotFoundException("Proyecto no encontrado"));
        long antes = taskRepository.count();

        assertThatThrownBy(() -> taskService.duplicateTask(original.getId(), "(copia)", propietario.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(taskRepository.count()).isEqualTo(antes);
    }

    @Test
    void tareaDeOtroUsuarioNoSeDuplica() {
        Task original = em.persist(task("Original", null, TaskStatus.TODO, false));
        em.flush();
        long antes = taskRepository.count();

        assertThatThrownBy(() -> taskService.duplicateTask(original.getId(), "(copia)", ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> taskService.duplicateTask(original.getId() + 100_000, "(copia)", propietario.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(taskRepository.count()).isEqualTo(antes);
    }

    @Test
    void registraLaCreacionConLosTiposExistentes() {
        Task original = em.persist(task("Original", null, TaskStatus.TODO, false));
        em.persist(task("Hija", original, TaskStatus.TODO, false));
        em.flush();

        Long copiaId = duplicar(original, "(copia)");

        Long uid = propietario.getId();
        verify(activityLogService).log(uid, ActionType.TASK_CREATED, "TASK", copiaId, "Original (copia)");
        verify(activityLogService).log(eq(uid), eq(ActionType.SUBTASK_CREATED), eq("SUBTASK"), anyLong(), eq("Hija"));
        verifyNoMoreInteractions(activityLogService);
    }

    @Test
    void copyTitleAnadeElSufijoYRecortaSinPartirEmojis() {
        assertThat(TaskService.copyTitle("A", null)).isEqualTo("A");
        assertThat(TaskService.copyTitle("A", "  ")).isEqualTo("A");
        assertThat(TaskService.copyTitle("A", " (copy) ")).isEqualTo("A (copy)");

        String largo = "x".repeat(300);
        String recortado = TaskService.copyTitle(largo, "(copia)");
        assertThat(recortado).hasSize(TaskService.MAX_TITLE_LENGTH).endsWith(" (copia)");

        // El emoji ocupa las posiciones 246-247; el corte cae en 247, en medio del par
        String conEmoji = "x".repeat(246) + "😀" + "y".repeat(20);
        String resultado = TaskService.copyTitle(conEmoji, "(copia)");
        assertThat(resultado.length()).isLessThanOrEqualTo(TaskService.MAX_TITLE_LENGTH);
        assertThat(resultado).endsWith(" (copia)");
        char previo = resultado.charAt(resultado.length() - " (copia)".length() - 1);
        assertThat(Character.isHighSurrogate(previo)).isFalse();
    }

    // -------------------------------------------------------------------------
    // Auxiliares
    // -------------------------------------------------------------------------

    private Long duplicar(Task original, String sufijo) {
        Long id = taskService.duplicateTask(original.getId(), sufijo, propietario.getId()).getId();
        em.flush();
        em.clear();
        return id;
    }

    private Task recargar(Long id) {
        return taskRepository.findById(id).orElseThrow();
    }

    private static User user(String username) {
        return User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build();
    }

    private Task task(String title, Task parent, TaskStatus status, boolean deleted) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .priority(TaskPriority.MEDIUM)
                .status(status)
                .user(propietario)
                .parentTask(parent)
                .deleted(deleted)
                .deletedAt(deleted ? LocalDateTime.now() : null)
                .build();
    }
}
