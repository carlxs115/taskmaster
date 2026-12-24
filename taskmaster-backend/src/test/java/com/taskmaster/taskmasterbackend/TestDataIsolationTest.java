package com.taskmaster.taskmasterbackend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Vigila que, aun sin las variables de entorno de validar.sh, los tests usen una
 * BD y unos avatares dentro de target/ y nunca los de ~/.taskmaster (ROB-8).
 */
class TestDataIsolationTest {

    @Test
    void sinVariablesDeEntornoLosTestsNoApuntanALosDatosReales() {
        StandardEnvironment entorno = new StandardEnvironment();
        entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        entorno.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);

        ConfigDataEnvironmentPostProcessor.applyTo(entorno);

        assertEquals("jdbc:sqlite:target/tests.db", entorno.getProperty("spring.datasource.url"));
        assertEquals("target/tests-avatars", entorno.getProperty("taskmaster.storage.avatars-dir"));
    }
}
