package db.migration;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Completa una BD anterior a la v1.1.0 que el <i>baseline</i> ha marcado como V1 (ROB-6).
 *
 * <p>Una BD creada por la v1.0.0 (o una copia restaurada de ella) no tiene
 * {@code task_dependencies} ni {@code estimated_duration} en {@code projects} y {@code tasks}.
 * Hasta ahora los añadía {@code ddl-auto=update}, que corre después de Flyway; cualquier
 * migración posterior a V1 que los usara fallaría en esas BD. Esta migración los crea dentro
 * de Flyway, con el mismo DDL que {@code V1__esquema_base.sql}, y solo si faltan: en el resto
 * de BD (nuevas, v1.1.x, v1.2.0) no cambia nada y solo deja su fila en el historial.</p>
 *
 * <p>Es Java y no SQL porque SQLite no tiene {@code ADD COLUMN IF NOT EXISTS}. Cada elemento
 * se comprueba por separado, así que una BD a medias se completa sin errores. Si no existen
 * {@code projects} o {@code tasks} (no lo genera ninguna versión) no se tocan: las crea
 * después {@code ddl-auto=update}. El {@code CHECK} de los enums no es cosa suya: lo amplía
 * {@code EnumCheckMigration} (BUG-8).</p>
 *
 * <p>Flyway no calcula <i>checksum</i> de las migraciones Java: esta clase no se modifica
 * nunca una vez publicada. Cada cambio de esquema es un V&lt;n&gt; nuevo.</p>
 *
 * @author Carlos
 */
@Slf4j
public class V1_1__completar_bd_anteriores extends BaseJavaMigration {

    /** Mismo DDL que la tabla {@code task_dependencies} de {@code V1__esquema_base.sql}. */
    static final String CREATE_TASK_DEPENDENCIES = "create table if not exists task_dependencies ("
            + "task_id bigint not null, depends_on_task_id bigint not null, "
            + "primary key (task_id, depends_on_task_id))";

    /** Mismo tipo que {@code estimated_duration} en {@code V1__esquema_base.sql}. */
    static final String ESTIMATED_DURATION = "estimated_duration numeric(6,2)";

    /** Tablas que ganaron {@code estimated_duration} en la v1.1.0. */
    private static final List<String> TABLAS_CON_DURACION = List.of("projects", "tasks");

    @Override
    public void migrate(Context context) throws Exception {
        // La conexión la gestiona Flyway (y su transacción): no se cierra aquí
        Connection connection = context.getConnection();
        List<String> completado = new ArrayList<>();
        try (Statement st = connection.createStatement()) {
            if (!existeTabla(connection, "task_dependencies")) {
                st.execute(CREATE_TASK_DEPENDENCIES);
                completado.add("task_dependencies");
            }
            for (String tabla : TABLAS_CON_DURACION) {
                if (existeTabla(connection, tabla) && !existeColumna(connection, tabla, "estimated_duration")) {
                    st.execute("alter table " + tabla + " add column " + ESTIMATED_DURATION);
                    completado.add(tabla + ".estimated_duration");
                }
            }
        }
        if (!completado.isEmpty()) {
            log.info("BD anterior a la v1.1.0 completada: {}", completado);
        }
    }

    private static boolean existeTabla(Connection connection, String tabla) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, tabla);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** {@code tabla} es siempre un nombre fijo de esta clase: no viene de fuera. */
    private static boolean existeColumna(Connection connection, String tabla, String columna) throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(\"" + tabla + "\")")) {
            while (rs.next()) {
                if (columna.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
            return false;
        }
    }
}
