package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.request.UpdateProfileRequest;
import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.ActivityLog;
import com.taskmaster.taskmasterbackend.model.Project;
import com.taskmaster.taskmasterbackend.model.Task;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.UserSettings;
import com.taskmaster.taskmasterbackend.model.WorkLog;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.model.enums.ActivityType;
import com.taskmaster.taskmasterbackend.model.enums.TaskCategory;
import com.taskmaster.taskmasterbackend.model.enums.TaskPriority;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.model.enums.ThemeType;
import com.taskmaster.taskmasterbackend.repository.ActivityLogRepository;
import com.taskmaster.taskmasterbackend.repository.ProjectRepository;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import com.taskmaster.taskmasterbackend.security.UserDetailsServiceImpl;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Tests de {@link UserService} (CAL-4): registro, búsquedas, perfil, cambio de
 * contraseña y borrado de la cuenta. Las estadísticas están en
 * {@link UserServiceStatsTest}.
 *
 * <p>Usa los repositorios reales contra la SQLite temporal que inyecta
 * {@code validar.sh} y BCrypt con el coste mínimo; {@link ActivityLogService}
 * es un mock.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class UserServiceTest {

    private static final String CLAVE = "clave-actual";
    private static final LocalDate NACIMIENTO = LocalDate.of(2000, 1, 1);
    private static final String ERROR_ARROBA = "El nombre de usuario no puede contener @";

    @Autowired
    private TestEntityManager em;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ActivityLogRepository activityLogRepository;

    @Autowired
    private WorkLogRepository workLogRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private UserService userService;
    private ActivityLogService activityLogService;

    private User propietario;
    private User ajeno;

    @BeforeEach
    void setUp() {
        activityLogService = mock(ActivityLogService.class);
        userService = new UserService(userRepository, passwordEncoder, taskRepository, projectRepository,
                activityLogRepository, activityLogService, workLogRepository);

        propietario = em.persist(user("propietario"));
        ajeno = em.persist(user("ajeno"));
        em.flush();
        em.clear();
    }

    // -------------------------------------------------------------------------
    // Registro y búsqueda
    // -------------------------------------------------------------------------

    @Test
    void registerGuardaElUsuarioConLaClaveCifradaYLosAjustesPorDefecto() {
        Long id = userService.register("nuevo", "nuevo@example.com", "secreta1", NACIMIENTO).getId();
        em.flush();
        em.clear();

        User enBd = enBd(id);
        assertThat(enBd.getUsername()).isEqualTo("nuevo");
        assertThat(enBd.getEmail()).isEqualTo("nuevo@example.com");
        assertThat(enBd.getBirthDate()).isEqualTo(NACIMIENTO);
        assertThat(enBd.getPassword()).isNotEqualTo("secreta1");
        assertThat(passwordEncoder.matches("secreta1", enBd.getPassword())).isTrue();
        assertThat(enBd.getCreatedAt()).isNotNull();
        UserSettings ajustes = enBd.getSettings();
        assertThat(ajustes).isNotNull();
        assertThat(ajustes.getTrashRetentionDays()).isEqualTo(30);
        assertThat(ajustes.getTheme()).isEqualTo(ThemeType.AMATISTA);
    }

    @Test
    void registerConNombreRepetidoNoCreaNada() {
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("propietario", "otro@example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class);

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void registerConEmailRepetidoNoCreaNada() {
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("otro", "propietario@example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class);

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void registerConElEmailDeOtroComoNombreNoCreaNada() {
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("propietario@example.com", "otro@example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class)
                .hasMessage(ERROR_ARROBA);

        assertThat(userRepository.count()).isEqualTo(antes);
        assertThat(usuarioDelLogin("propietario@example.com")).isEqualTo("propietario");
    }

    @Test
    void registerConArrobaEnElNombreNoCreaNada() {
        long antes = userRepository.count();

        // El email de nadie, el propio y una arroba suelta
        for (String nombre : List.of("nadie@example.com", "nuevo@example.com", "@")) {
            assertThatThrownBy(() -> userService.register(nombre, "nuevo@example.com", CLAVE, NACIMIENTO))
                    .as(nombre)
                    .isInstanceOf(BusinessException.class)
                    .hasMessage(ERROR_ARROBA);
        }

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void registerConUnEmailQueEsElNombreDeOtroNoCreaNada() {
        cuentaAntigua("antigua@example.com", "contacto@example.com");
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("nuevo", "antigua@example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está registrado");

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void elLoginDeUnaCuentaAntiguaConElEmailDeOtroSigueSiendoElSuyo() {
        cuentaAntigua("ajeno@example.com", "contacto@example.com");

        assertThat(usuarioDelLogin("ajeno@example.com")).isEqualTo("ajeno@example.com");
        assertThat(usuarioDelLogin("ajeno")).isEqualTo("ajeno");
    }

    @Test
    void registerConElEmailDeOtroEnOtrasMayusculasNoCreaNada() {
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("otro", "PROPIETARIO@Example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está registrado");

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void registerComparaSinMayusculasTambienLasLetrasConTilde() {
        // El lower() de SQLite solo cambia las letras ASCII
        cuentaAntigua("jose", "josé@example.com");
        long antes = userRepository.count();

        assertThatThrownBy(() -> userService.register("otro", "JOSÉ@example.com", CLAVE, NACIMIENTO))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está registrado");

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void elLoginConElEmailNoDistingueMayusculas() {
        assertThat(usuarioDelLogin("PROPIETARIO@EXAMPLE.COM")).isEqualTo("propietario");
    }

    @Test
    void elLoginConDuplicadosAntiguosEntraEnLaCuentaDelEmailExacto() {
        cuentaAntigua("ana", "Ana@example.com");
        cuentaAntigua("ana2", "ana@example.com");

        assertThat(usuarioDelLogin("Ana@example.com")).isEqualTo("ana");
        assertThat(usuarioDelLogin("ana@example.com")).isEqualTo("ana2");
        assertThat(usuarioDelLogin("ana")).isEqualTo("ana");
        assertThat(usuarioDelLogin("ana2")).isEqualTo("ana2");
    }

    @Test
    void elLoginAmbiguoEntreDuplicadosAntiguosNoEligeCuenta() {
        cuentaAntigua("ana", "Ana@example.com");
        cuentaAntigua("ana2", "ana@example.com");

        assertThatThrownBy(() -> usuarioDelLogin("ANA@example.com"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void registerConClaveDeMasDe72BytesNoCreaNada() {
        long antes = userRepository.count();

        // 37 «ñ» son 37 caracteres pero 74 bytes: el límite es de bytes
        for (String larga : List.of("a".repeat(73), "ñ".repeat(37))) {
            assertThatThrownBy(() -> userService.register("nuevo", "nuevo@example.com", larga, NACIMIENTO))
                    .isInstanceOf(BusinessException.class);
        }

        assertThat(userRepository.count()).isEqualTo(antes);
    }

    @Test
    void registerAdmiteUnaClaveDe72Bytes() {
        String ascii = "a".repeat(72);
        String conTildes = "ñ".repeat(36);

        Long idAscii = userService.register("ascii", "ascii@example.com", ascii, NACIMIENTO).getId();
        Long idConTildes = userService.register("tildes", "tildes@example.com", conTildes, NACIMIENTO).getId();
        em.flush();
        em.clear();

        assertThat(passwordEncoder.matches(ascii, enBd(idAscii).getPassword())).isTrue();
        assertThat(passwordEncoder.matches(conTildes, enBd(idConTildes).getPassword())).isTrue();
    }

    @Test
    void findByUsernameDevuelveElUsuarioOLanzaNoEncontrado() {
        assertThat(userService.findByUsername("propietario").getId()).isEqualTo(propietario.getId());
        assertThatThrownBy(() -> userService.findByUsername("nadie"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void findByIdDevuelveElUsuarioOLanzaNoEncontrado() {
        assertThat(userService.findById(propietario.getId()).getUsername()).isEqualTo("propietario");
        assertThatThrownBy(() -> userService.findById(Long.MAX_VALUE))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // -------------------------------------------------------------------------
    // Perfil
    // -------------------------------------------------------------------------

    @Test
    void updateProfileCambiaLosDatosYRegistraLaActividad() {
        LocalDate nueva = LocalDate.of(1999, 5, 20);

        userService.updateProfile(propietario.getId(), "renombrado", "renombrado@example.com", nueva);
        em.flush();
        em.clear();

        User enBd = enBd(propietario.getId());
        assertThat(enBd.getUsername()).isEqualTo("renombrado");
        assertThat(enBd.getEmail()).isEqualTo("renombrado@example.com");
        assertThat(enBd.getBirthDate()).isEqualTo(nueva);
        verify(activityLogService).log(propietario.getId(), ActionType.PROFILE_UPDATED);
    }

    @Test
    void updateProfileConElNombreYElEmailPropiosNoFalla() {
        LocalDate nueva = LocalDate.of(1999, 5, 20);

        userService.updateProfile(propietario.getId(), "propietario", "propietario@example.com", nueva);
        em.flush();
        em.clear();

        assertThat(enBd(propietario.getId()).getBirthDate()).isEqualTo(nueva);
    }

    @Test
    void updateProfileConElNombreDeOtroNoCambiaNada() {
        assertThatThrownBy(() -> userService.updateProfile(propietario.getId(), "ajeno",
                "nuevo@example.com", LocalDate.of(1999, 5, 20)))
                .isInstanceOf(BusinessException.class);

        assertPerfilIntacto();
    }

    @Test
    void updateProfileConElEmailDeOtroNoCambiaNada() {
        assertThatThrownBy(() -> userService.updateProfile(propietario.getId(), "renombrado",
                "ajeno@example.com", LocalDate.of(1999, 5, 20)))
                .isInstanceOf(BusinessException.class);

        assertPerfilIntacto();
    }

    @Test
    void updateProfileConElEmailDeOtroComoNombreNoCambiaNada() {
        assertThatThrownBy(() -> userService.updateProfile(propietario.getId(), "ajeno@example.com",
                "nuevo@example.com", LocalDate.of(1999, 5, 20)))
                .isInstanceOf(BusinessException.class)
                .hasMessage(ERROR_ARROBA);

        assertPerfilIntacto();
        assertThat(usuarioDelLogin("ajeno@example.com")).isEqualTo("ajeno");
    }

    @Test
    void updateProfileConUnEmailQueEsElNombreDeOtroNoCambiaNada() {
        cuentaAntigua("antigua@example.com", "contacto@example.com");

        assertThatThrownBy(() -> userService.updateProfile(propietario.getId(), "renombrado",
                "antigua@example.com", LocalDate.of(1999, 5, 20)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está en uso");

        assertPerfilIntacto();
    }

    @Test
    void updateProfileDeUnaCuentaAntiguaConservaSuNombreConArroba() {
        Long id = cuentaAntigua("antigua@example.com", "contacto@example.com");
        LocalDate nueva = LocalDate.of(1999, 5, 20);

        userService.updateProfile(id, "antigua@example.com", "contacto2@example.com", nueva);
        em.flush();
        em.clear();

        User enBd = enBd(id);
        assertThat(enBd.getUsername()).isEqualTo("antigua@example.com");
        assertThat(enBd.getEmail()).isEqualTo("contacto2@example.com");
        assertThat(enBd.getBirthDate()).isEqualTo(nueva);
    }

    @Test
    void updateProfileDeUnaCuentaAntiguaAdmiteSuNombreComoEmail() {
        Long conserva = cuentaAntigua("antigua1@example.com", "contacto1@example.com");
        Long renombra = cuentaAntigua("antigua2@example.com", "contacto2@example.com");

        userService.updateProfile(conserva, "antigua1@example.com", "antigua1@example.com", NACIMIENTO);
        userService.updateProfile(renombra, "antigua2", "antigua2@example.com", NACIMIENTO);
        em.flush();
        em.clear();

        assertThat(enBd(conserva).getUsername()).isEqualTo("antigua1@example.com");
        assertThat(enBd(conserva).getEmail()).isEqualTo("antigua1@example.com");
        assertThat(enBd(renombra).getUsername()).isEqualTo("antigua2");
        assertThat(enBd(renombra).getEmail()).isEqualTo("antigua2@example.com");
    }

    @Test
    void updateProfileConElEmailDeOtroEnOtrasMayusculasNoCambiaNada() {
        assertThatThrownBy(() -> userService.updateProfile(propietario.getId(), "renombrado",
                "AJENO@example.com", LocalDate.of(1999, 5, 20)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está en uso");

        assertPerfilIntacto();
    }

    @Test
    void updateProfileCambiaSoloLasMayusculasDelEmailPropio() {
        userService.updateProfile(propietario.getId(), "propietario", "Propietario@Example.com", NACIMIENTO);
        em.flush();
        em.clear();

        assertThat(enBd(propietario.getId()).getEmail()).isEqualTo("Propietario@Example.com");
    }

    @Test
    void updateProfileDeUnDuplicadoAntiguoConservaSuEmail() {
        Long id = cuentaAntigua("ana", "Ana@example.com");
        cuentaAntigua("ana2", "ana@example.com");
        LocalDate nueva = LocalDate.of(1999, 5, 20);

        userService.updateProfile(id, "ana", "Ana@example.com", nueva);
        em.flush();
        em.clear();

        User enBd = enBd(id);
        assertThat(enBd.getEmail()).isEqualTo("Ana@example.com");
        assertThat(enBd.getBirthDate()).isEqualTo(nueva);
    }

    @Test
    void updateProfileDeUnDuplicadoAntiguoPuedeCambiarLasMayusculasDeSuEmail() {
        Long id = cuentaAntigua("ana", "Ana@example.com");
        Long otra = cuentaAntigua("ana2", "ana@example.com");

        userService.updateProfile(id, "ana", "ANA@example.com", NACIMIENTO);
        em.flush();
        em.clear();

        assertThat(enBd(id).getEmail()).isEqualTo("ANA@example.com");
        assertThat(enBd(otra).getEmail()).isEqualTo("ana@example.com");
    }

    @Test
    void updateProfileDeUnDuplicadoAntiguoNoTomaElEmailExactoDelOtro() {
        Long id = cuentaAntigua("ana", "Ana@example.com");
        Long otra = cuentaAntigua("ana2", "ana@example.com");

        assertThatThrownBy(() -> userService.updateProfile(id, "ana", "ana@example.com", NACIMIENTO))
                .isInstanceOf(BusinessException.class)
                .hasMessage("El email ya está en uso");
        em.flush();
        em.clear();

        assertThat(enBd(id).getEmail()).isEqualTo("Ana@example.com");
        assertThat(enBd(otra).getEmail()).isEqualTo("ana@example.com");
    }

    @Test
    void updateProfileRequestAdmiteUnNombreConArroba() {
        // Con un @Pattern en el DTO, las cuentas antiguas no podrían editar su perfil
        UpdateProfileRequest request =
                new UpdateProfileRequest("antigua@example.com", "contacto@example.com", NACIMIENTO);

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Seguridad de cuenta
    // -------------------------------------------------------------------------

    @Test
    void changePasswordSustituyeLaClaveYRegistraLaActividad() {
        userService.changePassword(propietario.getId(), CLAVE, "clave-nueva");
        em.flush();
        em.clear();

        String hash = enBd(propietario.getId()).getPassword();
        assertThat(passwordEncoder.matches("clave-nueva", hash)).isTrue();
        assertThat(passwordEncoder.matches(CLAVE, hash)).isFalse();
        verify(activityLogService).log(propietario.getId(), ActionType.PASSWORD_CHANGED);
    }

    @Test
    void changePasswordConLaClaveErroneaNoCambiaNada() {
        String antes = enBd(propietario.getId()).getPassword();

        assertThatThrownBy(() -> userService.changePassword(propietario.getId(), "erronea", "clave-nueva"))
                .isInstanceOf(BusinessException.class);
        em.flush();
        em.clear();

        assertThat(enBd(propietario.getId()).getPassword()).isEqualTo(antes);
        verifyNoInteractions(activityLogService);
    }

    @Test
    void changePasswordConClaveNuevaDeMasDe72BytesNoCambiaNada() {
        String antes = enBd(propietario.getId()).getPassword();

        for (String larga : List.of("a".repeat(73), "ñ".repeat(37))) {
            assertThatThrownBy(() -> userService.changePassword(propietario.getId(), CLAVE, larga))
                    .isInstanceOf(BusinessException.class);
        }
        em.flush();
        em.clear();

        assertThat(enBd(propietario.getId()).getPassword()).isEqualTo(antes);
        verifyNoInteractions(activityLogService);
    }

    @Test
    void changePasswordAdmiteUnaClaveDe72Bytes() {
        String nueva = "a".repeat(72);

        userService.changePassword(propietario.getId(), CLAVE, nueva);
        em.flush();
        em.clear();

        assertThat(passwordEncoder.matches(nueva, enBd(propietario.getId()).getPassword())).isTrue();
    }

    @Test
    void deleteAccountBorraTodoLoDelUsuarioYNadaDeOtros() {
        Datos propios = datosDe(propietario);
        Datos deOtro = datosDe(ajeno);
        em.flush();
        em.clear();

        userService.deleteAccount(propietario.getId(), CLAVE);
        em.flush();
        em.clear();

        assertThat(em.find(User.class, propietario.getId())).isNull();
        propios.filas().forEach(fila ->
                assertThat(em.find(fila.tipo(), fila.id())).as(fila.tipo().getSimpleName()).isNull());
        assertThat(em.find(User.class, ajeno.getId())).isNotNull();
        deOtro.filas().forEach(fila ->
                assertThat(em.find(fila.tipo(), fila.id())).as(fila.tipo().getSimpleName()).isNotNull());
    }

    @Test
    void deleteAccountConLaClaveErroneaNoBorraNada() {
        Datos propios = datosDe(propietario);
        em.flush();
        em.clear();

        assertThatThrownBy(() -> userService.deleteAccount(propietario.getId(), "erronea"))
                .isInstanceOf(BusinessException.class);
        em.flush();
        em.clear();

        assertThat(em.find(User.class, propietario.getId())).isNotNull();
        propios.filas().forEach(fila ->
                assertThat(em.find(fila.tipo(), fila.id())).as(fila.tipo().getSimpleName()).isNotNull());
    }

    @Test
    void lasOperacionesConUsuarioInexistenteLanzanNoEncontrado() {
        assertThatThrownBy(() -> userService.updateProfile(Long.MAX_VALUE, "x", "x@example.com", NACIMIENTO))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> userService.changePassword(Long.MAX_VALUE, CLAVE, "clave-nueva"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> userService.deleteAccount(Long.MAX_VALUE, CLAVE))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // -------------------------------------------------------------------------
    // Auxiliares
    // -------------------------------------------------------------------------

    /** Una fila persistida, identificada por su entidad y su id. */
    private record Fila(Class<?> tipo, Long id) {}

    /** Las filas de datos que cuelgan de un usuario. */
    private record Datos(List<Fila> filas) {}

    /**
     * Crea para el usuario ajustes, un proyecto, una tarea del proyecto, su subtarea,
     * una tarea personal, un registro de trabajo en cada tarea y una entrada de actividad.
     */
    private Datos datosDe(User usuario) {
        User dueno = em.find(User.class, usuario.getId());
        UserSettings ajustes = em.persist(UserSettings.builder().user(dueno).build());
        Project proyecto = em.persist(Project.builder()
                .name("Proyecto")
                .category(TaskCategory.PERSONAL)
                .status(TaskStatus.TODO)
                .priority(TaskPriority.MEDIUM)
                .user(dueno)
                .build());
        Task tarea = em.persist(task("Tarea", proyecto, null, dueno));
        Task subtarea = em.persist(task("Subtarea", proyecto, tarea, dueno));
        Task personal = em.persist(task("Personal", null, null, dueno));
        WorkLog deTarea = em.persist(registro(tarea));
        WorkLog deSubtarea = em.persist(registro(subtarea));
        WorkLog dePersonal = em.persist(registro(personal));
        ActivityLog actividad = em.persist(ActivityLog.builder()
                .user(dueno)
                .actionType(ActionType.TASK_CREATED)
                .build());

        return new Datos(List.of(
                new Fila(UserSettings.class, ajustes.getId()),
                new Fila(Project.class, proyecto.getId()),
                new Fila(Task.class, tarea.getId()),
                new Fila(Task.class, subtarea.getId()),
                new Fila(Task.class, personal.getId()),
                new Fila(WorkLog.class, deTarea.getId()),
                new Fila(WorkLog.class, deSubtarea.getId()),
                new Fila(WorkLog.class, dePersonal.getId()),
                new Fila(ActivityLog.class, actividad.getId())));
    }

    private void assertPerfilIntacto() {
        em.flush();
        em.clear();
        User enBd = enBd(propietario.getId());
        assertThat(enBd.getUsername()).isEqualTo("propietario");
        assertThat(enBd.getEmail()).isEqualTo("propietario@example.com");
        assertThat(enBd.getBirthDate()).isEqualTo(NACIMIENTO);
        verifyNoInteractions(activityLogService);
    }

    private User enBd(Long id) {
        return userRepository.findById(id).orElseThrow();
    }

    /** Nombre de la cuenta con la que entraría quien escribe ese texto en el login. */
    private String usuarioDelLogin(String identificador) {
        return new UserDetailsServiceImpl(userRepository).loadUserByUsername(identificador).getUsername();
    }

    /**
     * Persiste sin pasar por el servicio una cuenta anterior a las reglas actuales: con {@code @}
     * en el nombre (SEG-11) o con un email que solo difiere en mayúsculas del de otra (BUG-75).
     */
    private Long cuentaAntigua(String username, String email) {
        Long id = em.persist(user(username, email)).getId();
        em.flush();
        em.clear();
        return id;
    }

    private User user(String username) {
        return user(username, username + "@example.com");
    }

    private User user(String username, String email) {
        return User.builder()
                .username(username)
                .email(email)
                .password(passwordEncoder.encode(CLAVE))
                .birthDate(NACIMIENTO)
                .build();
    }

    private static Task task(String title, Project project, Task parent, User user) {
        return Task.builder()
                .title(title)
                .category(TaskCategory.PERSONAL)
                .priority(TaskPriority.MEDIUM)
                .status(TaskStatus.TODO)
                .user(user)
                .project(project)
                .parentTask(parent)
                .build();
    }

    private static WorkLog registro(Task task) {
        return WorkLog.builder()
                .date(LocalDate.of(2026, 11, 16))
                .activityType(ActivityType.DEVELOPMENT)
                .hours(new BigDecimal("1.5"))
                .task(task)
                .build();
    }
}
