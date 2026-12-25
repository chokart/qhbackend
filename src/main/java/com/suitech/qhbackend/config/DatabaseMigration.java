package com.suitech.qhbackend.config;

import com.suitech.qhbackend.model.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Ajustes de esquema que Hibernate (ddl-auto=update) no aplica por sí solo.
 *
 * Con Hibernate 6 las columnas @Enumerated(EnumType.STRING) se crean con una
 * restricción CHECK (o tipo enum nativo en PostgreSQL) que enumera los valores
 * válidos al momento de crear la tabla. Al agregar o renombrar valores del
 * enum Role (OPERACIONES, GEOTECNIA, LABORATORIO), un esquema ya existente
 * conserva la restricción antigua y rechaza los valores nuevos al registrar
 * usuarios.
 *
 * Esta migración es idempotente: revisa la columna _user.role y la habilita
 * para todos los valores actuales de Role. Además renombra los valores
 * anteriores: OPERADOR -> OPERACIONES.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class DatabaseMigration implements CommandLineRunner {

    private static final String USER_TABLE = "_user";
    private static final String PENDIENTE_TABLE = "pendiente";
    private static final String WORK_GROUP_TABLE = "work_group";

    private final JdbcTemplate jdbc;

    @Override
    public void run(String... args) {
        try {
            if (!isPostgres()) return;
        } catch (Exception e) {
            log.error("No se pudo detectar el motor de base de datos: {}", e.getMessage(), e);
            return;
        }
        try {
            migrateUserRoleColumn();
        } catch (Exception e) {
            log.error("No se pudo ejecutar la migración de _user.role: {}", e.getMessage(), e);
        }
        try {
            migratePendienteCriticidad();
        } catch (Exception e) {
            log.error("No se pudo ejecutar la migración de pendiente.criticidad: {}", e.getMessage(), e);
        }
        try {
            migrateGroupNames();
        } catch (Exception e) {
            log.error("No se pudo ejecutar la migración de nombres de guardias/grupos: {}", e.getMessage(), e);
        }
    }

    private boolean isPostgres() {
        try {
            DataSource ds = jdbc.getDataSource();
            if (ds == null) return false;
            try (Connection connection = ds.getConnection()) {
                String product = connection.getMetaData().getDatabaseProductName();
                return product != null && product.toLowerCase(Locale.ROOT).contains("postgres");
            }
        } catch (Exception e) {
            log.warn("No se pudo detectar el motor de base de datos: {}", e.getMessage());
            return false;
        }
    }

    void migrateUserRoleColumn() {
        List<String> columns = jdbc.query(
                "select column_name from information_schema.columns where table_name = ? and column_name = 'role'",
                (rs, rowNum) -> rs.getString(1),
                USER_TABLE
        );
        if (columns.isEmpty()) return;

        // 1) Si la columna es un enum nativo de PostgreSQL, convertirla a varchar.
        String udtName = jdbc.queryForObject(
                "select udt_name from information_schema.columns where table_name = ? and column_name = 'role'",
                String.class,
                USER_TABLE
        );
        if (udtName != null && !udtName.equalsIgnoreCase("varchar") && !udtName.equalsIgnoreCase("text")) {
            jdbc.execute("ALTER TABLE \"" + USER_TABLE + "\" ALTER COLUMN role TYPE varchar(64) USING role::text");
            log.info("Columna _user.role convertida de tipo '{}' a varchar(64)", udtName);
        }

        // 2) Actualizar restricciones CHECK que limiten los roles.
        List<Map<String, Object>> checks = jdbc.queryForList(
                "select con.conname as name, pg_get_constraintdef(con.oid) as definition " +
                        "from pg_constraint con join pg_class rel on rel.oid = con.conrelid " +
                        "where rel.relname = ? and con.contype = 'c'",
                USER_TABLE
        );

        String expectedCheck = buildRoleCheck();
        for (Map<String, Object> row : checks) {
            String name = String.valueOf(row.get("name"));
            String definition = String.valueOf(row.get("definition"));
            if (!definition.toLowerCase(Locale.ROOT).contains("role")) continue;
            if (checkAllowsAllRoles(definition)) continue;

            String quotedName = "\"" + name.replace("\"", "\"\"") + "\"";
            jdbc.execute("ALTER TABLE \"" + USER_TABLE + "\" DROP CONSTRAINT " + quotedName);
            jdbc.execute("ALTER TABLE \"" + USER_TABLE + "\" ADD CONSTRAINT " + quotedName + " " + expectedCheck);
            log.info("Restricción _user.role '{}' actualizada para permitir todos los roles ({})", name, Arrays.toString(Role.values()));
        }

        // 3) Renombrar roles antiguos. Se hace después de actualizar las
        // restricciones CHECK para que el nuevo valor esté permitido.
        int renamed = jdbc.update("update \"" + USER_TABLE + "\" set role = 'OPERACIONES' where role = 'OPERADOR'");
        if (renamed > 0) {
            log.info("Se migraron {} usuario(s) del rol OPERADOR a OPERACIONES", renamed);
        }
    }

    /**
     * Los pendientes existentes (creados antes de la columna criticidad)
     * pueden quedar con criticidad NULL tras el ALTER de Hibernate;
     * se normalizan a MEDIO, que es el valor por defecto del enum.
     */
    void migratePendienteCriticidad() {
        Integer columns = jdbc.queryForObject(
                "select count(*) from information_schema.columns where table_name = ? and column_name = 'criticidad'",
                Integer.class,
                PENDIENTE_TABLE
        );
        if (columns == null || columns == 0) return;

        int updated = jdbc.update("update pendiente set criticidad = 'MEDIO' where criticidad is null");
        if (updated > 0) {
            log.info("Se normalizó la criticidad de {} pendiente(s) existentes a MEDIO", updated);
        }
    }

    /**
     * Renombra las guardias existentes: GUARDIA 1 a 4 se mantienen y
     * GUARDIA 5..12 pasan a llamarse GRUPO 1..8 conservando sus IDs,
     * operadores y programas. Es idempotente: si el nombre nuevo ya existe,
     * se fusionan los operadores en el grupo destino y se elimina el origen.
     */
    void migrateGroupNames() {
        Integer tableCount = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = ?",
                Integer.class,
                WORK_GROUP_TABLE
        );
        if (tableCount == null || tableCount == 0) return;

        for (Map.Entry<String, String> rename : groupRenames().entrySet()) {
            String oldName = rename.getKey();
            String newName = rename.getValue();

            List<Integer> sourceIds = jdbc.query(
                    "select id from " + WORK_GROUP_TABLE + " where name = ?",
                    (rs, rowNum) -> rs.getInt(1),
                    oldName
            );
            if (sourceIds.isEmpty()) continue;
            Integer sourceId = sourceIds.get(0);

            List<Integer> targetIds = jdbc.query(
                    "select id from " + WORK_GROUP_TABLE + " where name = ?",
                    (rs, rowNum) -> rs.getInt(1),
                    newName
            );
            if (targetIds.isEmpty()) {
                jdbc.update("update " + WORK_GROUP_TABLE + " set name = ? where id = ?", newName, sourceId);
                log.info("Guardia '{}' renombrada a '{}'", oldName, newName);
            } else {
                Integer targetId = targetIds.get(0);
                int moved = jdbc.update(
                        "update \"operator\" set group_id = ? where group_id = ?",
                        targetId, sourceId
                );
                jdbc.update("delete from " + WORK_GROUP_TABLE + " where id = ?", sourceId);
                log.info("Guardia '{}' fusionada con '{}' ({} operador(es))", oldName, newName, moved);
            }
        }
    }

    static Map<String, String> groupRenames() {
        Map<String, String> renames = new LinkedHashMap<>();
        renames.put("GUARDIA 5", "GRUPO 1");
        renames.put("GUARDIA 6", "GRUPO 2");
        renames.put("GUARDIA 7", "GRUPO 3");
        renames.put("GUARDIA 8", "GRUPO 4");
        renames.put("GUARDIA 9", "GRUPO 5");
        renames.put("GUARDIA 10", "GRUPO 6");
        renames.put("GUARDIA 11", "GRUPO 7");
        renames.put("GUARDIA 12", "GRUPO 8");
        return renames;
    }

    static String buildRoleCheck() {
        String roles = Arrays.stream(Role.values())
                .map(r -> "'" + r.name() + "'")
                .collect(Collectors.joining(", "));
        return "CHECK (role IN (" + roles + "))";
    }

    static boolean checkAllowsAllRoles(String definition) {
        if (definition == null) return false;
        for (Role role : Role.values()) {
            if (!definition.contains("'" + role.name() + "'")) return false;
        }
        return true;
    }
}
