package com.taskmaster.taskmasterbackend.model.enums;

/**
 * Enumeración de los tipos de actividad aplicables a los registros de trabajo.
 *
 * @author Carlos
 */
public enum ActivityType {
    /** Análisis de requisitos o funcionalidad. */
    ANALYSIS,
    /** Diseño de arquitectura o interfaz. */
    DESIGN,
    DEVELOPMENT,
    TEST,
    /** Instalación o despliegue. */
    INSTALLATION,
    DOCUMENTATION,
    /** Reunión o sesión de trabajo. */
    MEETING,
    /** Soporte y resolución de incidencias. */
    SUPPORT,
    MANAGEMENT
}
