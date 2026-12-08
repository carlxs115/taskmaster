package com.taskmaster.taskmasterbackend.service;

import com.taskmaster.taskmasterbackend.exception.BusinessException;
import com.taskmaster.taskmasterbackend.exception.ResourceNotFoundException;
import com.taskmaster.taskmasterbackend.model.UserSettings;
import com.taskmaster.taskmasterbackend.model.enums.ThemeType;
import com.taskmaster.taskmasterbackend.repository.UserSettingsRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests de {@link UserSettingsService} (CAL-4): consulta de la configuración,
 * valores permitidos de retención de la papelera y cambio de tema.
 *
 * @author Carlos
 */
@ExtendWith(MockitoExtension.class)
class UserSettingsServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private UserSettingsRepository userSettingsRepository;

    @InjectMocks
    private UserSettingsService userSettingsService;

    @Test
    void getSettingsByUserIdDevuelveLaConfiguracion() {
        UserSettings configuracion = existente();

        assertThat(userSettingsService.getSettingsByUserId(USER_ID)).isSameAs(configuracion);
    }

    @Test
    void getSettingsByUserIdSinConfiguracionLanzaNoEncontrada() {
        inexistente();

        assertThatThrownBy(() -> userSettingsService.getSettingsByUserId(USER_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 15, 30})
    void updateTrashRetentionGuardaLosValoresPermitidos(int dias) {
        UserSettings configuracion = existente();
        when(userSettingsRepository.save(configuracion)).thenReturn(configuracion);

        UserSettings actualizada = userSettingsService.updateTrashRetention(USER_ID, dias);

        assertThat(actualizada.getTrashRetentionDays()).isEqualTo(dias);
        verify(userSettingsRepository).save(configuracion);
    }

    @ParameterizedTest
    @ValueSource(ints = {-7, 0, 1, 14, 31})
    void updateTrashRetentionRechazaOtrosValores(int dias) {
        assertThatThrownBy(() -> userSettingsService.updateTrashRetention(USER_ID, dias))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(userSettingsRepository);
    }

    @Test
    void updateTrashRetentionSinConfiguracionNoGuarda() {
        inexistente();

        assertThatThrownBy(() -> userSettingsService.updateTrashRetention(USER_ID, 7))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(userSettingsRepository, never()).save(any());
    }

    @Test
    void updateThemeCambiaElTemaYConservaLaRetencion() {
        UserSettings configuracion = existente();
        configuracion.setTrashRetentionDays(15);
        when(userSettingsRepository.save(configuracion)).thenReturn(configuracion);

        UserSettings actualizada = userSettingsService.updateTheme(USER_ID, ThemeType.OCEANO);

        assertThat(actualizada.getTheme()).isEqualTo(ThemeType.OCEANO);
        assertThat(actualizada.getTrashRetentionDays()).isEqualTo(15);
        verify(userSettingsRepository).save(configuracion);
    }

    @Test
    void updateThemeSinConfiguracionNoGuarda() {
        inexistente();

        assertThatThrownBy(() -> userSettingsService.updateTheme(USER_ID, ThemeType.OCEANO))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(userSettingsRepository, never()).save(any());
    }

    // -------------------------------------------------------------------------
    // Auxiliares
    // -------------------------------------------------------------------------

    private UserSettings existente() {
        UserSettings configuracion = UserSettings.builder().build();
        when(userSettingsRepository.findByUserId(USER_ID)).thenReturn(Optional.of(configuracion));
        return configuracion;
    }

    private void inexistente() {
        when(userSettingsRepository.findByUserId(USER_ID)).thenReturn(Optional.empty());
    }
}
