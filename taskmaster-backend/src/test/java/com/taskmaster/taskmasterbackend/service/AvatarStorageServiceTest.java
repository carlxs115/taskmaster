package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.config.AvatarStorageProperties;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Tests de {@link AvatarStorageService} (CAL-4): preparación del directorio,
 * limpieza de huérfanos, lectura, escritura, borrado y protección frente a
 * rutas fuera del directorio de avatares.
 *
 * <p>El directorio de avatares está siempre dentro de un {@code @TempDir}:
 * {@code init()} borra todo fichero no referenciado del directorio que recibe.</p>
 *
 * @author Carlos
 */
@ExtendWith(MockitoExtension.class)
class AvatarStorageServiceTest {

    /** Firma real de un PNG, seguida de un par de bytes cualquiera. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2};

    @TempDir
    private Path tmp;

    @Mock
    private UserRepository userRepository;

    @Test
    void initCreaElDirectorioConSusPadres() {
        Path directorio = tmp.resolve("datos").resolve("avatars");

        servicio(directorio).init();

        assertThat(directorio).isDirectory();
    }

    @Test
    void initBorraLosHuerfanosYConservaElResto() throws IOException {
        Path directorio = Files.createDirectories(tmp.resolve("avatars"));
        Path referenciado = Files.write(directorio.resolve("referenciado.png"), PNG);
        Path huerfano = Files.write(directorio.resolve("huerfano.png"), PNG);
        Path subdirectorio = Files.createDirectories(directorio.resolve("subdirectorio"));
        Path dentro = Files.write(subdirectorio.resolve("dentro.png"), PNG);
        when(userRepository.findAllAvatarPaths()).thenReturn(List.of("referenciado.png"));

        servicio(directorio).init();

        assertThat(referenciado).exists();
        assertThat(huerfano).doesNotExist();
        assertThat(dentro).exists();
    }

    @Test
    void initFallaSiLaRutaEsUnFichero() throws IOException {
        Path fichero = Files.write(tmp.resolve("avatars"), PNG);
        AvatarStorageService servicio = servicio(fichero);

        assertThatThrownBy(servicio::init).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void saveEscribeLosBytesConNombreUnicoYExtensionEnMinusculas() throws IOException {
        AvatarStorageService servicio = iniciado();

        String primero = servicio.save(PNG, "PNG");
        String segundo = servicio.save(PNG, "PNG");

        assertThat(primero).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.png");
        assertThat(segundo).isNotEqualTo(primero);
        assertThat(avatars().resolve(primero)).hasBinaryContent(PNG);
    }

    @Test
    void loadDevuelveLosBytesGuardados() throws IOException {
        AvatarStorageService servicio = iniciado();
        String nombre = servicio.save(PNG, "png");

        assertThat(servicio.load(nombre)).isEqualTo(PNG);
    }

    @Test
    void loadRechazaRutasFueraDelDirectorio() throws IOException {
        AvatarStorageService servicio = iniciado();
        Path senuelo = Files.write(tmp.resolve("senuelo"), PNG);

        assertThatThrownBy(() -> servicio.load("../senuelo")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> servicio.load(senuelo.toAbsolutePath().toString()))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void deleteBorraElFicheroYSePuedeRepetir() throws IOException {
        AvatarStorageService servicio = iniciado();
        String nombre = servicio.save(PNG, "png");

        servicio.delete(nombre);

        assertThat(avatars().resolve(nombre)).doesNotExist();
        assertThatCode(() -> servicio.delete(nombre)).doesNotThrowAnyException();
    }

    @Test
    void deleteSinNombreNoHaceNada() {
        AvatarStorageService servicio = iniciado();

        servicio.delete(null);
        servicio.delete("");
        servicio.delete("   ");

        // Con el directorio vacío, un borrado del propio directorio sí tendría efecto
        assertThat(avatars()).isDirectory();
    }

    @Test
    void deleteNoBorraFicherosFueraDelDirectorio() throws IOException {
        AvatarStorageService servicio = iniciado();
        Path senuelo = Files.write(tmp.resolve("senuelo"), PNG);

        servicio.delete("../senuelo");
        servicio.delete(senuelo.toAbsolutePath().toString());

        assertThat(senuelo).exists();
    }

    @Test
    void deleteNoPropagaElErrorDeBorrado() throws IOException {
        AvatarStorageService servicio = iniciado();
        Path subdirectorio = Files.createDirectories(avatars().resolve("subdirectorio"));
        Files.write(subdirectorio.resolve("dentro.png"), PNG);

        // Borrar un directorio no vacío lanza IOException
        assertThatCode(() -> servicio.delete("subdirectorio")).doesNotThrowAnyException();

        assertThat(subdirectorio).isDirectory();
    }

    @Test
    void resolveContentTypeSegunLaExtension() {
        AvatarStorageService servicio = servicio(avatars());

        assertThat(servicio.resolveContentType("a.png")).isEqualTo("image/png");
        assertThat(servicio.resolveContentType("a.PNG")).isEqualTo("image/png");
        assertThat(servicio.resolveContentType("a.jpg")).isEqualTo("image/jpeg");
        assertThat(servicio.resolveContentType("a.jpeg")).isEqualTo("image/jpeg");
        assertThat(servicio.resolveContentType("a.bin")).isEqualTo("application/octet-stream");
    }

    // -------------------------------------------------------------------------
    // Auxiliares
    // -------------------------------------------------------------------------

    private Path avatars() {
        return tmp.resolve("avatars");
    }

    private AvatarStorageService iniciado() {
        AvatarStorageService servicio = servicio(avatars());
        servicio.init();
        return servicio;
    }

    /** Crea el servicio sin inicializar; {@code directorio} debe estar dentro de {@code tmp}. */
    private AvatarStorageService servicio(Path directorio) {
        AvatarStorageProperties propiedades = new AvatarStorageProperties();
        propiedades.setAvatarsDir(directorio.toString());
        return new AvatarStorageService(propiedades, userRepository);
    }
}
