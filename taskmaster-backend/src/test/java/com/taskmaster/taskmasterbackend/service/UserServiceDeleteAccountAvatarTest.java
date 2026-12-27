package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.config.AvatarStorageProperties;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.repository.ActivityLogRepository;
import com.taskmaster.taskmasterbackend.repository.ProjectRepository;
import com.taskmaster.taskmasterbackend.repository.TaskRepository;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import com.taskmaster.taskmasterbackend.repository.WorkLogRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Tests del borrado del fichero del avatar en la baja de cuenta (SEG-14).
 *
 * <p>El fichero se borra tras el commit, así que hacen falta commits reales: corre sin la
 * transacción del test ({@code NOT_SUPPORTED}) y envuelve la llamada en un
 * {@link TransactionTemplate}, que reproduce la transacción que abre {@code @Transactional}
 * en el bean real. Como sí confirma transacciones, limpia en {@code @AfterEach} lo que crea.
 * {@link #deleteAccountEsTransaccional()} garantiza que el método sigue llevando la
 * anotación, para que estos tests representen el comportamiento real.</p>
 *
 * @author Carlos
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UserServiceDeleteAccountAvatarTest {

    private static final String CLAVE = "clave-actual";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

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
    @Autowired
    private PlatformTransactionManager transactionManager;

    /** Directorio propio: {@code init()} borra del directorio lo que no esté referenciado. */
    @TempDir
    private Path tempDir;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private AvatarStorageService storage;
    private UserService userService;
    private TransactionTemplate transaction;
    private User usuario;
    private Path fichero;

    @BeforeEach
    void setUp() throws IOException {
        Path avatarsDir = tempDir.resolve("avatars");
        AvatarStorageProperties properties = new AvatarStorageProperties();
        properties.setAvatarsDir(avatarsDir.toString());
        storage = new AvatarStorageService(properties, userRepository);
        storage.init();
        userService = servicio(storage);
        transaction = new TransactionTemplate(transactionManager);

        String avatar = storage.save(PNG, "png");
        fichero = avatarsDir.resolve(avatar);
        usuario = userRepository.save(User.builder()
                .username("usuario-baja-avatar")
                .email("usuario-baja-avatar@example.com")
                .password(passwordEncoder.encode(CLAVE))
                .birthDate(LocalDate.of(2000, 1, 1))
                .avatarPath(avatar)
                .build());
    }

    @AfterEach
    void limpiar() {
        transaction.executeWithoutResult(status -> userRepository.deleteById(usuario.getId()));
    }

    @Test
    void laBajaBorraElAvatarTrasElCommit() {
        transaction.executeWithoutResult(status -> {
            userService.deleteAccount(usuario.getId(), CLAVE);
            assertThat(fichero).exists();
        });

        assertThat(fichero).doesNotExist();
        assertThat(userRepository.existsById(usuario.getId())).isFalse();
    }

    @Test
    void siLaBajaSeDeshaceElAvatarSeConserva() {
        transaction.executeWithoutResult(status -> {
            userService.deleteAccount(usuario.getId(), CLAVE);
            status.setRollbackOnly();
        });

        assertThat(userRepository.existsById(usuario.getId())).isTrue();
        assertThat(fichero).exists();
    }

    @Test
    void unFalloAlBorrarElAvatarNoRompeLaBaja() {
        AvatarStorageService roto = mock(AvatarStorageService.class);
        doThrow(new IllegalStateException("fallo simulado")).when(roto).delete(anyString());
        UserService conFallo = servicio(roto);

        assertThatCode(() -> transaction.executeWithoutResult(
                status -> conFallo.deleteAccount(usuario.getId(), CLAVE)))
                .doesNotThrowAnyException();

        assertThat(userRepository.existsById(usuario.getId())).isFalse();
        verify(roto).delete(usuario.getAvatarPath());
    }

    @Test
    void deleteAccountEsTransaccional() throws NoSuchMethodException {
        assertThat(UserService.class
                .getMethod("deleteAccount", Long.class, String.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    private UserService servicio(AvatarStorageService avatares) {
        return new UserService(userRepository, passwordEncoder, taskRepository, projectRepository,
                activityLogRepository, mock(ActivityLogService.class), workLogRepository, avatares);
    }
}
