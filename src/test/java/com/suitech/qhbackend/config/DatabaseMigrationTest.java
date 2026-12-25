package com.suitech.qhbackend.config;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseMigrationTest {

    @Test
    void outdatedConstraintIsDetected() {
        String oldConstraint = "CHECK (((role)::text = ANY ((ARRAY['USER'::character varying, 'ADMIN'::character varying])::text[])))";
        assertFalse(DatabaseMigration.checkAllowsAllRoles(oldConstraint));
    }

    @Test
    void fullRoleConstraintAllowsAllRoles() {
        String generated = DatabaseMigration.buildRoleCheck();
        assertTrue(DatabaseMigration.checkAllowsAllRoles(generated));
        assertTrue(generated.contains("'USER'"));
        assertTrue(generated.contains("'ADMIN'"));
        assertTrue(generated.contains("'OPERACIONES'"));
        assertTrue(generated.contains("'GEOTECNIA'"));
        assertTrue(generated.contains("'LABORATORIO'"));
        assertFalse(generated.contains("'OPERADOR'"));
    }

    @Test
    void legacyOperadorConstraintIsDetectedAsOutdated() {
        String legacy = "CHECK (role IN ('USER', 'ADMIN', 'OPERADOR', 'GEOTECNIA', 'LABORATORIO'))";
        assertFalse(DatabaseMigration.checkAllowsAllRoles(legacy));
    }

    @Test
    void partialConstraintStillDetectedAsOutdated() {
        String partial = "CHECK (role IN ('USER', 'ADMIN', 'OPERACIONES'))";
        assertFalse(DatabaseMigration.checkAllowsAllRoles(partial));
        assertTrue(Arrays.asList("GEOTECNIA", "LABORATORIO").stream().anyMatch(r -> !partial.contains("'" + r + "'")));
    }
}
