package com.suitech.qhbackend.config;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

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

    @Test
    void groupRenamesMapGuardias5To12ToGrupos1To8() {
        Map<String, String> renames = DatabaseMigration.groupRenames();
        assertEquals(8, renames.size());
        assertEquals("GRUPO 1", renames.get("GUARDIA 5"));
        assertEquals("GRUPO 2", renames.get("GUARDIA 6"));
        assertEquals("GRUPO 3", renames.get("GUARDIA 7"));
        assertEquals("GRUPO 4", renames.get("GUARDIA 8"));
        assertEquals("GRUPO 5", renames.get("GUARDIA 9"));
        assertEquals("GRUPO 6", renames.get("GUARDIA 10"));
        assertEquals("GRUPO 7", renames.get("GUARDIA 11"));
        assertEquals("GRUPO 8", renames.get("GUARDIA 12"));
        assertFalse(renames.containsKey("GUARDIA 1"));
        assertFalse(renames.containsKey("GUARDIA 4"));
    }
}
