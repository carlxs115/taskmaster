package com.taskmaster.taskmasterbackend.repository;

import com.taskmaster.taskmasterbackend.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repositorio de acceso a datos para la entidad {@link User}.
 *
 * <p>Además de las operaciones CRUD heredadas de {@link JpaRepository},
 * proporciona consultas para buscar usuarios por credenciales, verificar
 * disponibilidad de username y email, y recuperar rutas de avatares.</p>
 *
 * @author Carlos
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Busca un usuario por su nombre de usuario.
     * Usado en {@code UserDetailsServiceImpl.loadUserByUsername} y
     * {@code SecurityUtils.getUserId} para resolver el usuario autenticado.
     */
    Optional<User> findByUsername(String username);

    /**
     * Comprueba si ya existe un usuario con el nombre de usuario indicado.
     * Usado en {@code UserService.register} y {@code UserService.updateProfile}
     * para evitar duplicados antes de persistir.
     */
    boolean existsByUsername(String username);

    /**
     * Busca un usuario por su correo electrónico, distinguiendo mayúsculas.
     * Usado en {@code UserDetailsServiceImpl.loadUserByUsername} para permitir
     * el login con email además de con username.
     */
    Optional<User> findByEmail(String email);

    /**
     * Comprueba si ya existe un usuario con el correo electrónico indicado,
     * distinguiendo mayúsculas.
     * Usado en {@code UserService.updateProfile} para evitar duplicados antes de persistir.
     */
    boolean existsByEmail(String email);

    /**
     * Devuelve todas las rutas de avatar registradas en la base de datos.
     * Usado en {@code AvatarStorageService.cleanupOrphans} al arrancar la aplicación
     * para comparar con los ficheros en disco y eliminar los huérfanos.
     *
     * <p>El filtro {@code WHERE u.avatarPath IS NOT NULL} evita incluir usuarios
     * sin avatar en la lista de comparación.</p>
     *
     * @return lista de rutas relativas de avatar de todos los usuarios que tienen una
     */
    @Query("SELECT u.avatarPath FROM User u WHERE u.avatarPath IS NOT NULL")
    List<String> findAllAvatarPaths();

    /**
     * Devuelve los emails de todos los usuarios, sin cargar las entidades.
     * Usado en {@link #findEmailsIgnoringCase}.
     */
    @Query("SELECT u.email FROM User u")
    List<String> findAllEmails();

    /**
     * Devuelve los emails guardados que son iguales al indicado sin distinguir mayúsculas,
     * tal como están en la base de datos.
     * Usado en {@code UserService.register}, {@code UserService.updateProfile} y
     * {@code UserDetailsServiceImpl.loadUserByUsername}.
     *
     * <p>Se comparan en Java porque SQLite solo ignora las mayúsculas de las letras ASCII:
     * para él {@code É} y {@code é} son distintas.</p>
     *
     * <p>Puede devolver más de uno: las cuentas anteriores a esta regla (BUG-75) pueden
     * tener emails que solo difieren en mayúsculas.</p>
     */
    default List<String> findEmailsIgnoringCase(String email) {
        return findAllEmails().stream()
                .filter(email::equalsIgnoreCase)
                .toList();
    }
}
