package com.taskmaster.taskmasterbackend.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * DTO para la solicitud de actualización del perfil de usuario.
 *
 * <p>Permite actualizar username, email y fecha de nacimiento.
 * La unicidad del nuevo username y email se valida en
 * {@code UserService.updateProfile}.</p>
 *
 * @author Carlos
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequest {

    /**
     * Nuevo nombre de usuario.
     * Debe ser único en el sistema si ha cambiado respecto al actual.
     * No puede contener {@code @} ni {@code :}: lo valida {@code UserService} y no una anotación,
     * para que las cuentas antiguas puedan conservar su nombre.
     */
    @NotBlank(message = "El nombre de usuario es obligatorio")
    private String username;

    /**
     * Nuevo correo electrónico.
     * Debe ser único en el sistema si ha cambiado respecto al actual,
     * y no coincidir con el nombre de otra cuenta.
     */
    @Email(message = "El email no es válido")
    @NotBlank(message = "El email es obligatorio")
    private String email;

    /** Nueva fecha de nacimiento. */
    @NotNull(message = "La fecha de nacimiento es obligatoria")
    private LocalDate birthDate;
}