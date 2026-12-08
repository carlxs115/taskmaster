package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.model.ActivityLog;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.repository.ActivityLogRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Tests de {@link ActivityLogService} (CAL-4): registro de eventos, historiales
 * de actividad, accesos y entidades, y limpieza de entradas antiguas.
 *
 * <p>Usa los repositorios reales contra la SQLite temporal que inyecta
 * {@code validar.sh}.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ActivityLogServiceTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private UserRepository userRepository;

    private ActivityLogService activityLogService;

    private User propietario;
    private User ajeno;

    @BeforeEach
    void setUp() {
        activityLogService = new ActivityLogService(activityLogRepository, userRepository);

        propietario = em.persist(user("propietario"));
        ajeno = em.persist(user("ajeno"));
        em.flush();
    }

    @Test
    void logCompletoGuardaTodosLosDatos() {
        LocalDateTime antes = LocalDateTime.now().minusMinutes(1);

        activityLogService.log(propietario.getId(), ActionType.TASK_STATUS_CHANGED, "TASK", 7L,
                "Informe", "TODO", "DONE");

        ActivityLog entrada = unicaEntrada();
        assertThat(entrada.getUser().getId()).isEqualTo(propietario.getId());
        assertThat(entrada.getActionType()).isEqualTo(ActionType.TASK_STATUS_CHANGED);
        assertThat(entrada.getEntityType()).isEqualTo("TASK");
        assertThat(entrada.getEntityId()).isEqualTo(7L);
        assertThat(entrada.getEntityName()).isEqualTo("Informe");
        assertThat(entrada.getOldValue()).isEqualTo("TODO");
        assertThat(entrada.getNewValue()).isEqualTo("DONE");
        assertThat(entrada.getCreatedAt()).isAfter(antes);
    }

    @Test
    void logSinValoresDejaAnteriorYNuevoANull() {
        activityLogService.log(propietario.getId(), ActionType.PROJECT_CREATED, "PROJECT", 3L, "Web");

        ActivityLog entrada = unicaEntrada();
        assertThat(entrada.getEntityType()).isEqualTo("PROJECT");
        assertThat(entrada.getEntityId()).isEqualTo(3L);
        assertThat(entrada.getEntityName()).isEqualTo("Web");
        assertThat(entrada.getOldValue()).isNull();
        assertThat(entrada.getNewValue()).isNull();
    }

    @Test
    void logSinEntidadDejaLosDatosDeEntidadANull() {
        activityLogService.log(propietario.getId(), ActionType.LOGIN);

        ActivityLog entrada = unicaEntrada();
        assertThat(entrada.getActionType()).isEqualTo(ActionType.LOGIN);
        assertThat(entrada.getEntityType()).isNull();
        assertThat(entrada.getEntityId()).isNull();
        assertThat(entrada.getEntityName()).isNull();
        assertThat(entrada.getOldValue()).isNull();
        assertThat(entrada.getNewValue()).isNull();
    }

    @Test
    void getActivityHistoryIncluyeLaActividadYNoLosAccesos() {
        for (ActionType tipo : ActionType.values()) {
            activityLogService.log(propietario.getId(), tipo);
        }
        em.flush();
        em.clear();

        assertThat(activityLogService.getActivityHistory(propietario.getId()))
                .extracting(ActivityLog::getActionType)
                .contains(
                        ActionType.TASK_CREATED, ActionType.TASK_EDITED,
                        ActionType.TASK_DELETED, ActionType.TASK_PERMANENTLY_DELETED,
                        ActionType.TASK_RESTORED, ActionType.TASK_STATUS_CHANGED,
                        ActionType.SUBTASK_CREATED, ActionType.SUBTASK_EDITED,
                        ActionType.SUBTASK_DELETED,
                        ActionType.PROJECT_CREATED, ActionType.PROJECT_EDITED,
                        ActionType.PROJECT_DELETED, ActionType.PROJECT_PERMANENTLY_DELETED,
                        ActionType.PROJECT_RESTORED, ActionType.PROJECT_STATUS_CHANGED,
                        ActionType.PROFILE_UPDATED)
                .doesNotContain(ActionType.LOGIN, ActionType.LOGOUT, ActionType.PASSWORD_CHANGED);
    }

    @Test
    void getActivityHistoryOrdenaPorFechaYExcluyeOtrosUsuarios() {
        Long antigua = entrada(propietario, ActionType.TASK_CREATED, "TASK", 1L, hace(3));
        Long reciente = entrada(propietario, ActionType.TASK_EDITED, "TASK", 1L, hace(1));
        Long intermedia = entrada(propietario, ActionType.TASK_DELETED, "TASK", 1L, hace(2));
        entrada(ajeno, ActionType.TASK_CREATED, "TASK", 2L, hace(1));

        assertThat(activityLogService.getActivityHistory(propietario.getId()))
                .extracting(ActivityLog::getId)
                .containsExactly(reciente, intermedia, antigua);
    }

    @Test
    void getAccessHistoryDevuelveSoloLosAccesosPropiosEnOrdenDescendente() {
        Long login = entrada(propietario, ActionType.LOGIN, null, null, hace(3));
        Long logout = entrada(propietario, ActionType.LOGOUT, null, null, hace(1));
        Long cambio = entrada(propietario, ActionType.PASSWORD_CHANGED, null, null, hace(2));
        entrada(propietario, ActionType.PROFILE_UPDATED, null, null, hace(1));
        entrada(ajeno, ActionType.LOGIN, null, null, hace(1));

        assertThat(activityLogService.getAccessHistory(propietario.getId()))
                .extracting(ActivityLog::getId)
                .containsExactly(logout, cambio, login);
    }

    @Test
    void getEntityHistoryFiltraPorUsuarioTipoEId() {
        Long creada = entrada(propietario, ActionType.TASK_CREATED, "TASK", 5L, hace(2));
        Long editada = entrada(propietario, ActionType.TASK_EDITED, "TASK", 5L, hace(1));
        entrada(propietario, ActionType.PROJECT_CREATED, "PROJECT", 5L, hace(1));
        entrada(propietario, ActionType.TASK_CREATED, "TASK", 6L, hace(1));
        entrada(ajeno, ActionType.TASK_EDITED, "TASK", 5L, hace(1));

        assertThat(activityLogService.getEntityHistory(propietario.getId(), "TASK", 5L))
                .extracting(ActivityLog::getId)
                .containsExactly(editada, creada);
    }

    @Test
    void getHistoryForEntitiesDevuelveLasDeLosIdsPedidos() {
        Long primera = entrada(propietario, ActionType.TASK_CREATED, "TASK", 5L, hace(3));
        Long segunda = entrada(propietario, ActionType.TASK_CREATED, "TASK", 6L, hace(1));
        Long tercera = entrada(propietario, ActionType.TASK_EDITED, "TASK", 5L, hace(2));
        entrada(propietario, ActionType.TASK_CREATED, "TASK", 7L, hace(1));
        entrada(propietario, ActionType.PROJECT_CREATED, "PROJECT", 5L, hace(1));
        entrada(ajeno, ActionType.TASK_CREATED, "TASK", 6L, hace(1));

        assertThat(activityLogService.getHistoryForEntities(propietario.getId(), "TASK", List.of(5L, 6L)))
                .extracting(ActivityLog::getId)
                .containsExactly(segunda, tercera, primera);
    }

    @Test
    void getHistoryForEntitiesConListaVaciaNoConsulta() {
        ActivityLogRepository repositorio = mock(ActivityLogRepository.class);
        ActivityLogService servicio = new ActivityLogService(repositorio, userRepository);

        assertThat(servicio.getHistoryForEntities(propietario.getId(), "TASK", List.of())).isEmpty();

        verifyNoInteractions(repositorio);
    }

    @Test
    void deleteOldEntriesBorraSoloLasDeMasDeSieteDias() {
        Long antiguaPropia = entrada(propietario, ActionType.TASK_CREATED, "TASK", 1L, hace(8));
        Long antiguaAjena = entrada(ajeno, ActionType.LOGIN, null, null, hace(8));
        Long recientePropia = entrada(propietario, ActionType.TASK_EDITED, "TASK", 1L, hace(6));
        Long recienteAjena = entrada(ajeno, ActionType.LOGOUT, null, null, hace(6));

        activityLogService.deleteOldEntries();
        em.flush();
        em.clear();

        assertThat(activityLogRepository.findById(antiguaPropia)).isEmpty();
        assertThat(activityLogRepository.findById(antiguaAjena)).isEmpty();
        assertThat(activityLogRepository.findById(recientePropia)).isPresent();
        assertThat(activityLogRepository.findById(recienteAjena)).isPresent();
    }

    // -------------------------------------------------------------------------
    // Auxiliares
    // -------------------------------------------------------------------------

    /** La única entrada del propietario, releída de la BD. */
    private ActivityLog unicaEntrada() {
        em.flush();
        em.clear();
        List<ActivityLog> entradas = em.getEntityManager()
                .createQuery("select a from ActivityLog a where a.user.id = :userId", ActivityLog.class)
                .setParameter("userId", propietario.getId())
                .getResultList();
        assertThat(entradas).hasSize(1);
        return entradas.get(0);
    }

    /**
     * Persiste una entrada y le fija la fecha con una actualización JPQL, porque
     * {@code createdAt} lo asigna {@code @PrePersist}. Devuelve su id.
     */
    private Long entrada(User usuario, ActionType tipo, String entityType, Long entityId, LocalDateTime fecha) {
        Long id = em.persist(ActivityLog.builder()
                .user(usuario)
                .actionType(tipo)
                .entityType(entityType)
                .entityId(entityId)
                .build()).getId();
        em.flush();
        em.getEntityManager()
                .createQuery("update ActivityLog a set a.createdAt = :fecha where a.id = :id")
                .setParameter("fecha", fecha)
                .setParameter("id", id)
                .executeUpdate();
        em.clear();
        return id;
    }

    private static LocalDateTime hace(int dias) {
        return LocalDateTime.now().minusDays(dias);
    }

    private static User user(String username) {
        return User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build();
    }
}
