package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;

/**
 * Servicio que gestiona las fotos de perfil de los usuarios.
 *
 * <p>Coordina la validación del fichero subido, el almacenamiento físico
 * a través de {@link AvatarStorageService} y la actualización del campo
 * {@code avatarPath} en la entidad {@link User}.</p>
 *
 * @author Carlos
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvatarService {

    private final UserRepository userRepository;
    private final AvatarStorageService storageService;

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/png", "image/jpeg");

    /** Primeros bytes de todo fichero PNG. */
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** Primeros bytes de todo fichero JPEG; el cuarto varía entre JFIF, Exif y otros. */
    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private static final String TYPE_NOT_ALLOWED_MESSAGE =
            "Tipo de fichero no permitido. Solo se aceptan PNG y JPEG.";

    /** Tamaño máximo permitido en bytes (2 MB). */
    private static final long MAX_SIZE_BYTES = 2 * 1024 * 1024;

    // -------------------------------------------------------------------------
    // Operaciones de avatar
    // -------------------------------------------------------------------------

    /**
     * Sube o reemplaza la foto de perfil de un usuario.
     *
     * <p>Pasos que realiza:</p>
     * <ol>
     *   <li>Valida el fichero (tamaño, tipo MIME declarado y firma)</li>
     *   <li>Guarda el nuevo fichero en disco con nombre UUID</li>
     *   <li>Actualiza el campo {@code avatarPath} del usuario en BD</li>
     *   <li>Elimina el fichero anterior tras el commit, si existía</li>
     * </ol>
     *
     * <p>El anterior no se borra hasta que la transacción ha hecho <b>commit</b>:
     * así, si falla el guardado o el commit, el avatar anterior se conserva.</p>
     *
     * @throws IOException       si ocurre un error al guardar el fichero en disco
     * @throws BusinessException si el fichero no supera la validación
     * @throws ResourceNotFoundException si el usuario no existe
     */
    @Transactional
    public User uploadAvatar(Long userId, MultipartFile file) throws IOException {
        validateFile(file);

        // Los mismos bytes que se comprueban son los que se guardan
        byte[] bytes = file.getBytes();
        String extension = detectExtension(bytes);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + userId));

        // Guardamos la ruta anterior para borrarla cuando el cambio esté confirmado.
        // Si la borráramos antes y fallara el guardado, el usuario se quedaría sin avatar.
        String previousAvatar = user.getAvatarPath();

        String newFilename = storageService.save(bytes, extension);

        user.setAvatarPath(newFilename);
        userRepository.save(user);

        // El anterior se borra cuando la transacción haya hecho commit
        if (previousAvatar != null) {
            borrarTrasCommit(previousAvatar);
        }

        log.info("Avatar actualizado para usuario id {}: {}", userId, newFilename);
        return user;
    }

    /**
     * Obtiene los bytes del avatar de un usuario junto con su tipo MIME.
     *
     * @return {@link AvatarData} con los bytes de la imagen y su Content-Type,
     *         o {@code null} si el usuario no tiene avatar asignado
     * @throws IOException               si ocurre un error al leer el fichero del disco
     * @throws ResourceNotFoundException si el usuario no existe
     */
    public AvatarData getAvatar(Long userId) throws IOException {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + userId));

        String filename = user.getAvatarPath();

        // Si el usuario no tiene avatar asignado devolvemos null, el controlador responderá con 404 Not Found
        if (filename == null) return null;

        byte[] bytes = storageService.load(filename);
        String contentType = storageService.resolveContentType(filename);

        return new AvatarData(bytes, contentType);
    }

    /**
     * Elimina la foto de perfil de un usuario, tanto del disco como de la base de datos.
     * Si el usuario no tiene avatar asignado, no hace nada.
     *
     * @throws ResourceNotFoundException si el usuario no existe
     */
    @Transactional
    public void deleteAvatar(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado: " + userId));

        String filename = user.getAvatarPath();

        if (filename == null) return;

        // Primero limpiamos la referencia en BD; el fichero se borra tras el commit.
        // Si fallara el borrado del fichero, al menos la BD queda consistente.
        user.setAvatarPath(null);
        userRepository.save(user);

        borrarTrasCommit(filename);
        log.info("Avatar eliminado para usuario id {}", userId);
    }

    // -------------------------------------------------------------------------
    // Borrado de ficheros
    // -------------------------------------------------------------------------

    /**
     * Borra un fichero de avatar cuando la transacción en curso haya hecho commit,
     * porque el disco no vuelve atrás con un rollback. Sin transacción, lo borra
     * en el momento.
     *
     * <p>Si el borrado falla, o el resultado del commit es desconocido, el fichero
     * sobra en disco hasta el siguiente arranque.</p>
     *
     * @param filename nombre del fichero a borrar
     */
    private void borrarTrasCommit(String filename) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            borrarSinPropagar(filename);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                borrarSinPropagar(filename);
            }
        });
    }

    /** Borra el fichero y solo registra el fallo: el cambio en BD ya no se puede deshacer. */
    private void borrarSinPropagar(String filename) {
        try {
            storageService.delete(filename);
        } catch (RuntimeException e) {
            log.warn("No se pudo borrar el avatar {}: {}", filename, e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Métodos privados de validación
    // -------------------------------------------------------------------------

    /**
     * Valida que el fichero no esté vacío, no supere el tamaño máximo
     * y declare un tipo MIME permitido (PNG o JPEG). El contenido se
     * comprueba aparte, en {@link #detectExtension}.
     *
     * @throws BusinessException si el fichero no supera alguna de las validaciones
     */
    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("El fichero está vacío");
        }
        if (file.getSize() > MAX_SIZE_BYTES) {
            throw new BusinessException("El fichero excede el tamaño máximo de 2 MB");
        }
        String contentType = file.getContentType();

        // SEGURIDAD: el Content-Type lo declara el cliente y puede ser falso.
        // Es solo un primer filtro: quien decide es la firma del contenido.
        if (contentType == null || !ALLOWED_MIME_TYPES.contains(contentType.toLowerCase())) {
            throw new BusinessException(TYPE_NOT_ALLOWED_MESSAGE);
        }
    }

    /**
     * Deduce la extensión del fichero a partir de su firma (primeros bytes),
     * sin tener en cuenta el tipo MIME declarado.
     *
     * @param bytes contenido del fichero
     * @return extensión sin punto ({@code "png"} o {@code "jpg"})
     * @throws BusinessException si el contenido no empieza como un PNG o un JPEG
     */
    private String detectExtension(byte[] bytes) {
        if (startsWith(bytes, PNG_SIGNATURE)) return "png";
        if (startsWith(bytes, JPEG_SIGNATURE)) return "jpg";
        // SEGURIDAD: mensaje genérico, no reflejamos nada de lo recibido
        throw new BusinessException(TYPE_NOT_ALLOWED_MESSAGE);
    }

    private static boolean startsWith(byte[] bytes, byte[] signature) {
        return bytes.length >= signature.length
                && Arrays.equals(bytes, 0, signature.length, signature, 0, signature.length);
    }

    // -------------------------------------------------------------------------
    // Tipos de datos
    // -------------------------------------------------------------------------

    /**
     * Par inmutable de bytes de imagen y Content-Type para la respuesta HTTP.
     * Usado por el controlador para construir la respuesta con el tipo correcto.
     *
     * @param contentType tipo MIME de la imagen (p.ej. {@code "image/png"})
     */
    public record AvatarData(byte[] bytes, String contentType) {}
}
