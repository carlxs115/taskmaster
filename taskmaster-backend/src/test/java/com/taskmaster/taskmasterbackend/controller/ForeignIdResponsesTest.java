package com.taskmaster.taskmasterbackend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.taskmaster.taskmasterbackend.exception.GlobalExceptionHandler;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.model.enums.ActivityType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.repository.ProjectRepository;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import com.taskmaster.taskmasterbackend.security.SecurityUtils;
import com.taskmaster.taskmasterbackend.service.ActivityLogService;
import com.taskmaster.taskmasterbackend.service.ProjectService;
import com.taskmaster.taskmasterbackend.service.TaskService;
import com.taskmaster.taskmasterbackend.service.UserService;
import com.taskmaster.taskmasterbackend.service.WorkLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests de regresión de SEG-12: un id de otro usuario y uno que no existe dan la misma
 * respuesta (404 y el mismo cuerpo) en todos los endpoints de tareas, proyectos y
 * registros de trabajo que reciben un id, para no revelar qué identificadores existen.
 *
 * <p>Un endpoint nuevo que reciba un id debe añadirse a {@link #casos()}.</p>
 *
 * <p>Se montan los controladores en modo standalone, con los servicios y repositorios
 * reales contra la SQLite temporal que inyecta {@code validar.sh}.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ForeignIdResponsesTest {

    private static final String REGISTRO_JSON =
            "{\"date\":\"2026-12-01\",\"activityType\":\"TEST\",\"hours\":0.5,\"note\":\"x\"}";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private TestEntityManager em;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkLogRepository workLogRepository;

    private ActivityLogService activityLogService;
    private MockMvc mockMvc;

    private User usuario;
    private Task tareaPropia;
    private Task tareaAjena;
    private Task tareaAjenaEnPapelera;
    private Project proyectoAjeno;
    private Project proyectoAjenoEnPapelera;
    private WorkLog registroAjeno;

    @BeforeEach
    void setUp() {
        usuario = em.persist(user("usuario"));
        User otro = em.persist(user("otro"));
        tareaPropia = em.persist(task("Propia", usuario, null, false));
        tareaAjena = em.persist(task("Ajena", otro, null, false));
        tareaAjenaEnPapelera = em.persist(task("Ajena en la papelera", otro, null, true));
        proyectoAjeno = em.persist(project("Ajeno", otro, false));
        proyectoAjenoEnPapelera = em.persist(project("Ajeno en la papelera", otro, true));
        registroAjeno = em.persist(WorkLog.builder()
                .date(LocalDate.of(2026, 11, 16))
                .activityType(ActivityType.DEVELOPMENT)
                .hours(new BigDecimal("2.5"))
                .note("nota ajena")
                .task(tareaAjena)
                .build());
        em.flush();
        em.clear();

        activityLogService = mock(ActivityLogService.class);
        SecurityUtils securityUtils = mock(SecurityUtils.class);
        when(securityUtils.getUserId(any())).thenReturn(usuario.getId());

        UserDetails principal = org.springframework.security.core.userdetails.User
                .withUsername("usuario").password("x").roles("USER").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        ProjectService projectService = new ProjectService(
                projectRepository, mock(UserService.class), activityLogService, taskRepository);
        TaskService taskService = new TaskService(
                taskRepository, projectService, userRepository, activityLogService);
        WorkLogService workLogService = new WorkLogService(workLogRepository, taskRepository);

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new TaskController(projectService, taskService, securityUtils),
                        new ProjectController(projectService, securityUtils),
                        new WorkLogController(workLogService, securityUtils))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    static Stream<Caso> casos() {
        return Stream.of(
                // Tareas
                new Caso("GET tarea", TipoId.TAREA, (id, propia) -> get("/api/tasks/{id}", id)),
                new Caso("GET subtareas", TipoId.TAREA, (id, propia) -> get("/api/tasks/{id}/subtasks", id)),
                new Caso("GET todas las subtareas", TipoId.TAREA,
                        (id, propia) -> get("/api/tasks/{id}/subtasks/all", id)),
                new Caso("PUT tarea", TipoId.TAREA,
                        (id, propia) -> json(put("/api/tasks/{id}", id), "{\"title\":\"x\"}")),
                new Caso("PATCH estado de la tarea", TipoId.TAREA,
                        (id, propia) -> patch("/api/tasks/{id}/status", id).param("status", "DONE")),
                new Caso("DELETE tarea", TipoId.TAREA, (id, propia) -> delete("/api/tasks/{id}", id)),
                new Caso("DELETE definitivo de la tarea", TipoId.TAREA_EN_PAPELERA,
                        (id, propia) -> delete("/api/tasks/{id}/permanent", id)),
                new Caso("PUT restaurar tarea", TipoId.TAREA_EN_PAPELERA,
                        (id, propia) -> put("/api/tasks/{id}/restore", id)),
                new Caso("POST duplicar tarea", TipoId.TAREA,
                        (id, propia) -> post("/api/tasks/{id}/duplicate", id)),
                new Caso("POST tarea con parentTaskId", TipoId.TAREA,
                        (id, propia) -> json(post("/api/tasks"), "{\"title\":\"x\",\"parentTaskId\":" + id + "}")),

                // Dependencias
                new Caso("GET dependencias", TipoId.TAREA, (id, propia) -> get("/api/tasks/{id}/dependencies", id)),
                new Caso("POST dependencia, tarea", TipoId.TAREA,
                        (id, propia) -> post("/api/tasks/{id}/dependencies/{dependsOnId}", id, propia)),
                new Caso("POST dependencia, predecesora", TipoId.TAREA,
                        (id, propia) -> post("/api/tasks/{id}/dependencies/{dependsOnId}", propia, id)),
                new Caso("DELETE dependencia, tarea", TipoId.TAREA,
                        (id, propia) -> delete("/api/tasks/{id}/dependencies/{dependsOnId}", id, propia)),
                new Caso("DELETE dependencia, predecesora", TipoId.TAREA,
                        (id, propia) -> delete("/api/tasks/{id}/dependencies/{dependsOnId}", propia, id)),

                // Tareas de un proyecto
                new Caso("GET tareas del proyecto", TipoId.PROYECTO,
                        (id, propia) -> get("/api/tasks").param("projectId", id.toString())),
                new Caso("GET tareas del proyecto por estado", TipoId.PROYECTO,
                        (id, propia) -> get("/api/tasks/filter/status")
                                .param("projectId", id.toString()).param("status", "TODO")),
                new Caso("GET tareas del proyecto por prioridad", TipoId.PROYECTO,
                        (id, propia) -> get("/api/tasks/filter/priority")
                                .param("projectId", id.toString()).param("priority", "MEDIUM")),
                new Caso("GET todas las tareas del proyecto", TipoId.PROYECTO,
                        (id, propia) -> get("/api/tasks/project/{id}/all", id)),
                new Caso("GET ids de subtareas del proyecto", TipoId.PROYECTO,
                        (id, propia) -> get("/api/tasks/project/{id}/subtask-ids", id)),
                new Caso("POST tarea con projectId", TipoId.PROYECTO,
                        (id, propia) -> json(post("/api/tasks"), "{\"title\":\"x\",\"projectId\":" + id + "}")),

                // Proyectos
                new Caso("GET proyecto", TipoId.PROYECTO, (id, propia) -> get("/api/projects/{id}", id)),
                new Caso("PUT proyecto", TipoId.PROYECTO,
                        (id, propia) -> put("/api/projects/{id}", id)
                                .param("name", "x").param("category", "PERSONAL")),
                new Caso("DELETE proyecto", TipoId.PROYECTO, (id, propia) -> delete("/api/projects/{id}", id)),
                new Caso("PUT restaurar proyecto", TipoId.PROYECTO_EN_PAPELERA,
                        (id, propia) -> put("/api/projects/{id}/restore", id)),
                new Caso("DELETE definitivo del proyecto", TipoId.PROYECTO_EN_PAPELERA,
                        (id, propia) -> delete("/api/projects/{id}/permanent", id)),

                // Registros de trabajo
                new Caso("GET registros de la tarea", TipoId.TAREA,
                        (id, propia) -> get("/api/worklogs/task/{taskId}", id)),
                new Caso("GET total de horas de la tarea", TipoId.TAREA,
                        (id, propia) -> get("/api/worklogs/task/{taskId}/total", id)),
                new Caso("POST registro", TipoId.TAREA,
                        (id, propia) -> json(post("/api/worklogs/task/{taskId}", id), REGISTRO_JSON)),
                new Caso("PUT registro", TipoId.REGISTRO,
                        (id, propia) -> json(put("/api/worklogs/{id}", id), REGISTRO_JSON)),
                new Caso("DELETE registro", TipoId.REGISTRO, (id, propia) -> delete("/api/worklogs/{id}", id))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("casos")
    void unIdAjenoYUnoInexistenteDanLaMismaRespuesta(Caso caso) throws Exception {
        JsonNode ajeno = cuerpoDel404(caso, idAjeno(caso.tipo()));
        JsonNode inexistente = cuerpoDel404(caso, idInexistente(caso.tipo()));

        assertThat(ajeno).isEqualTo(inexistente);
        verifyNoInteractions(activityLogService);
    }

    @Test
    void elPropietarioLeeSuTareaYSusSubtareas() throws Exception {
        Long id = tareaPropia.getId();
        Task padre = em.find(Task.class, id);
        em.persist(task("Activa", usuario, padre, false));
        em.persist(task("Borrada", usuario, padre, true));
        em.flush();
        em.clear();

        mockMvc.perform(get("/api/tasks/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Propia"));
        mockMvc.perform(get("/api/tasks/{id}/subtasks", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value("Activa"));
        mockMvc.perform(get("/api/tasks/{id}/subtasks/all", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    /**
     * Hace la petición, exige un 404 y devuelve su cuerpo sin {@code timestamp} y con el
     * id pedido sustituido por un texto fijo, que es lo único que puede variar.
     */
    private JsonNode cuerpoDel404(Caso caso, Long id) throws Exception {
        MockHttpServletResponse respuesta = mockMvc
                .perform(caso.peticion().apply(id, tareaPropia.getId()))
                .andReturn().getResponse();
        assertThat(respuesta.getStatus()).isEqualTo(404);

        ObjectNode cuerpo = (ObjectNode) objectMapper.readTree(respuesta.getContentAsString(StandardCharsets.UTF_8));
        cuerpo.remove("timestamp");
        cuerpo.put("error", cuerpo.path("error").asText().replaceAll("\\b" + id + "\\b", "{id}"));
        return cuerpo;
    }

    private Long idAjeno(TipoId tipo) {
        return switch (tipo) {
            case TAREA -> tareaAjena.getId();
            case TAREA_EN_PAPELERA -> tareaAjenaEnPapelera.getId();
            case PROYECTO -> proyectoAjeno.getId();
            case PROYECTO_EN_PAPELERA -> proyectoAjenoEnPapelera.getId();
            case REGISTRO -> registroAjeno.getId();
        };
    }

    private Long idInexistente(TipoId tipo) {
        String tabla = switch (tipo) {
            case TAREA, TAREA_EN_PAPELERA -> "tasks";
            case PROYECTO, PROYECTO_EN_PAPELERA -> "projects";
            case REGISTRO -> "work_logs";
        };
        Object max = em.getEntityManager().createNativeQuery("SELECT MAX(id) FROM " + tabla).getSingleResult();
        return ((Number) max).longValue() + 1000;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static User user(String username) {
        return User.builder()
                .username(username)
                .email(username + "@example.com")
                .password("x")
                .birthDate(LocalDate.of(2000, 1, 1))
                .build();
    }

    private static Task task(String title, User owner, Task parent, boolean deleted) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .priority(TaskPriority.MEDIUM)
                .status(TaskStatus.TODO)
                .user(owner)
                .parentTask(parent)
                .deleted(deleted)
                .deletedAt(deleted ? LocalDateTime.now() : null)
                .build();
    }

    private static Project project(String name, User owner, boolean deleted) {
        return Project.builder()
                .name(name)
                .category(TaskCategory.PERSONAL)
                .priority(TaskPriority.MEDIUM)
                .status(TaskStatus.TODO)
                .user(owner)
                .deleted(deleted)
                .deletedAt(deleted ? LocalDateTime.now() : null)
                .build();
    }

    /** Tipo del id que se prueba en cada caso. */
    private enum TipoId { TAREA, TAREA_EN_PAPELERA, PROYECTO, PROYECTO_EN_PAPELERA, REGISTRO }

    /**
     * Un endpoint que recibe un id.
     *
     * @param peticion crea la petición a partir del id probado y del de la tarea propia
     */
    private record Caso(String nombre, TipoId tipo, BiFunction<Long, Long, MockHttpServletRequestBuilder> peticion) {
        @Override
        public String toString() {
            return nombre;
        }
    }
}
