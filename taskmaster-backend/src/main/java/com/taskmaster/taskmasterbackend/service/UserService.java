package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.dto.response.UserStatsResponse;
import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.enums.ActionType;
import com.taskmaster.taskmasterbackend.model.enums.TaskStatus;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.model.UserSettings;
import com.taskmaster.taskmasterbackend.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * Servicio que gestiona el registro, perfil y seguridad de los usuarios.
 *
 * <p>Al registrar un nuevo usuario se crea automáticamente su configuración
 * por defecto ({@link UserSettings}) con un periodo de retención de papelera
 * de 30 días y el tema visual por defecto.</p>
 *
 * @author Carlos
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    /** Estados de tarea terminada que entran en la desviación de la estimación (FUN-4). */
    static final List<TaskStatus> FINISHED_STATUSES = List.of(TaskStatus.DONE, TaskStatus.SUBMITTED);

    /** Longitud máxima que BCrypt admite al cifrar, en bytes UTF-8 (no en caracteres). */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final ActivityLogRepository activityLogRepository;
    private final ActivityLogService activityLogService;
    private final WorkLogRepository workLogRepository;
    private final AvatarStorageService avatarStorageService;

    // -------------------------------------------------------------------------
    // Registro y búsqueda
    // -------------------------------------------------------------------------

    /**
     * Registra un nuevo usuario en el sistema.
     *
     * <p>Pasos que realiza:</p>
     * <ol>
     *   <li>Valida que el username no contenga {@code @}</li>
     *   <li>Valida que el username y email no estén ya en uso, y que el email no sea
     *       el username de otra cuenta</li>
     *   <li>Cifra la contraseña con BCrypt</li>
     *   <li>Crea la configuración por defecto del usuario ({@link UserSettings})</li>
     *   <li>Persiste el usuario con su configuración en cascada</li>
     * </ol>
     *
     * @param password  contraseña en texto plano (se cifrará antes de persistir)
     * @throws BusinessException si el username contiene {@code @}, si el username o el
     *                           email ya están en uso, si el email es el username de otra
     *                           cuenta o si la contraseña supera los 72 bytes
     */
    @Transactional
    public User register(String username, String email, String password, LocalDate birthDate) {

        validateNewUsername(username);

        // Comprobamos unicidad antes de intentar persistir para dar mensajes claros
        if (userRepository.existsByUsername(username)) {
            throw new BusinessException("El nombre de usuario ya está en uso");
        }

        // Si el email fuera el username de otra cuenta, el login con él llevaría a esa otra
        if (userRepository.existsByEmail(email) || userRepository.existsByUsername(email)) {
            throw new BusinessException("El email ya está registrado");
        }

        UserSettings settings = UserSettings.builder().build();

        User user = User.builder()
                .username(username)
                .email(email)
                .password(encodePassword(password)) // Cifrado BCrypt
                .birthDate(birthDate)
                .settings(settings)
                .build();

        // La relación es bidireccional: UserSettings también necesita la referencia al usuario
        settings.setUser(user);

        // Al guardar user, JPA persiste también settings en cascada (CascadeType.ALL)
        return userRepository.save(user);
    }

    /**
     * Busca un usuario por su nombre de usuario.
     *
     * @throws ResourceNotFoundException si no existe ningún usuario con ese nombre
     */
    public User findByUsername(String username) {
        return userRepository.findByUsername(username)

                // Mensaje genérico para no confirmar qué usernames existen
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    /**
     * Busca un usuario por su identificador numérico.
     *
     * @throws ResourceNotFoundException si no existe ningún usuario con ese identificador
     */
    public User findById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con id: " + id));
    }

    // -------------------------------------------------------------------------
    // Perfil
    // -------------------------------------------------------------------------

    /**
     * Actualiza el perfil del usuario (username, email y fecha de nacimiento).
     * Valida que el nuevo username no contenga {@code @}, que el nuevo username y email no
     * estén en uso por otro usuario distinto y que el nuevo email no sea el username de otro.
     *
     * <p>Solo se validan los valores que cambian: una cuenta anterior a esta regla puede
     * conservar un username con {@code @}.</p>
     *
     * @throws BusinessException si el nuevo username contiene {@code @}, si el username o el
     *                           email ya están en uso por otro usuario o si el email es el
     *                           username de otro usuario
     */
    @Transactional
    public User updateProfile(Long userId, String username, String email, LocalDate birthDate) {
        User user = findById(userId);

        // Solo validamos si el valor ha cambiado respecto al actual.
        // Si el usuario envía su propio username actual, no debe fallar.
        if (!user.getUsername().equals(username)) {
            validateNewUsername(username);
            if (userRepository.existsByUsername(username)) {
                throw new BusinessException("El nombre de usuario ya está en uso");
            }
        }
        if (!user.getEmail().equals(email)) {
            // El email puede ser el username de la propia cuenta, pero no el de otra
            boolean isOtherUsername = !user.getUsername().equals(email) && userRepository.existsByUsername(email);
            if (isOtherUsername || userRepository.existsByEmail(email)) {
                throw new BusinessException("El email ya está en uso");
            }
        }

        user.setUsername(username);
        user.setEmail(email);
        user.setBirthDate(birthDate);

        User saved = userRepository.save(user);

        activityLogService.log(userId, ActionType.PROFILE_UPDATED);

        return saved;
    }

    /**
     * Comprueba que un username nuevo no contiene {@code @}, para que nunca pueda ser igual
     * a un email.
     *
     * <p>El login acepta username o email y busca antes por username: una cuenta llamada como
     * el email de otra impediría a esta entrar con su email.</p>
     *
     * @throws BusinessException si el username contiene {@code @}
     */
    private static void validateNewUsername(String username) {
        if (username.contains("@")) {
            throw new BusinessException("El nombre de usuario no puede contener @");
        }
    }

    // -------------------------------------------------------------------------
    // Estadísticas
    // -------------------------------------------------------------------------

    /**
     * Calcula y devuelve las estadísticas de actividad del usuario en tiempo real,
     * consultando directamente los contadores en base de datos para mayor eficiencia.
     *
     * <p>Las tareas de proyectos en la papelera no cuentan, igual que el proyecto
     * no cuenta en {@code totalProjects}.</p>
     *
     * <p>Desviación de la estimación (FUN-4): solo cuentan las tareas activas terminadas
     * (DONE o SUBMITTED) con duración estimada. Cada tarea aporta su estimación y sus propias
     * horas registradas (las subtareas son tareas más, así nada se cuenta dos veces).
     * {@code deviationHours} es registradas − estimadas y {@code deviationPercent} su
     * porcentaje sobre lo estimado (entero, half-up), {@code null} si no hay horas estimadas.</p>
     *
     * @return objeto con totales de tareas por estado, tasa de completado y desviación de la estimación
     */
    public UserStatsResponse getStats(Long userId) {

        // Contamos cada estado con queries individuales (filtran por usuario y proyecto activo)
        long total      = taskRepository.countActiveTasks(userId);
        long completed  = taskRepository.countActiveTasksByStatus(userId, TaskStatus.DONE);
        long pending    = taskRepository.countActiveTasksByStatus(userId, TaskStatus.TODO);
        long inProgress = taskRepository.countActiveTasksByStatus(userId, TaskStatus.IN_PROGRESS);
        long cancelled  = taskRepository.countActiveTasksByStatus(userId, TaskStatus.CANCELLED);
        long projects   = projectRepository.countByUserIdAndDeletedFalse(userId);

        // Tasa de completado: porcentaje de tareas completadas sobre el total.
        // Si no hay tareas evitamos división por cero devolviendo 0.
        int  rate       = total > 0 ? (int) (completed * 100 / total) : 0;

        // Desviación de la estimación (FUN-4): solo tareas activas terminadas con estimación,
        // cada una con sus propias horas (las subtareas son tareas más: nada se cuenta dos veces)
        long estimatedTasks = taskRepository.countActiveEstimatedTasksByStatusIn(userId, FINISHED_STATUSES);
        BigDecimal estimated = toHours(taskRepository.sumActiveEstimatedDurationByStatusIn(userId, FINISHED_STATUSES));
        BigDecimal logged    = toHours(workLogRepository.sumHoursOfActiveEstimatedTasksByStatusIn(userId, FINISHED_STATUSES));
        BigDecimal deviation = logged.subtract(estimated);
        // Sin horas estimadas no hay porcentaje: evitamos la división por cero devolviendo null
        Integer deviationPercent = estimated.signum() > 0
                ? deviation.multiply(BigDecimal.valueOf(100)).divide(estimated, 0, RoundingMode.HALF_UP).intValue()
                : null;

        return UserStatsResponse.builder()
                .totalTasks(total)
                .completedTasks(completed)
                .pendingTasks(pending)
                .inProgressTasks(inProgress)
                .cancelledTasks(cancelled)
                .totalProjects(projects)
                .completionRate(rate)
                .estimatedTaskCount(estimatedTasks)
                .estimatedHours(estimated)
                .loggedHours(logged)
                .deviationHours(deviation)
                .deviationPercent(deviationPercent)
                .build();
    }

    /** Normaliza una suma de horas de la BD: null → 0 y 2 decimales (SQLite puede devolver ruido de coma flotante). */
    private static BigDecimal toHours(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    // -------------------------------------------------------------------------
    // Seguridad de cuenta
    // -------------------------------------------------------------------------

    /**
     * Cambia la contraseña del usuario tras verificar la contraseña actual.
     *
     * @param currentPassword contraseña actual en texto plano para verificación
     * @param newPassword     nueva contraseña en texto plano (se cifrará con BCrypt)
     * @throws BusinessException si la contraseña actual no es correcta o si la nueva
     *                           supera los 72 bytes
     */
    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = findById(userId);

        // Comparamos la contraseña recibida contra el hash BCrypt almacenado.
        // BCrypt se encarga de aplicar la sal y comparar correctamente.
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new BusinessException("La contraseña actual no es correcta");
        }

        user.setPassword(encodePassword(newPassword));
        userRepository.save(user);

        activityLogService.log(userId, ActionType.PASSWORD_CHANGED);
        log.info("Contraseña actualizada para usuario id: {}", userId);
    }

    /**
     * Cifra una contraseña con BCrypt tras comprobar que no supera su límite.
     *
     * @throws BusinessException si la contraseña supera los 72 bytes
     */
    private String encodePassword(String rawPassword) {
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new BusinessException("La contraseña no puede superar los 72 bytes");
        }
        return passwordEncoder.encode(rawPassword);
    }

    /**
     * Elimina permanentemente la cuenta del usuario y todos sus datos asociados.
     *
     * <p>Gracias al {@code CascadeType.ALL} definido en {@link com.taskmaster.taskmasterbackend.model.User},
     * se eliminan automáticamente en cascada sus proyectos, tareas y configuración.
     * Los worklogs y logs de actividad se eliminan manualmente antes porque no están
     * en la cascada directa del usuario.</p>
     *
     * <p>El fichero del avatar se borra del disco una vez confirmada la baja. Si ese
     * borrado falla, la baja se mantiene y el fichero lo retira la limpieza del
     * siguiente arranque.</p>
     *
     * @param password contraseña actual para confirmar la operación
     * @throws BusinessException si la contraseña de confirmación no es correcta
     */
    @Transactional
    public void deleteAccount(Long userId, String password) {
        User user = findById(userId);

        // Requerimos confirmación con contraseña para evitar borrados accidentales
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new BusinessException("La contraseña no es correcta");
        }

        deleteAvatarFileAfterCommit(user.getAvatarPath());

        // Eliminamos worklogs y activity logs manualmente porque no están en la cascada
        // directa del usuario
        workLogRepository.deleteByTaskUserId(userId);
        activityLogRepository.deleteByUserId(userId);

        // Al borrar el usuario, JPA elimina en cascada proyectos, tareas y settings
        userRepository.delete(user);

        log.info("Cuenta eliminada para usuario id: {}", userId);
    }

    /**
     * Programa el borrado del fichero de avatar para cuando se confirme la transacción.
     */
    private void deleteAvatarFileAfterCommit(String filename) {
        if (filename == null) return;

        // Tras el commit: si la baja se deshace, la cuenta debe conservar su fichero.
        // El error no se propaga porque la cuenta ya está borrada y el cliente vería un 500.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    avatarStorageService.delete(filename);
                } catch (RuntimeException e) {
                    log.warn("No se pudo borrar el avatar {}: {}", filename, e.getMessage());
                }
            }
        });
    }
}
