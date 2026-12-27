package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.WorkLogDTO;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.model.enums.ActivityType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests de {@link WorkLogService}.
 *
 * <p>Regresión de SEG-9: solo el propietario de una tarea puede leer sus
 * registros de trabajo y su total de horas; si la tarea es de otro usuario se
 * responde igual que si no existiera.</p>
 *
 * <p>CAL-4: alta, edición y borrado de registros, y total de horas. Las
 * escrituras sobre datos ajenos también responden como si no existieran (SEG-12)
 * y se comprueba que no cambia nada.</p>
 *
 * <p>Usa los repositorios reales contra la SQLite temporal que inyecta
 * {@code validar.sh}.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class WorkLogServiceTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private WorkLogRepository workLogRepository;

    private WorkLogService workLogService;

    private User propietario;
    private User ajeno;
    private Task padre;

    @BeforeEach
    void setUp() {
        workLogService = new WorkLogService(workLogRepository, taskRepository);

        propietario = em.persist(user("propietario"));
        ajeno = em.persist(user("ajeno"));
        padre = em.persist(task("Padre", null, propietario));
        Task subtarea = em.persist(task("Subtarea", padre, propietario));
        em.persist(registro(padre, "2.5", "nota del padre"));
        em.persist(registro(subtarea, "1.5", "nota de la subtarea"));
        em.flush();
        em.clear();
    }

    @Test
    void getByTaskDeOtroUsuarioLanzaNoEncontrada() {
        assertThatThrownBy(() -> workLogService.getByTask(padre.getId(), ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getTotalHoursDeOtroUsuarioLanzaNoEncontrada() {
        assertThatThrownBy(() -> workLogService.getTotalHours(padre.getId(), ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void tareaAjenaYTareaInexistenteDanElMismoMensaje() {
        long inexistente = maxTaskId() + 1000;

        assertThatThrownBy(() -> workLogService.getByTask(padre.getId(), ajeno.getId()))
                .hasMessage("Tarea no encontrada con id: " + padre.getId());
        assertThatThrownBy(() -> workLogService.getByTask(inexistente, ajeno.getId()))
                .hasMessage("Tarea no encontrada con id: " + inexistente);
        assertThatThrownBy(() -> workLogService.getTotalHours(inexistente, ajeno.getId()))
                .hasMessage("Tarea no encontrada con id: " + inexistente);
    }

    @Test
    void getByTaskDelPropietarioDevuelveSusRegistros() {
        List<WorkLogDTO> registros = workLogService.getByTask(padre.getId(), propietario.getId());

        assertThat(registros).hasSize(1);
        assertThat(registros.get(0).note()).isEqualTo("nota del padre");
        assertThat(registros.get(0).hours()).isEqualByComparingTo(new BigDecimal("2.5"));
    }

    @Test
    void getTotalHoursDelPropietarioSumaLasSubtareas() {
        assertThat(workLogService.getTotalHours(padre.getId(), propietario.getId()))
                .isEqualByComparingTo(new BigDecimal("4"));
    }

    @Test
    void createGuardaElRegistroEnLaTarea() {
        WorkLogDTO creado = workLogService.create(padre.getId(), dto(null, "0.5", "reunión"), propietario.getId());
        em.flush();
        em.clear();

        assertThat(creado.id()).isNotNull();
        assertThat(creado.note()).isEqualTo("reunión");
        WorkLog enBd = workLogRepository.findById(creado.id()).orElseThrow();
        assertThat(enBd.getDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(enBd.getActivityType()).isEqualTo(ActivityType.TEST);
        assertThat(enBd.getHours()).isEqualByComparingTo("0.5");
        assertThat(enBd.getNote()).isEqualTo("reunión");
        assertThat(enBd.getTask().getId()).isEqualTo(padre.getId());
    }

    @Test
    void createIgnoraElIdDelDto() {
        Long existente = registroDelPadre().getId();
        long antes = totalRegistros();

        WorkLogDTO creado = workLogService.create(padre.getId(), dto(existente, "0.5", "otro"), propietario.getId());
        em.flush();
        em.clear();

        assertThat(creado.id()).isNotEqualTo(existente);
        assertThat(totalRegistros()).isEqualTo(antes + 1);
        assertSinCambios(existente);
    }

    @Test
    void createEnTareaInexistenteLanzaNoEncontrada() {
        long inexistente = maxTaskId() + 1000;

        assertThatThrownBy(() -> workLogService.create(inexistente, dto(null, "0.5", "x"), propietario.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createEnTareaAjenaSeRechaza() {
        long antes = totalRegistros();

        assertThatThrownBy(() -> workLogService.create(padre.getId(), dto(null, "0.5", "x"), ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Tarea no encontrada con id: " + padre.getId());
        em.flush();
        em.clear();

        assertThat(totalRegistros()).isEqualTo(antes);
    }

    @Test
    void updateCambiaLosDatosSinCambiarDeTarea() {
        Long id = registroDelPadre().getId();
        WorkLog deLaSubtarea = registroDeLaSubtarea();
        long antes = totalRegistros();

        WorkLogDTO actualizado = workLogService.update(id, dto(deLaSubtarea.getId(), "0.25", "corregido"),
                propietario.getId());
        em.flush();
        em.clear();

        assertThat(actualizado.id()).isEqualTo(id);
        WorkLog enBd = workLogRepository.findById(id).orElseThrow();
        assertThat(enBd.getDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(enBd.getActivityType()).isEqualTo(ActivityType.TEST);
        assertThat(enBd.getHours()).isEqualByComparingTo("0.25");
        assertThat(enBd.getNote()).isEqualTo("corregido");
        assertThat(enBd.getTask().getId()).isEqualTo(padre.getId());
        assertThat(totalRegistros()).isEqualTo(antes);
        assertThat(workLogRepository.findById(deLaSubtarea.getId()).orElseThrow().getNote())
                .isEqualTo("nota de la subtarea");
    }

    @Test
    void updateDeUnRegistroInexistenteLanzaNoEncontrado() {
        assertThatThrownBy(() -> workLogService.update(Long.MAX_VALUE, dto(null, "0.5", "x"), propietario.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateDeUnRegistroAjenoSeRechazaSinCambios() {
        Long id = registroDelPadre().getId();

        assertThatThrownBy(() -> workLogService.update(id, dto(null, "0.5", "cambiado"), ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Registro de trabajo no encontrado con id: " + id);
        em.flush();
        em.clear();

        assertSinCambios(id);
    }

    @Test
    void deleteBorraSoloEseRegistro() {
        Long id = registroDelPadre().getId();
        Long otro = registroDeLaSubtarea().getId();

        workLogService.delete(id, propietario.getId());
        em.flush();
        em.clear();

        assertThat(workLogRepository.findById(id)).isEmpty();
        assertThat(workLogRepository.findById(otro)).isPresent();
    }

    @Test
    void deleteDeUnRegistroInexistenteLanzaNoEncontrado() {
        assertThatThrownBy(() -> workLogService.delete(Long.MAX_VALUE, propietario.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteDeUnRegistroAjenoSeRechaza() {
        Long id = registroDelPadre().getId();

        assertThatThrownBy(() -> workLogService.delete(id, ajeno.getId()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Registro de trabajo no encontrado con id: " + id);
        em.flush();
        em.clear();

        assertSinCambios(id);
    }

    @Test
    void getTotalHoursSumaTresNiveles() {
        Task subtarea = taskRepository.findByParentTaskId(padre.getId()).get(0);
        Task nieta = em.persist(task("Nieta", subtarea, propietario));
        em.persist(registro(nieta, "0.25", "nota de la nieta"));
        em.flush();
        em.clear();

        assertThat(workLogService.getTotalHours(padre.getId(), propietario.getId()))
                .isEqualByComparingTo("4.25");
    }

    @Test
    void getTotalHoursNoSumaLasSubtareasDeOtroUsuario() {
        Task ajena = em.persist(task("Ajena", em.find(Task.class, padre.getId()),
                em.find(User.class, ajeno.getId())));
        em.persist(registro(ajena, "3", "nota ajena"));
        em.flush();
        em.clear();

        assertThat(workLogService.getTotalHours(padre.getId(), propietario.getId()))
                .isEqualByComparingTo("4");
    }

    @Test
    void getTotalHoursSinRegistrosEsCero() {
        Task vacia = em.persist(task("Vacía", null, propietario));
        em.flush();
        em.clear();

        assertThat(workLogService.getTotalHours(vacia.getId(), propietario.getId()))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    private WorkLog registroDelPadre() {
        return workLogRepository.findByTaskId(padre.getId()).get(0);
    }

    private WorkLog registroDeLaSubtarea() {
        Task subtarea = taskRepository.findByParentTaskId(padre.getId()).get(0);
        return workLogRepository.findByTaskId(subtarea.getId()).get(0);
    }

    /** Comprueba que el registro del padre sigue como lo dejó {@code setUp}. */
    private void assertSinCambios(Long id) {
        WorkLog enBd = workLogRepository.findById(id).orElseThrow();
        assertThat(enBd.getDate()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(enBd.getActivityType()).isEqualTo(ActivityType.DEVELOPMENT);
        assertThat(enBd.getHours()).isEqualByComparingTo("2.5");
        assertThat(enBd.getNote()).isEqualTo("nota del padre");
        assertThat(enBd.getTask().getId()).isEqualTo(padre.getId());
    }

    private long totalRegistros() {
        Object total = em.getEntityManager().createNativeQuery("SELECT COUNT(*) FROM work_logs").getSingleResult();
        return ((Number) total).longValue();
    }

    private static WorkLogDTO dto(Long id, String horas, String nota) {
        return new WorkLogDTO(id, LocalDate.of(2026, 12, 1), ActivityType.TEST, new BigDecimal(horas), nota);
    }

    private long maxTaskId() {
        Object max = em.getEntityManager().createNativeQuery("SELECT MAX(id) FROM tasks").getSingleResult();
        return ((Number) max).longValue();
    }

    private static WorkLog registro(Task task, String horas, String nota) {
        return WorkLog.builder()
                .date(LocalDate.of(2026, 11, 16))
                .activityType(ActivityType.DEVELOPMENT)
                .hours(new BigDecimal(horas))
                .note(nota)
                .task(task)
                .build();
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
