package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.User;
import com.taskmaster.taskmasterbackend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests de {@link AvatarService} (CAL-4): validación del fichero subido, orden
 * entre disco y base de datos, lectura y borrado de la foto de perfil.
 * La comprobación de la firma PNG o JPEG del contenido es de SEG-10.
 *
 * @author Carlos
 */
@ExtendWith(MockitoExtension.class)
class AvatarServiceTest {

    private static final Long USER_ID = 1L;
    private static final int DOS_MB = 2 * 1024 * 1024;

    /** Firmas reales de PNG y JPEG, seguidas de un par de bytes cualquiera. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2};

    private static final String TIPO_NO_PERMITIDO =
            "Tipo de fichero no permitido. Solo se aceptan PNG y JPEG.";

    @Mock
    private UserRepository userRepository;

    @Mock
    private AvatarStorageService storageService;

    @InjectMocks
    private AvatarService avatarService;

    @Test
    void subirPngSinAvatarPrevioGuardaSinBorrarNada() throws IOException {
        User usuario = existente(null);
        when(storageService.save(PNG, "png")).thenReturn("nuevo.png");

        User actualizado = avatarService.uploadAvatar(USER_ID, fichero("image/png", PNG));

        assertThat(actualizado.getAvatarPath()).isEqualTo("nuevo.png");
        verify(storageService).save(PNG, "png");
        verify(userRepository).save(usuario);
        verify(storageService, never()).delete(any());
    }

    @Test
    void subirJpegSustituyeElAnteriorDespuesDeGuardar() throws IOException {
        User usuario = existente("viejo.png");
        when(storageService.save(JPEG, "jpg")).thenReturn("nuevo.jpg");

        avatarService.uploadAvatar(USER_ID, fichero("image/jpeg", JPEG));

        assertThat(usuario.getAvatarPath()).isEqualTo("nuevo.jpg");
        InOrder orden = inOrder(storageService, userRepository);
        orden.verify(storageService).save(JPEG, "jpg");
        orden.verify(userRepository).save(usuario);
        orden.verify(storageService).delete("viejo.png");
    }

    @Test
    void admiteElTipoEnMayusculas() throws IOException {
        existente(null);
        when(storageService.save(PNG, "png")).thenReturn("nuevo.png");

        User actualizado = avatarService.uploadAvatar(USER_ID, fichero("IMAGE/PNG", PNG));

        assertThat(actualizado.getAvatarPath()).isEqualTo("nuevo.png");
    }

    @Test
    void rechazaFicheroNuloOVacio() {
        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero("image/png", new byte[0])))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(userRepository, storageService);
    }

    @Test
    void admiteDosMegasExactosYRechazaUnByteMas() throws IOException {
        existente(null);
        byte[] enElLimite = Arrays.copyOf(PNG, DOS_MB);
        byte[] pasado = Arrays.copyOf(PNG, DOS_MB + 1);
        when(storageService.save(enElLimite, "png")).thenReturn("nuevo.png");

        assertThat(avatarService.uploadAvatar(USER_ID, fichero("image/png", enElLimite)).getAvatarPath())
                .isEqualTo("nuevo.png");
        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero("image/png", pasado)))
                .isInstanceOf(BusinessException.class);

        // Solo se ha escrito el que estaba en el límite
        verify(storageService).save(any(), anyString());
    }

    @Test
    void rechazaUnTipoNoPermitido() {
        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero("image/gif", PNG)))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(userRepository, storageService);
    }

    @Test
    void rechazaContenidoQueNoEsPngNiJpeg() {
        User usuario = usuario("viejo.png");
        lenient().when(userRepository.findById(USER_ID)).thenReturn(Optional.of(usuario));

        for (String texto : new String[] {
                "esto es texto plano", "<svg onload=\"alert(1)\"></svg>", "GIF89a\1\0\1\0", "%PDF-1.7"}) {
            rechazaPorContenido(usuario, texto.getBytes(StandardCharsets.US_ASCII));
        }
    }

    @Test
    void rechazaUnaFirmaIncompleta() {
        User usuario = usuario("viejo.png");
        lenient().when(userRepository.findById(USER_ID)).thenReturn(Optional.of(usuario));

        rechazaPorContenido(usuario, Arrays.copyOf(PNG, 7));
        rechazaPorContenido(usuario, Arrays.copyOf(JPEG, 2));
    }

    @Test
    void laExtensionSaleDeLaFirmaYNoDelTipoDeclarado() throws IOException {
        existente(null);
        when(storageService.save(JPEG, "jpg")).thenReturn("nuevo.jpg");
        when(storageService.save(PNG, "png")).thenReturn("nuevo.png");

        assertThat(avatarService.uploadAvatar(USER_ID, fichero("image/png", JPEG)).getAvatarPath())
                .isEqualTo("nuevo.jpg");
        assertThat(avatarService.uploadAvatar(USER_ID, fichero("image/jpeg", PNG)).getAvatarPath())
                .isEqualTo("nuevo.png");

        verify(storageService).save(JPEG, "jpg");
        verify(storageService).save(PNG, "png");
    }

    @Test
    void rechazaUnFicheroSinContentType() {
        // El usuario se consulta o no según dónde se valide: no se exige ninguna de las dos cosas
        lenient().when(userRepository.findById(USER_ID))
                .thenReturn(Optional.of(usuario("viejo.png")));

        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero(null, PNG)))
                .isInstanceOf(BusinessException.class);

        verify(userRepository, never()).save(any());
        verifyNoInteractions(storageService);
    }

    @Test
    void subirConUsuarioInexistenteNoEscribeEnDisco() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero("image/png", PNG)))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(storageService);
    }

    @Test
    void siFallaLaEscrituraNoCambiaNada() throws IOException {
        User usuario = existente("viejo.png");
        when(storageService.save(PNG, "png")).thenThrow(new IOException("disco lleno"));

        assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero("image/png", PNG)))
                .isInstanceOf(IOException.class);

        assertThat(usuario.getAvatarPath()).isEqualTo("viejo.png");
        verify(userRepository, never()).save(any());
        verify(storageService, never()).delete(any());
    }

    @Test
    void getAvatarDevuelveBytesYTipo() throws IOException {
        existente("foto.png");
        when(storageService.load("foto.png")).thenReturn(PNG);
        when(storageService.resolveContentType("foto.png")).thenReturn("image/png");

        AvatarService.AvatarData datos = avatarService.getAvatar(USER_ID);

        assertThat(datos.bytes()).isEqualTo(PNG);
        assertThat(datos.contentType()).isEqualTo("image/png");
    }

    @Test
    void getAvatarSinAvatarDevuelveNullSinLeerDisco() throws IOException {
        existente(null);

        assertThat(avatarService.getAvatar(USER_ID)).isNull();

        verifyNoInteractions(storageService);
    }

    @Test
    void getAvatarConFicheroInexistenteDevuelveNull() throws IOException {
        User usuario = existente("foto.png");
        when(storageService.load("foto.png")).thenThrow(new NoSuchFileException("foto.png"));

        assertThat(avatarService.getAvatar(USER_ID)).isNull();

        // Es una lectura: no corrige la referencia ni toca el disco
        assertThat(usuario.getAvatarPath()).isEqualTo("foto.png");
        verify(userRepository, never()).save(any());
        verify(storageService, never()).delete(any());
    }

    @Test
    void getAvatarConUsuarioInexistenteLanzaNoEncontrado() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> avatarService.getAvatar(USER_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteAvatarLimpiaLaReferenciaYDespuesBorraElFichero() {
        User usuario = existente("foto.png");

        avatarService.deleteAvatar(USER_ID);

        assertThat(usuario.getAvatarPath()).isNull();
        InOrder orden = inOrder(userRepository, storageService);
        orden.verify(userRepository).save(usuario);
        orden.verify(storageService).delete("foto.png");
    }

    @Test
    void deleteAvatarSinAvatarNoHaceNada() {
        existente(null);

        avatarService.deleteAvatar(USER_ID);

        verify(userRepository, never()).save(any());
        verifyNoInteractions(storageService);
    }

    /** Stubea el usuario de {@code USER_ID} con el avatar indicado y lo devuelve. */
    private User existente(String avatarPath) {
        User usuario = usuario(avatarPath);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(usuario));
        return usuario;
    }

    /**
     * Comprueba que esos bytes se rechazan, se declaren como PNG o como JPEG,
     * sin tocar el disco ni el avatar anterior.
     */
    private void rechazaPorContenido(User usuario, byte[] bytes) {
        for (String tipo : new String[] {"image/png", "image/jpeg"}) {
            assertThatThrownBy(() -> avatarService.uploadAvatar(USER_ID, fichero(tipo, bytes)))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage(TIPO_NO_PERMITIDO);
        }
        assertThat(usuario.getAvatarPath()).isEqualTo("viejo.png");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(storageService);
    }

    private static User usuario(String avatarPath) {
        return User.builder().id(USER_ID).username("propietario").avatarPath(avatarPath).build();
    }

    private static MockMultipartFile fichero(String contentType, byte[] bytes) {
        return new MockMultipartFile("file", "foto", contentType, bytes);
    }
}
